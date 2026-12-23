"""Turn the crawl's CSV files into the baseline report (stdlib only).

Usage: python3 -I tools/baseline/report.py --base https://www.oks.com.vn \
           --inventory docs/baseline/url-inventory.csv --outside docs/baseline/outside-sitemap.csv \
           --expected 1188 --out docs/baseline/report.md
Spec: docs/superpowers/specs/2026-12-24-baseline-url-inventory-design.md (section 6)
"""

from __future__ import annotations

import argparse
import csv
import re
import sys
from collections import Counter, defaultdict
from pathlib import Path
from urllib.parse import urlsplit, urlunsplit

NONE = "(none)"
EXAMPLES = 20
MAX_SLUG = 100

Row = dict[str, str]


def load(path: Path) -> list[Row]:
    if not path.exists():
        return []
    with open(path, encoding="utf-8", newline="") as handle:
        return list(csv.DictReader(handle))


def time_span(rows: list[Row]) -> tuple[str, str]:
    times = sorted(r["fetched_at"] for r in rows if r.get("fetched_at"))
    return (times[0], times[-1]) if times else ("", "")


def _normalize(url: str) -> str:
    parts = urlsplit(url)
    return urlunsplit((parts.scheme.lower(), parts.netloc.lower(), parts.path.rstrip("/") or "/", parts.query, ""))


def _odd_slug_reasons(slug: str) -> list[str]:
    reasons = []
    if slug != slug.lower():
        reasons.append("uppercase")
    if "_" in slug:
        reasons.append("underscore")
    if len(slug) > MAX_SLUG:
        reasons.append(f"longer than {MAX_SLUG}")
    if "%" in slug or not slug.isascii():
        reasons.append("encoded or non-ASCII")
    if "/" in slug:
        reasons.append("more than one level")
    if re.search(r"[^A-Za-z0-9_%/-]", slug) and slug.isascii():
        reasons.append("other characters")
    return reasons


def _shared(rows: list[Row], column: str) -> list[tuple[str, list[str]]]:
    groups: dict[str, list[str]] = defaultdict(list)
    for r in rows:
        if r[column]:
            groups[r[column]].append(r["url"])
    return [(value, urls) for value, urls in groups.items() if len(urls) > 1]


def analyze(rows: list[Row], outside: list[Row], expected: int | None = None) -> dict:
    """Compute every number of the report. Page-content checks only judge pages that ended in 200."""
    pages = [r for r in rows if r["final_status"] == "200"]
    slugs: dict[str, list[tuple[str, str]]] = defaultdict(list)
    for r in rows:
        if r["slug"]:
            slugs[r["slug"].lower()].append((r["slug"], r["sitemap"]))
    products = [r for r in rows if r["sitemap"] == "products" and r["slug"]]
    return {
        "total": len(rows),
        "complete": None if expected is None else len(rows) == expected,
        "by_sitemap": dict(Counter(r["sitemap"] for r in rows)),
        "status_first": dict(Counter(r["status"] or NONE for r in rows)),
        "status_final": dict(Counter(r["final_status"] or NONE for r in rows)),
        "not_ok": [(r["url"], r["final_status"] or NONE, r["note"]) for r in rows if r["final_status"] != "200"],
        "redirects": [(r["url"], r["final_url"], int(r["hops"])) for r in rows if int(r["hops"] or 0) > 0],
        "duplicate_slugs": [
            (uses[0][0], [sitemap for _, sitemap in uses]) for uses in slugs.values() if len(uses) > 1
        ],
        "odd_slugs": [(r["slug"], reasons) for r in rows if r["slug"] and (reasons := _odd_slug_reasons(r["slug"]))],
        "canonical_missing": [r["url"] for r in pages if not r["canonical"]],
        "canonical_differs": [
            (r["url"], r["canonical"])
            for r in pages
            if r["canonical"] and _normalize(r["canonical"]) != _normalize(r["final_url"])
        ],
        "title_missing": [r["url"] for r in pages if not r["title"]],
        "title_duplicates": _shared(pages, "title"),
        "description_missing": [r["url"] for r in pages if not r["description"]],
        "description_duplicates": _shared(pages, "description"),
        "h1_none": [r["url"] for r in pages if int(r["h1_count"] or 0) == 0],
        "h1_many": [r["url"] for r in pages if int(r["h1_count"] or 0) > 1],
        "products_without_images": [r["url"] for r in products if int(r["sitemap_images"] or 0) == 0],
        "og_types": dict(Counter(r["og_type"] or NONE for r in rows)),
        "with_jsonld": sum(1 for r in rows if r["jsonld_types"]),
        "with_microdata": sum(1 for r in rows if r["microdata_types"]),
        "notes": dict(Counter(note for r in rows for note in r["note"].split("; ") if note)),
        "outside": [(o["url"], int(o["found_on_count"]), o["status"] or NONE, o["final_status"] or NONE) for o in outside],
        "outside_attention": [o["url"] for o in outside if o["status"] != "200"],
        "outside_status": dict(Counter(o["status"] or NONE for o in outside)),
    }


def _table(headers: list[str], body: list[list[str]]) -> list[str]:
    def cell(value: str) -> str:
        return str(value).replace("|", "\\|").replace("\n", " ")

    lines = ["| " + " | ".join(headers) + " |", "|" + "---|" * len(headers)]
    lines += ["| " + " | ".join(cell(v) for v in line) + " |" for line in body]
    return lines


