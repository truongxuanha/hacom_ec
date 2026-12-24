"""Sitemap-driven inventory of the public pages of a Sapo site (stdlib only).

Reads the sitemap index, then fetches every listed URL politely and records what an SEO baseline needs.
Spec: docs/superpowers/specs/2026-12-24-baseline-url-inventory-design.md
"""

from __future__ import annotations

import argparse
import csv
import gzip
import http.client
import json
import re
import sys
import time
import urllib.error
import urllib.request
import xml.etree.ElementTree as ET
from collections import Counter
from dataclasses import dataclass, field, replace
from datetime import datetime, timezone
from html.parser import HTMLParser
from pathlib import Path
from typing import Callable
from urllib.parse import parse_qsl, urlencode, urljoin, urlsplit, urlunsplit

SITEMAP_NS = "{http://www.sitemaps.org/schemas/sitemap/0.9}"
IMAGE_NS = "{http://www.google.com/schemas/sitemap-image/1.1}"


# --------------------------------------------------------------------------------------------------------------------
# Sitemaps
# --------------------------------------------------------------------------------------------------------------------


@dataclass(frozen=True)
class Entry:
    """One URL of a sitemap."""

    url: str
    slug: str
    sitemap: str
    lastmod: str
    images: int


def _parse_xml(xml: str) -> ET.Element:
    # The standard parser expands entities; a sitemap has no use for either declaration, so refuse them.
    upper = xml.upper()
    if "<!DOCTYPE" in upper or "<!ENTITY" in upper:
        raise ValueError("a sitemap with a DOCTYPE or ENTITY declaration is not accepted")
    try:
        return ET.fromstring(xml)
    except ET.ParseError as e:
        raise ValueError(f"the sitemap is not well-formed XML: {e}") from e


def _text(element: ET.Element | None) -> str:
    return (element.text or "").strip() if element is not None else ""


def parse_sitemap_index(xml: str) -> list[str]:
    """Return the locations of the child sitemaps, in document order."""
    root = _parse_xml(xml)
    return [loc for s in root.iter(f"{SITEMAP_NS}sitemap") if (loc := _text(s.find(f"{SITEMAP_NS}loc")))]


def parse_urlset(xml: str, source: str) -> list[Entry]:
    """Return the URLs of one sitemap; `source` names the sitemap they came from (products, pages...)."""
    root = _parse_xml(xml)
    entries: list[Entry] = []
    for url in root.iter(f"{SITEMAP_NS}url"):
        loc = _text(url.find(f"{SITEMAP_NS}loc"))
        if not loc:
            continue
        entries.append(
            Entry(
                url=loc,
                slug=urlsplit(loc).path.lstrip("/"),
                sitemap=source,
                lastmod=_text(url.find(f"{SITEMAP_NS}lastmod")),
                images=len(url.findall(f"{IMAGE_NS}image")),
            )
        )
    return entries


# --------------------------------------------------------------------------------------------------------------------
# Pages
# --------------------------------------------------------------------------------------------------------------------


@dataclass(frozen=True)
class PageInfo:
    """What the baseline keeps of one HTML page; the HTML itself is never stored."""

    canonical: str
    title: str
    description: str
    h1: list[str]
    og_title: str
    og_image: str
    og_type: str
    jsonld_types: list[str]
    microdata_types: list[str]
    internal_links: list[str]


def _collapse(text: str) -> str:
    return " ".join(text.split())


class _PageParser(HTMLParser):
    def __init__(self) -> None:
        super().__init__()
        self.title = ""
        self.description = ""
        self.canonical = ""
        self.og_title = ""
        self.og_image = ""
        self.og_type = ""
        self.microdata_types: set[str] = set()
        self.h1: list[str] = []
        self.jsonld_blocks: list[str] = []
        self.hrefs: list[str] = []
        self._in_title = False
        self._title_done = False
        self._title_parts: list[str] = []
        self._svg_depth = 0
        self._in_h1 = False
        self._h1_parts: list[str] = []
        self._in_jsonld = False
        self._jsonld_parts: list[str] = []

    def handle_starttag(self, tag: str, attrs: list[tuple[str, str | None]]) -> None:
        a = {k.lower(): (v or "") for k, v in attrs}
        for itemtype in a.get("itemtype", "").split():
            self.microdata_types.add(itemtype.rstrip("/").rsplit("/", 1)[-1])
        if tag == "svg":
            self._svg_depth += 1
        elif tag == "title" and not self._title_done and self._svg_depth == 0:
            self._in_title = True
        elif tag == "meta":
            name = a.get("name", "").lower()
            prop = a.get("property", "").lower()
            content = _collapse(a.get("content", ""))
            if name == "description" and not self.description:
                self.description = content
            elif prop == "og:title" and not self.og_title:
                self.og_title = content
            elif prop == "og:image" and not self.og_image:
                self.og_image = content
            elif prop == "og:type" and not self.og_type:
                self.og_type = content
        elif tag == "link":
            if "canonical" in a.get("rel", "").lower().split() and not self.canonical:
                self.canonical = a.get("href", "").strip()
        elif tag == "h1":
            self._in_h1 = True
            self._h1_parts = []
        elif tag == "script":
            if a.get("type", "").lower() == "application/ld+json":
                self._in_jsonld = True
                self._jsonld_parts = []
        elif tag == "a":
            if a.get("href"):
                self.hrefs.append(a["href"])

    def handle_endtag(self, tag: str) -> None:
        if tag == "svg" and self._svg_depth:
            self._svg_depth -= 1
        elif tag == "title" and self._in_title:
            self._in_title = False
            self._title_done = True
            self.title = _collapse("".join(self._title_parts))
        elif tag == "h1" and self._in_h1:
            self._in_h1 = False
            text = _collapse("".join(self._h1_parts))
            if text:
                self.h1.append(text)
        elif tag == "script" and self._in_jsonld:
            self._in_jsonld = False
            self.jsonld_blocks.append("".join(self._jsonld_parts))

    def handle_data(self, data: str) -> None:
        if self._in_title:
            self._title_parts.append(data)
        if self._in_h1:
            self._h1_parts.append(data)
        if self._in_jsonld:
            self._jsonld_parts.append(data)


def _is_tracking(name: str) -> bool:
    lowered = name.lower()
    return lowered.startswith("utm_") or lowered in {"fbclid", "gclid"}


def _clean_internal(href: str, base_url: str, host: str) -> str | None:
    href = href.strip()
    if not href or href.startswith("#"):
        return None
    absolute = urljoin(base_url, href)
    parts = urlsplit(absolute)
    if parts.scheme not in ("http", "https") or parts.netloc.lower() != host:
        return None
    query = urlencode([(k, v) for k, v in parse_qsl(parts.query, keep_blank_values=True) if not _is_tracking(k)])
    return urlunsplit((parts.scheme, parts.netloc, parts.path, query, ""))


def _jsonld_types(blocks: list[str]) -> list[str]:
    found: set[str] = set()

    def walk(node: object) -> None:
        if isinstance(node, dict):
            declared = node.get("@type")
            if isinstance(declared, str):
                found.add(declared)
            elif isinstance(declared, list):
                found.update(t for t in declared if isinstance(t, str))
            for value in node.values():
                walk(value)
        elif isinstance(node, list):
            for item in node:
                walk(item)

    for block in blocks:
        try:
            walk(json.loads(block))
        except ValueError:
            continue  # one broken block must not hide the others
    return sorted(found)


def extract_page(html: str, base_url: str) -> PageInfo:
    """Pull the SEO-relevant fields out of one page."""
    parser = _PageParser()
    parser.feed(html)
    parser.close()
    host = urlsplit(base_url).netloc.lower()
    links = {link for href in parser.hrefs if (link := _clean_internal(href, base_url, host))}
    canonical = urljoin(base_url, parser.canonical) if parser.canonical else ""
    return PageInfo(
        canonical=canonical,
        title=parser.title,
        description=parser.description,
        h1=parser.h1,
        og_title=parser.og_title,
        og_image=parser.og_image,
        og_type=parser.og_type,
        jsonld_types=_jsonld_types(parser.jsonld_blocks),
        microdata_types=sorted(t for t in parser.microdata_types if t),
        internal_links=sorted(links),
    )


# --------------------------------------------------------------------------------------------------------------------
# robots.txt
# --------------------------------------------------------------------------------------------------------------------