def _examples(items: list, render) -> list[str]:  # noqa: ANN001
    lines = [f"- {render(item)}" for item in items[:EXAMPLES]]
    if len(items) > EXAMPLES:
        lines.append(f"- … và {len(items) - EXAMPLES} mục nữa")
    return lines


def _section(title: str, items: list, render, empty: str = "Không có.") -> list[str]:  # noqa: ANN001
    lines = [f"### {title}: {len(items)}", ""]
    lines += _examples(items, render) if items else [empty]
    return lines + [""]


def render_markdown(a: dict, *, base: str, started: str, finished: str) -> str:
    """The report in Vietnamese. Every number comes from `analyze`; nothing here is typed by hand."""
    complete = {True: "đủ so với sitemap", False: "**thiếu so với sitemap**", None: "chưa đối chiếu"}[a["complete"]]
    lines = [
        f"# Baseline URL của {base}",
        "",
        "File này do `tools/baseline/report.py` sinh ra từ `url-inventory.csv` và `outside-sitemap.csv`. "
        "Không sửa tay; chạy lại script để cập nhật.",
        "",
        f"- Thời gian crawl: {started} đến {finished} (UTC)",
        f"- Số URL: **{a['total']}** ({complete})",
        "",
        "## URL theo sitemap",
        "",
        *_table(["Sitemap", "Số URL"], [[k, str(v)] for k, v in a["by_sitemap"].items()]),
        "",
        "## Trạng thái HTTP",
        "",
        *_table(
            ["Trạng thái", "Trả lời đầu tiên", "Sau redirect"],
            [
                [s, str(a["status_first"].get(s, 0)), str(a["status_final"].get(s, 0))]
                for s in sorted(set(a["status_first"]) | set(a["status_final"]))
            ],
        ),
        "",
        *_section("URL không kết thúc ở 200", a["not_ok"], lambda i: f"{i[0]} → {i[1]}" + (f" ({i[2]})" if i[2] else "")),
        *_section("URL có redirect", a["redirects"], lambda i: f"{i[0]} → {i[1]} ({i[2]} bước)"),
        "## Slug",
        "",
        *_section("Slug dùng ở nhiều hơn một chỗ", a["duplicate_slugs"], lambda i: f"`{i[0]}`: {', '.join(i[1])}"),
        *_section("Slug lạ", a["odd_slugs"], lambda i: f"`{i[0][:80]}`: {', '.join(i[1])}"),
        "## Thẻ `<head>`",
        "",
        *_section("Thiếu canonical", a["canonical_missing"], str),
        *_section("Canonical khác URL", a["canonical_differs"], lambda i: f"{i[0]} → {i[1]}"),
        *_section("Thiếu title", a["title_missing"], str),
        *_section("Title dùng chung", a["title_duplicates"], lambda i: f"\"{i[0]}\": {len(i[1])} URL, ví dụ {i[1][0]}"),
        *_section("Thiếu description", a["description_missing"], str),
        *_section(
            "Description dùng chung", a["description_duplicates"], lambda i: f"\"{i[0][:100]}\": {len(i[1])} URL"
        ),
        *_section("Không có h1", a["h1_none"], str),
        *_section("Nhiều hơn một h1", a["h1_many"], str),
        "## Dữ liệu có cấu trúc và ảnh",
        "",
        f"- URL có JSON-LD: {a['with_jsonld']}; có microdata: {a['with_microdata']}",
        "",
        *_table(["og:type", "Số URL"], [[k, str(v)] for k, v in sorted(a["og_types"].items(), key=lambda x: -x[1])]),
        "",
        *_section("Sản phẩm không có ảnh trong sitemap", a["products_without_images"], str),
        "## Link nội bộ ngoài sitemap",
        "",
        "URL cùng host được link tới nhưng không nằm trong sitemap nào (không tính URL bị robots chặn). "
        "Đây là ứng viên cần redirect 301 hoặc xử lý khi chuyển site.",
        "",
        *_table(["Trạng thái", "Số URL"], [[k, str(v)] for k, v in sorted(a["outside_status"].items())]),
        "",
        *_section(
            "Chi tiết",
            a["outside"],
            lambda i: f"{i[0]}: {i[2]}" + (f" → {i[3]}" if i[3] != i[2] else "") + f", được link từ {i[1]} trang",
        ),
    ]
    if a["notes"]:
        lines += ["## Ghi chú kỹ thuật", "", *_table(["Ghi chú", "Số URL"], [[k, str(v)] for k, v in a["notes"].items()]), ""]
    return "\n".join(lines).rstrip() + "\n"


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Write the baseline report from the crawl's CSV files.")
    parser.add_argument("--base", required=True)
    parser.add_argument("--inventory", required=True, type=Path)
    parser.add_argument("--outside", required=True, type=Path)
    parser.add_argument("--expected", type=int, help="number of URLs the sitemaps listed")
    parser.add_argument("--out", required=True, type=Path)
    args = parser.parse_args(argv)
    rows = load(args.inventory)
    if not rows:
        parser.error(f"{args.inventory} has no rows")
    started, finished = time_span(rows)
    analysis = analyze(rows, load(args.outside), args.expected)
    args.out.write_text(render_markdown(analysis, base=args.base, started=started, finished=finished), encoding="utf-8")
    print(f"wrote {args.out}: {analysis['total']} URLs, {len(analysis['outside'])} outside links")
    return 0


if __name__ == "__main__":
    sys.exit(main())