def _robots_groups(robots_txt: str) -> list[tuple[list[str], list[tuple[bool, str]]]]:
    groups: list[tuple[list[str], list[tuple[bool, str]]]] = []
    after_agent = False
    for raw in robots_txt.splitlines():
        line = raw.split("#", 1)[0].strip()
        if ":" not in line:
            continue
        key, value = (part.strip() for part in line.split(":", 1))
        key = key.lower()
        if key == "user-agent":
            if after_agent and groups:
                groups[-1][0].append(value.lower())
            else:
                groups.append(([value.lower()], []))
            after_agent = True
            continue
        if key in ("allow", "disallow") and groups and value:
            groups[-1][1].append((key == "allow", value))
        after_agent = False
    return groups


def _pattern_regex(pattern: str) -> re.Pattern[str]:
    anchored = pattern.endswith("$")
    body = pattern[:-1] if anchored else pattern
    return re.compile("^" + ".*".join(re.escape(piece) for piece in body.split("*")) + ("$" if anchored else ""))


def robots_allows(robots_txt: str, path: str, agent: str) -> bool:
    """Whether `agent` (a product token such as "site-inventory") may fetch `path` (with its query).

    Follows the usual rules: the group naming the agent wins over the "*" group, the longest matching pattern wins,
    and Allow beats Disallow when they are equally long.
    """
    token = agent.lower()
    groups = _robots_groups(robots_txt)
    named = [g for g in groups if token in g[0]]
    chosen = named or [g for g in groups if "*" in g[0]]
    best_length = -1
    allowed = True
    for _, rules in chosen:
        for allow, pattern in rules:
            if _pattern_regex(pattern).match(path) and (
                len(pattern) > best_length or (len(pattern) == best_length and allow)
            ):
                best_length = len(pattern)
                allowed = allow
    return allowed


# --------------------------------------------------------------------------------------------------------------------
# Fetching: one request at a time, slowly, with a few retries
# --------------------------------------------------------------------------------------------------------------------

# A generic browser-like agent: nothing in it names the project or a person.
USER_AGENT = "Mozilla/5.0 (compatible; site-inventory/1.0)"
AGENT_TOKEN = "site-inventory"
MIN_GAP = 0.5  # seconds between two requests: at most about two a second
TIMEOUT = 20.0
ATTEMPTS = 3  # tries for a request that was answered 429/5xx or not answered
MAX_HOPS = 5
MAX_BODY = 5 * 1024 * 1024
OUTSIDE_LIMIT = 300
REDIRECTS = {301, 302, 303, 307, 308}
HTML_TYPES = {"text/html", "application/xhtml+xml"}


@dataclass(frozen=True)
class Response:
    """What one request gave back. `status` is 0 when no HTTP answer arrived (see `error`)."""

    status: int
    location: str = ""
    content_type: str = ""
    body: str = ""
    retry_after: float = 0.0
    error: str = ""
    attempts: int = 1


class _NoRedirect(urllib.request.HTTPRedirectHandler):
    """Hand 3xx answers back as they are: the crawl records every hop itself."""

    def redirect_request(self, req, fp, code, msg, headers, newurl):  # noqa: ANN001
        return None


def _read_response(resp, status: int) -> Response:  # noqa: ANN001
    headers = resp.headers
    raw = resp.read(MAX_BODY + 1)[:MAX_BODY]
    if headers.get("Content-Encoding", "").lower() == "gzip":
        try:
            raw = gzip.decompress(raw)
        except (OSError, EOFError) as e:
            return Response(status=status, error=f"gzip: {e}")
    try:
        body = raw.decode(headers.get_content_charset() or "utf-8", errors="replace")
    except LookupError:  # a charset Python does not know
        body = raw.decode("utf-8", errors="replace")
    try:
        retry_after = float(headers.get("Retry-After", "") or 0)
    except ValueError:
        retry_after = 0.0
    return Response(
        status=status,
        location=headers.get("Location", ""),
        content_type=headers.get_content_type(),
        body=body,
        retry_after=retry_after,
    )


def http_fetch(url: str, timeout: float = TIMEOUT) -> Response:
    """One GET without following redirects. Never raises for a network problem: the error is in the response."""
    request = urllib.request.Request(
        url,
        headers={
            "User-Agent": USER_AGENT,
            "Accept": "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8",
            "Accept-Encoding": "gzip",
        },
    )
    opener = urllib.request.build_opener(_NoRedirect)
    try:
        with opener.open(request, timeout=timeout) as resp:
            return _read_response(resp, resp.status)
    except urllib.error.HTTPError as e:  # 3xx (not followed), 4xx and 5xx all arrive here
        try:
            return _read_response(e, e.code)
        finally:
            e.close()
    except (OSError, http.client.HTTPException) as e:  # includes timeouts and refused connections
        return Response(status=0, error=f"{type(e).__name__}: {e}")


def _retryable(resp: Response) -> bool:
    return resp.status == 0 or resp.status == 429 or resp.status >= 500


class Fetcher:
    """Spaces requests at least `min_gap` seconds apart and retries the ones that failed for a passing reason."""

    def __init__(
        self,
        fetch: Callable[[str], Response],
        sleep: Callable[[float], None],
        clock: Callable[[], float],
        min_gap: float = MIN_GAP,
        attempts: int = ATTEMPTS,
    ) -> None:
        self._fetch = fetch
        self._sleep = sleep
        self._clock = clock
        self._min_gap = min_gap
        self._attempts = attempts
        self._last: float | None = None

    def _wait(self) -> None:
        if self._last is None:
            return
        remaining = self._min_gap - (self._clock() - self._last)
        if remaining > 0:
            self._sleep(remaining)

    def get(self, url: str) -> Response:
        attempt = 0
        while True:
            attempt += 1
            self._wait()
            resp = self._fetch(url)
            self._last = self._clock()
            if not _retryable(resp) or attempt >= self._attempts:
                return replace(resp, attempts=attempt)
            # 2 s, then 4 s; a server that says how long to wait (up to a minute) is believed.
            self._sleep(max(2.0**attempt, min(resp.retry_after, 60.0)))


# --------------------------------------------------------------------------------------------------------------------
# One URL: robots, redirects, extraction
# --------------------------------------------------------------------------------------------------------------------

CSV_COLUMNS = [
    "url",
    "slug",
    "sitemap",
    "lastmod",
    "sitemap_images",
    "status",
    "final_url",
    "hops",
    "final_status",
    "canonical",
    "title",
    "description",
    "h1_count",
    "h1",
    "og_title",
    "og_image",
    "og_type",
    "jsonld_types",
    "microdata_types",
    "internal_links",
    "fetched_at",
    "note",
]
OUTSIDE_COLUMNS = ["url", "found_on_count", "status", "final_url", "final_status", "note"]


@dataclass
class _Resolved:
    first: Response | None  # the answer to the URL itself
    final: Response | None  # the answer at the end of the redirects (None when robots stopped the walk)
    final_url: str
    hops: int
    notes: list[str] = field(default_factory=list)


def _path_with_query(url: str) -> str:
    parts = urlsplit(url)
    return (parts.path or "/") + (f"?{parts.query}" if parts.query else "")


def _normalize(url: str) -> str:
    parts = urlsplit(url)
    return urlunsplit((parts.scheme.lower(), parts.netloc.lower(), parts.path.rstrip("/") or "/", parts.query, ""))


def _resolve(fetcher: Fetcher, robots: str, url: str) -> _Resolved:
    """Fetch `url` and follow up to MAX_HOPS redirects, never touching a path robots.txt forbids."""
    current = url
    hops = 0
    first: Response | None = None
    while True:
        if not robots_allows(robots, _path_with_query(current), AGENT_TOKEN):
            note = "blocked-by-robots" if first is None else "redirect-blocked-by-robots"
            return _Resolved(first, None, current if first else "", hops, [note])
        resp = fetcher.get(current)
        if first is None:
            first = resp
        if resp.status in REDIRECTS and resp.location:
            if hops == MAX_HOPS:
                return _Resolved(first, resp, current, hops, ["too-many-redirects"])
            hops += 1
            current = urljoin(current, resp.location)
            continue
        notes = []
        if resp.status == 0:
            notes.append(f"error: {resp.error}")
        if _retryable(resp) and resp.attempts >= ATTEMPTS:
            notes.append("retries-exhausted")
        return _Resolved(first, resp, current, hops, notes)


def _status(resp: Response | None) -> str:
    return str(resp.status) if resp is not None and resp.status else ""


def _crawl_entry(
    entry: Entry, fetcher: Fetcher, robots: str, sitemap_urls: set[str], fetched_at: str
) -> tuple[dict[str, str], list[str]]:
    """Return the CSV row of one sitemap URL and the internal links found on it that the sitemap does not list."""
    resolved = _resolve(fetcher, robots, entry.url)
    notes = list(resolved.notes)
    row = {column: "" for column in CSV_COLUMNS}
    row.update(
        url=entry.url,
        slug=entry.slug,
        sitemap=entry.sitemap,
        lastmod=entry.lastmod,
        sitemap_images=str(entry.images),
        status=_status(resolved.first),
        final_url=resolved.final_url,
        hops=str(resolved.hops),
        final_status=_status(resolved.final),
        h1_count="0",
        internal_links="0",
        fetched_at=fetched_at,
    )
    outside: list[str] = []
    final = resolved.final
    if final is not None and final.status == 200:
        if final.content_type in HTML_TYPES:
            info = extract_page(final.body, resolved.final_url)
            row.update(
                canonical=info.canonical,
                title=info.title,
                description=info.description,
                h1_count=str(len(info.h1)),
                h1=" | ".join(info.h1),
                og_title=info.og_title,
                og_image=info.og_image,
                og_type=info.og_type,
                jsonld_types=",".join(info.jsonld_types),
                microdata_types=",".join(info.microdata_types),
                internal_links=str(len(info.internal_links)),
            )
            own = _normalize(resolved.final_url)
            outside = [
                link
                for link in info.internal_links
                if _normalize(link) not in sitemap_urls
                and _normalize(link) != own
                and robots_allows(robots, _path_with_query(link), AGENT_TOKEN)
            ]
        else:
            notes.append(f"not-html ({final.content_type or 'unknown type'})")
    row["note"] = "; ".join(notes)
    return row, outside


# --------------------------------------------------------------------------------------------------------------------
# The whole run
# --------------------------------------------------------------------------------------------------------------------


def _utc_now() -> str:
    return datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")


def _source_name(sitemap_url: str) -> str:
    name = urlsplit(sitemap_url).path.rsplit("/", 1)[-1]
    match = re.fullmatch(r"sitemap_(.+?)_\d+\.xml", name)
    return match.group(1) if match else re.sub(r"\.xml$", "", name)


def _must_get(fetcher: Fetcher, url: str) -> Response:
    resp = fetcher.get(url)
    if resp.status != 200:
        raise RuntimeError(f"cannot read {url}: status {resp.status} {resp.error}".strip())
    return resp


def _open_csv(path: Path, columns: list[str]) -> tuple[object, csv.DictWriter, set[str]]:
    """Open `path` for appending; return the handle, its writer and the URLs already recorded in it."""
    done: set[str] = set()
    if path.exists() and path.stat().st_size > 0:
        with open(path, encoding="utf-8", newline="") as existing:
            reader = csv.DictReader(existing)
            if reader.fieldnames != columns:
                raise RuntimeError(f"{path} has other columns than this version of the tool writes")
            done = {row["url"] for row in reader}
        handle = open(path, "a", encoding="utf-8", newline="")
        return handle, csv.DictWriter(handle, columns, lineterminator="\n"), done
    path.parent.mkdir(parents=True, exist_ok=True)
    handle = open(path, "w", encoding="utf-8", newline="")
    writer = csv.DictWriter(handle, columns, lineterminator="\n")
    writer.writeheader()
    handle.flush()
    return handle, writer, done


def _read_outside_counts(links_path: Path) -> Counter[str]:
    counts: Counter[str] = Counter()
    if links_path.exists():
        with open(links_path, encoding="utf-8") as handle:
            for line in handle:
                try:
                    counts.update(json.loads(line)["outside"])
                except (ValueError, KeyError, TypeError):
                    continue  # a line cut short by an interrupted run
    return counts


def run(
    base: str,
    out_csv: Path,
    outside_csv: Path,
    links_path: Path,
    *,
    limit: int | None = None,
    skip_outside: bool = False,
    outside_limit: int = OUTSIDE_LIMIT,
    fetch: Callable[[str], Response] = http_fetch,
    sleep: Callable[[float], None] = time.sleep,
    clock: Callable[[], float] = time.monotonic,
    now: Callable[[], str] = _utc_now,
    min_gap: float = MIN_GAP,
    log: Callable[[str], None] = print,
) -> dict[str, int]:
    """Crawl every URL of the site's sitemaps into `out_csv`, then check the internal links the sitemaps do not list.

    Safe to repeat: rows already in the files are not requested again.
    """
    base = base.rstrip("/")
    fetcher = Fetcher(fetch, sleep, clock, min_gap)

    entries: list[Entry] = []
    for child in parse_sitemap_index(_must_get(fetcher, f"{base}/sitemap.xml").body):
        entries.extend(parse_urlset(_must_get(fetcher, child).body, _source_name(child)))
    robots_resp = fetcher.get(f"{base}/robots.txt")
    if robots_resp.status == 0 or robots_resp.status >= 500:
        raise RuntimeError(f"cannot read robots.txt (status {robots_resp.status} {robots_resp.error}): not crawling")
    robots = robots_resp.body if robots_resp.status == 200 else ""

    unique: dict[str, Entry] = {}
    for entry in entries:
        unique.setdefault(_normalize(entry.url), entry)
    summary = {"entries": len(unique), "duplicates": len(entries) - len(unique), "fetched": 0, "skipped": 0}
    sitemap_urls = set(unique)
    wanted = list(unique.values())[:limit] if limit is not None else list(unique.values())

    handle, writer, done = _open_csv(out_csv, CSV_COLUMNS)
    links_path.parent.mkdir(parents=True, exist_ok=True)
    try:
        with open(links_path, "a", encoding="utf-8") as links:
            for index, entry in enumerate(wanted, 1):
                if entry.url in done:
                    summary["skipped"] += 1
                    continue
                row, outside = _crawl_entry(entry, fetcher, robots, sitemap_urls, now())
                writer.writerow(row)
                handle.flush()
                if outside:
                    links.write(json.dumps({"url": entry.url, "outside": outside}) + "\n")
                    links.flush()
                summary["fetched"] += 1
                log(f"[{index}/{len(wanted)}] {row['status'] or '---'} {entry.url} {row['note']}".rstrip())
    finally:
        handle.close()

    summary["outside_checked"] = 0
    if not skip_outside:
        counts = _read_outside_counts(links_path)
        candidates = sorted(counts.items(), key=lambda item: (-item[1], item[0]))[:outside_limit]
        handle, writer, done = _open_csv(outside_csv, OUTSIDE_COLUMNS)
        try:
            for url, found_on in candidates:
                if url in done:
                    continue
                resolved = _resolve(fetcher, robots, url)
                writer.writerow(
                    {
                        "url": url,
                        "found_on_count": str(found_on),
                        "status": _status(resolved.first),
                        "final_url": resolved.final_url,
                        "final_status": _status(resolved.final),
                        "note": "; ".join(resolved.notes),
                    }
                )
                handle.flush()
                summary["outside_checked"] += 1
                log(f"[outside] {_status(resolved.first) or '---'} {url}")
        finally:
            handle.close()
    return summary


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Inventory the public pages listed in a Sapo site's sitemaps.")
    parser.add_argument("--base", required=True, help="site root, for example https://www.oks.com.vn")
    parser.add_argument("--out", required=True, type=Path, help="CSV of the sitemap URLs")
    parser.add_argument("--outside", required=True, type=Path, help="CSV of the internal links the sitemaps lack")
    parser.add_argument("--links", type=Path, help="scratch file of those links (default: next to --out)")
    parser.add_argument("--limit", type=int, help="only the first N URLs, for a trial run")
    parser.add_argument("--skip-outside", action="store_true", help="do not check links the sitemaps lack")
    parser.add_argument("--min-gap", type=float, default=MIN_GAP, help=f"seconds between requests (>= {MIN_GAP})")
    args = parser.parse_args(argv)
    if args.min_gap < MIN_GAP:
        parser.error(f"--min-gap below {MIN_GAP} seconds is not allowed: the crawl is meant to be gentle")
    links = args.links or args.out.with_suffix(".links.jsonl")
    summary = run(
        args.base,
        args.out,
        args.outside,
        links,
        limit=args.limit,
        skip_outside=args.skip_outside,
        min_gap=args.min_gap,
        log=lambda line: print(line, flush=True),
    )
    print(json.dumps(summary), flush=True)
    return 0


if __name__ == "__main__":
    sys.exit(main())
