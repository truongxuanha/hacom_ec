"""Tests for tools/baseline/crawl.py.

Run with: python3 -I -m unittest discover -s tools/baseline -p 'test_*.py'
With -I the script directory is not on sys.path, so the module is loaded by path.
"""

import csv
import functools
import http.server
import importlib.util
import pathlib
import socket
import sys
import tempfile
import threading
import unittest
from unittest import mock

_PATH = pathlib.Path(__file__).with_name("crawl.py")
_SPEC = importlib.util.spec_from_file_location("crawl", _PATH)
assert _SPEC is not None and _SPEC.loader is not None
crawl = importlib.util.module_from_spec(_SPEC)
# dataclasses look the module up by name, so it has to be registered before it runs.
sys.modules["crawl"] = crawl
_SPEC.loader.exec_module(crawl)


SITEMAP_INDEX = """<?xml version="1.0" encoding="UTF-8"?>
<sitemapindex xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">
<sitemap><loc>https://www.oks.com.vn/sitemap_products_1.xml</loc></sitemap>
<sitemap><loc>https://www.oks.com.vn/sitemap_pages_1.xml</loc></sitemap>
</sitemapindex>"""

URLSET = """<?xml version="1.0" encoding="UTF-8"?>
<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9"
        xmlns:image="http://www.google.com/schemas/sitemap-image/1.1">
<url><loc>https://www.oks.com.vn/</loc><changefreq>daily</changefreq></url>
<url><loc>https://www.oks.com.vn/xe-day-phong-sach</loc><lastmod>2017-02-18T05:17:42Z</lastmod>
<image:image><image:loc>https://cdn.example/a.jpg</image:loc></image:image>
<image:image><image:loc>https://cdn.example/b.jpg</image:loc></image:image></url>
<url><loc>https://www.oks.com.vn/chinh-sach</loc></url>
</urlset>"""


class SitemapTests(unittest.TestCase):
    def test_index_lists_child_sitemaps_in_order(self):
        self.assertEqual(
            crawl.parse_sitemap_index(SITEMAP_INDEX),
            [
                "https://www.oks.com.vn/sitemap_products_1.xml",
                "https://www.oks.com.vn/sitemap_pages_1.xml",
            ],
        )

    def test_urlset_gives_url_slug_source_lastmod_and_image_count(self):
        entries = crawl.parse_urlset(URLSET, "products")
        self.assertEqual([e.url for e in entries], [
            "https://www.oks.com.vn/",
            "https://www.oks.com.vn/xe-day-phong-sach",
            "https://www.oks.com.vn/chinh-sach",
        ])
        home, product, page = entries
        self.assertEqual(home.slug, "")
        self.assertEqual(product.slug, "xe-day-phong-sach")
        self.assertEqual(product.sitemap, "products")
        self.assertEqual(product.lastmod, "2017-02-18T05:17:42Z")
        self.assertEqual(product.images, 2)
        self.assertEqual(home.lastmod, "")
        self.assertEqual(home.images, 0)
        self.assertEqual(page.images, 0)

    def test_empty_urlset_is_an_empty_list(self):
        xml = '<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9"></urlset>'
        self.assertEqual(crawl.parse_urlset(xml, "pages"), [])

    def test_broken_xml_is_a_value_error(self):
        with self.assertRaises(ValueError):
            crawl.parse_urlset("<urlset><url>", "pages")

    def test_a_doctype_or_entity_is_refused(self):
        hostile = (
            '<?xml version="1.0"?><!DOCTYPE x [<!ENTITY a "b">]>'
            '<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9"></urlset>'
        )
        with self.assertRaises(ValueError):
            crawl.parse_urlset(hostile, "pages")
        with self.assertRaises(ValueError):
            crawl.parse_sitemap_index(hostile)


PAGE = """<!DOCTYPE html><html><head>
<meta charset="utf-8">
<title>  Xe đẩy phòng sạch
  | OKS </title>
<meta name="description" content="Xe đẩy inox cho phòng sạch">
<link rel="canonical" href="https://www.oks.com.vn/xe-day-phong-sach">
<meta property="og:title" content="Xe đẩy phòng sạch">
<meta property="og:image" content="https://cdn.example/a.jpg">
<meta property="og:type" content="product">
<script type="application/ld+json">{"@context":"https://schema.org","@type":"Product","name":"x"}</script>
<script type="application/ld+json">{"@graph":[{"@type":"BreadcrumbList"},{"@type":["Organization","Thing"]}]}</script>
<script type="application/ld+json">{ this is not json </script>
<script>var a = "<a href='/not-a-link'>";</script>
</head><body>
<svg><title>icon</title></svg>
<div itemscope itemtype="http://schema.org/Product"><span itemprop="name">x</span>
<div itemscope itemtype="https://schema.org/Offer http://schema.org/AggregateOffer"></div></div>
<h1>Xe đẩy <span>phòng</span>
 sạch</h1>
<a href="/gia-treo-quan-ao-phong-sach">giá</a>
<a href="https://www.oks.com.vn/chinh-sach#top">chính sách</a>
<a href="/collections/all?utm_source=x&utm_medium=y">all</a>
<a href="/tin-tuc?page=2">page 2</a>
<a href="https://other.example/x">other host</a>
<a href="mailto:a@b.c">mail</a>
<a href="tel:+84">tel</a>
<a href="javascript:void(0)">js</a>
<a href="#">hash</a>
<a>no href</a>
<a href="/gia-treo-quan-ao-phong-sach">again</a>
<h1></h1>
</body></html>"""


class ExtractPageTests(unittest.TestCase):
    def setUp(self):
        self.info = crawl.extract_page(PAGE, "https://www.oks.com.vn/xe-day-phong-sach")

    def test_head_fields(self):
        self.assertEqual(self.info.title, "Xe đẩy phòng sạch | OKS")
        self.assertEqual(self.info.description, "Xe đẩy inox cho phòng sạch")
        self.assertEqual(self.info.canonical, "https://www.oks.com.vn/xe-day-phong-sach")
        self.assertEqual(self.info.og_title, "Xe đẩy phòng sạch")
        self.assertEqual(self.info.og_image, "https://cdn.example/a.jpg")

    def test_og_type_and_microdata_types_are_read(self):
        self.assertEqual(self.info.og_type, "product")
        self.assertEqual(self.info.microdata_types, ["AggregateOffer", "Offer", "Product"])

    def test_h1_text_is_collected_with_nested_tags_and_blank_ones_are_kept_out(self):
        self.assertEqual(self.info.h1, ["Xe đẩy phòng sạch"])

    def test_jsonld_types_come_from_every_valid_block_sorted(self):
        self.assertEqual(
            self.info.jsonld_types,
            ["BreadcrumbList", "Organization", "Product", "Thing"],
        )

    def test_internal_links_are_absolute_same_host_without_fragment_or_tracking(self):
        self.assertEqual(
            self.info.internal_links,
            [
                "https://www.oks.com.vn/chinh-sach",
                "https://www.oks.com.vn/collections/all",
                "https://www.oks.com.vn/gia-treo-quan-ao-phong-sach",
                "https://www.oks.com.vn/tin-tuc?page=2",
            ],
        )

    def test_a_page_without_any_of_it_gives_empty_fields(self):
        info = crawl.extract_page("<html><body>hi</body></html>", "https://www.oks.com.vn/x")
        self.assertEqual(info.title, "")
        self.assertEqual(info.description, "")
        self.assertEqual(info.canonical, "")
        self.assertEqual(info.h1, [])
        self.assertEqual(info.og_title, "")
        self.assertEqual(info.og_image, "")
        self.assertEqual(info.jsonld_types, [])
        self.assertEqual(info.og_type, "")
        self.assertEqual(info.microdata_types, [])
        self.assertEqual(info.internal_links, [])

    def test_a_relative_canonical_is_made_absolute(self):
        html = '<head><link rel="canonical" href="/abc"></head>'
        info = crawl.extract_page(html, "https://www.oks.com.vn/abc?x=1")
        self.assertEqual(info.canonical, "https://www.oks.com.vn/abc")

    def test_rel_with_several_tokens_still_finds_the_canonical(self):
        html = '<head><link rel="Canonical nofollow" href="https://www.oks.com.vn/a"></head>'
        info = crawl.extract_page(html, "https://www.oks.com.vn/a")
        self.assertEqual(info.canonical, "https://www.oks.com.vn/a")


ROBOTS = """# we use Sapo as our ecommerce platform

User-agent: *
Disallow: /admin
Disallow: /cart
Disallow: /search
Disallow: /collections/*sortBy*
Disallow: /collections/*+*
Disallow: /*previewThemeId*
Allow: /admin/public
Sitemap: https://www.oks.com.vn/sitemap.xml

User-agent: adsbot-google
Disallow: /checkout

User-agent: Nutch
Disallow: /

User-agent: AhrefsBot
Crawl-Delay: 10
Disallow: /admin
"""


class RobotsTests(unittest.TestCase):
    AGENT = "site-inventory"

    def allowed(self, path):
        return crawl.robots_allows(ROBOTS, path, self.AGENT)

    def test_plain_paths_are_allowed(self):
        self.assertTrue(self.allowed("/"))
        self.assertTrue(self.allowed("/xe-day-phong-sach"))

    def test_disallowed_prefixes_are_refused(self):
        self.assertFalse(self.allowed("/admin"))
        self.assertFalse(self.allowed("/admin/users"))
        self.assertFalse(self.allowed("/cart"))
        self.assertFalse(self.allowed("/search?q=x"))

    def test_wildcards_match_inside_the_path_and_the_query(self):
        self.assertFalse(self.allowed("/collections/all?sortBy=price"))
        self.assertFalse(self.allowed("/collections/a+b"))
        self.assertFalse(self.allowed("/x?previewThemeId=1"))
        self.assertTrue(self.allowed("/collections/all"))

    def test_the_longest_matching_rule_wins_and_allow_wins_a_tie(self):
        self.assertTrue(self.allowed("/admin/public/file"))
        robots = "User-agent: *\nDisallow: /a\nAllow: /a"
        self.assertTrue(crawl.robots_allows(robots, "/a/b", self.AGENT))

    def test_groups_of_other_agents_do_not_apply(self):
        # Nutch is blocked from everything, but we are not Nutch.
        self.assertTrue(self.allowed("/anything"))

    def test_a_group_naming_our_agent_replaces_the_star_group(self):
        robots = "User-agent: *\nDisallow: /\n\nUser-agent: site-inventory\nDisallow: /private"
        self.assertTrue(crawl.robots_allows(robots, "/public", self.AGENT))
        self.assertFalse(crawl.robots_allows(robots, "/private/x", self.AGENT))

    def test_empty_robots_allows_everything_and_dollar_anchors_the_end(self):
        self.assertTrue(crawl.robots_allows("", "/x", self.AGENT))
        robots = "User-agent: *\nDisallow: /*.pdf$"
        self.assertFalse(crawl.robots_allows(robots, "/a/file.pdf", self.AGENT))
        self.assertTrue(crawl.robots_allows(robots, "/a/file.pdf.html", self.AGENT))


# --------------------------------------------------------------------------------------------------------------------
# The crawler against a small site on 127.0.0.1
# --------------------------------------------------------------------------------------------------------------------


def page(title="T", canonical=None, links=()):
    link = f'<link rel="canonical" href="{canonical}">' if canonical else ""
    anchors = "".join(f'<a href="{href}">x</a>' for href in links)
    return (
        f"<html><head><title>{title}</title><meta name='description' content='d {title}'>{link}</head>"
        f"<body><h1>{title}</h1>{anchors}</body></html>"
    )


class Site:
    """A tiny HTTP site; each test fills `routes` (path -> (status, headers, body) or a function of the hit count)."""

    def __init__(self):
        self.routes = {}
        self.requests = []  # (path, headers) in arrival order
        site = self

        class Handler(http.server.BaseHTTPRequestHandler):
            def do_GET(self):
                site.requests.append((self.path, dict(self.headers)))
                route = site.routes.get(self.path)
                if callable(route):
                    route = route(site.count(self.path))
                status, headers, body = route if route else (404, {}, "not found")
                data = body.encode("utf-8")
                self.send_response(status)
                headers = {"Content-Type": "text/html; charset=utf-8", **headers}
                for key, value in headers.items():
                    self.send_header(key, value)
                self.send_header("Content-Length", str(len(data)))
                self.end_headers()
                self.wfile.write(data)

            def log_message(self, *args):
                pass

        self._server = http.server.ThreadingHTTPServer(("127.0.0.1", 0), Handler)
        self.base = f"http://127.0.0.1:{self._server.server_address[1]}"
        self._thread = threading.Thread(target=self._server.serve_forever, daemon=True)

    def __enter__(self):
        self._thread.start()
        return self

    def __exit__(self, *exc):
        self._server.shutdown()
        self._server.server_close()

    def count(self, path):
        return sum(1 for p, _ in self.requests if p == path)

    def sitemaps(self, **groups):
        """Serve sitemap.xml plus one child sitemap per group: sitemaps(products=["a", "b"], pages=["c"])."""
        children = "".join(
            f"<sitemap><loc>{self.base}/sitemap_{name}_1.xml</loc></sitemap>" for name in groups
        )
        index = f'<sitemapindex xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">{children}</sitemapindex>'
        self.routes["/sitemap.xml"] = (200, {"Content-Type": "application/xml"}, index)
        for name, slugs in groups.items():
            urls = "".join(f"<url><loc>{self.base}/{slug}</loc></url>" for slug in slugs)
            xml = f'<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">{urls}</urlset>'
            self.routes[f"/sitemap_{name}_1.xml"] = (200, {"Content-Type": "application/xml"}, xml)


class FakeTime:
    """A clock that only moves when the code sleeps, so the tests never wait."""

    def __init__(self):
        self.t = 1000.0
        self.sleeps = []

    def clock(self):
        return self.t

    def sleep(self, seconds):
        self.sleeps.append(seconds)
        self.t += seconds


ROBOTS_FOR_TESTS = "User-agent: *\nDisallow: /cart\nDisallow: /blocked\n"


class CrawlRunTests(unittest.TestCase):
    def setUp(self):
        real = socket.getaddrinfo

        def only_local(host, *args, **kwargs):
            if host not in ("127.0.0.1", "localhost"):
                raise OSError(f"the tests may not resolve {host}")
            return real(host, *args, **kwargs)

        patcher = mock.patch.object(socket, "getaddrinfo", only_local)
        patcher.start()
        self.addCleanup(patcher.stop)
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.dir = pathlib.Path(tmp.name)
        self.out = self.dir / "url-inventory.csv"
        self.outside = self.dir / "outside-sitemap.csv"
        self.links = self.dir / "links.jsonl"
        self.time = FakeTime()
        self.fetch_times = []
        real_fetch = functools.partial(crawl.http_fetch, timeout=5)

        def recording_fetch(url):
            self.fetch_times.append(self.time.t)
            return real_fetch(url)

        self.fetch = recording_fetch

    def run_crawl(self, site, **kwargs):
        kwargs.setdefault("skip_outside", True)
        return crawl.run(
            site.base,
            self.out,
            self.outside,
            self.links,
            fetch=self.fetch,
            sleep=self.time.sleep,
            clock=self.time.clock,
            now=lambda: "2026-12-24T00:00:00Z",
            log=lambda *_: None,
            **kwargs,
        )

    def rows(self, path=None):
        with open(path or self.out, encoding="utf-8", newline="") as handle:
            return list(csv.DictReader(handle))

    def site(self, **groups):
        site = Site()
        site.routes["/robots.txt"] = (200, {"Content-Type": "text/plain"}, ROBOTS_FOR_TESTS)
        if groups:
            site.sitemaps(**groups)
        return site

    def test_a_plain_page_gets_one_row_with_everything_extracted(self):
        with self.site(products=["a"]) as site:
            site.routes["/a"] = (200, {}, page("A", canonical=f"{site.base}/a"))
            summary = self.run_crawl(site)
            (row,) = self.rows()
            self.assertEqual(row["url"], f"{site.base}/a")
            self.assertEqual(row["slug"], "a")
            self.assertEqual(row["sitemap"], "products")
            self.assertEqual(row["sitemap_images"], "0")
            self.assertEqual(row["status"], "200")
            self.assertEqual(row["final_url"], f"{site.base}/a")
            self.assertEqual(row["hops"], "0")
            self.assertEqual(row["final_status"], "200")
            self.assertEqual(row["canonical"], f"{site.base}/a")
            self.assertEqual(row["title"], "A")
            self.assertEqual(row["description"], "d A")
            self.assertEqual(row["h1_count"], "1")
            self.assertEqual(row["h1"], "A")
            self.assertEqual(row["fetched_at"], "2026-12-24T00:00:00Z")
            self.assertEqual(row["note"], "")
            self.assertEqual(summary["fetched"], 1)

    def test_the_source_sitemap_is_named_from_its_file(self):
        with self.site(products=["a"], pages=["b"], blogs=["c"]) as site:
            for slug in "abc":
                site.routes[f"/{slug}"] = (200, {}, page(slug))
            self.run_crawl(site)
            self.assertEqual([r["sitemap"] for r in self.rows()], ["products", "pages", "blogs"])

    def test_a_redirect_records_the_first_status_and_the_final_page(self):
        with self.site(products=["old"]) as site:
            site.routes["/old"] = (301, {"Location": "/new"}, "")
            site.routes["/new"] = (200, {}, page("New"))
            self.run_crawl(site)
            (row,) = self.rows()
            self.assertEqual(row["status"], "301")
            self.assertEqual(row["final_url"], f"{site.base}/new")
            self.assertEqual(row["hops"], "1")
            self.assertEqual(row["final_status"], "200")
            self.assertEqual(row["title"], "New")

    def test_more_than_five_redirects_stop_with_a_note(self):
        with self.site(products=["r0"]) as site:
            for i in range(8):
                site.routes[f"/r{i}"] = (301, {"Location": f"/r{i + 1}"}, "")
            self.run_crawl(site)
            (row,) = self.rows()
            self.assertEqual(row["hops"], "5")
            self.assertIn("too-many-redirects", row["note"])
            self.assertEqual(site.count("/r6"), 0)

    def test_a_missing_page_is_a_404_row_with_empty_page_fields(self):
        with self.site(products=["gone"]) as site:
            self.run_crawl(site)
            (row,) = self.rows()
            self.assertEqual((row["status"], row["final_status"]), ("404", "404"))
            self.assertEqual((row["title"], row["canonical"], row["h1_count"]), ("", "", "0"))
            self.assertEqual(site.count("/gone"), 1)

    def test_too_many_requests_is_retried_with_a_growing_wait(self):
        with self.site(products=["a"]) as site:
            site.routes["/a"] = lambda n: (429, {}, "") if n <= 2 else (200, {}, page("A"))
            self.run_crawl(site)
            (row,) = self.rows()
            self.assertEqual(row["status"], "200")
            self.assertEqual(site.count("/a"), 3)
            self.assertIn(2, self.time.sleeps)
            self.assertIn(4, self.time.sleeps)

    def test_a_server_that_keeps_failing_is_given_up_on_after_three_tries(self):
        with self.site(products=["a", "b"]) as site:
            site.routes["/a"] = (503, {}, "")
            site.routes["/b"] = (200, {}, page("B"))
            self.run_crawl(site)
            first, second = self.rows()
            self.assertEqual(first["status"], "503")
            self.assertIn("retries-exhausted", first["note"])
            self.assertEqual(site.count("/a"), 3)
            self.assertEqual(second["status"], "200")  # the crawl goes on

    def test_a_refused_connection_is_a_row_with_the_error(self):
        with socket.socket() as sock:
            sock.bind(("127.0.0.1", 0))
            dead = sock.getsockname()[1]
        with self.site(products=["a"]) as site:
            # The sitemaps name a host where nothing listens.
            for name in ("sitemap_products_1.xml",):
                xml = (
                    '<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">'
                    f"<url><loc>http://127.0.0.1:{dead}/a</loc></url></urlset>"
                )
                site.routes[f"/{name}"] = (200, {}, xml)
            self.run_crawl(site)
            (row,) = self.rows()
            self.assertEqual(row["status"], "")
            self.assertIn("error:", row["note"])

    def test_a_page_the_robots_file_forbids_is_not_requested(self):
        with self.site(products=["blocked", "ok"]) as site:
            site.routes["/ok"] = (200, {}, page("Ok"))
            self.run_crawl(site)
            blocked, ok = self.rows()
            self.assertEqual(blocked["note"], "blocked-by-robots")
            self.assertEqual(blocked["status"], "")
            self.assertEqual(site.count("/blocked"), 0)
            self.assertEqual(ok["status"], "200")

    def test_a_redirect_into_a_forbidden_path_is_not_followed(self):
        with self.site(products=["a"]) as site:
            site.routes["/a"] = (302, {"Location": "/cart"}, "")
            self.run_crawl(site)
            (row,) = self.rows()
            self.assertEqual(row["status"], "302")
            self.assertIn("redirect-blocked-by-robots", row["note"])
            self.assertEqual(site.count("/cart"), 0)

    def test_two_requests_are_never_closer_than_half_a_second(self):
        with self.site(products=["a", "b", "c"]) as site:
            for slug in "abc":
                site.routes[f"/{slug}"] = (200, {}, page(slug))
            self.run_crawl(site)
            self.assertGreater(len(self.fetch_times), 5)
            gaps = [b - a for a, b in zip(self.fetch_times, self.fetch_times[1:])]
            self.assertTrue(all(gap >= 0.5 for gap in gaps), gaps)

    def test_every_request_carries_the_generic_user_agent_and_nothing_identifying(self):
        with self.site(products=["a"]) as site:
            site.routes["/a"] = (200, {}, page("A"))
            self.run_crawl(site)
            self.assertGreater(len(site.requests), 3)
            for _, headers in site.requests:
                self.assertEqual(headers["User-Agent"], "Mozilla/5.0 (compatible; site-inventory/1.0)")
                for forbidden in ("From", "Referer", "Cookie", "Authorization"):
                    self.assertNotIn(forbidden, headers)

    def test_a_page_that_is_not_html_is_noted_and_not_parsed(self):
        with self.site(products=["data"]) as site:
            site.routes["/data"] = (200, {"Content-Type": "application/json"}, '{"title": "x"}')
            self.run_crawl(site)
            (row,) = self.rows()
            self.assertEqual(row["status"], "200")
            self.assertIn("not-html", row["note"])
            self.assertEqual(row["title"], "")

    def test_a_second_run_asks_only_for_the_urls_still_missing(self):
        with self.site(products=["a", "b"]) as site:
            site.routes["/a"] = (200, {}, page("A"))
            site.routes["/b"] = (200, {}, page("B"))
            self.run_crawl(site, limit=1)
            self.assertEqual(len(self.rows()), 1)
            summary = self.run_crawl(site)
            self.assertEqual([r["slug"] for r in self.rows()], ["a", "b"])
            self.assertEqual(site.count("/a"), 1)
            self.assertEqual(site.count("/b"), 1)
            self.assertEqual(summary["fetched"], 1)
            self.assertEqual(summary["skipped"], 1)

    def test_a_url_listed_twice_is_fetched_once(self):
        with self.site(products=["a", "a"]) as site:
            site.routes["/a"] = (200, {}, page("A"))
            summary = self.run_crawl(site)
            self.assertEqual(len(self.rows()), 1)
            self.assertEqual(site.count("/a"), 1)
            self.assertEqual(summary["duplicates"], 1)

    def test_links_outside_the_sitemap_are_checked_once_each_and_counted(self):
        with self.site(products=["a", "b"]) as site:
            site.routes["/a"] = (200, {}, page("A", links=["/legacy", "/cart", "/b", "/a", "/rare"]))
            site.routes["/b"] = (200, {}, page("B", links=["/legacy", "/missing"]))
            site.routes["/legacy"] = (200, {}, page("L"))
            site.routes["/rare"] = (301, {"Location": "/legacy"}, "")
            self.run_crawl(site, skip_outside=False)
            outside = {r["url"].removeprefix(site.base): r for r in self.rows(self.outside)}
            self.assertEqual(sorted(outside), ["/legacy", "/missing", "/rare"])
            self.assertEqual(outside["/legacy"]["found_on_count"], "2")
            self.assertEqual(outside["/legacy"]["status"], "200")
            self.assertEqual(outside["/missing"]["status"], "404")
            self.assertEqual(outside["/rare"]["status"], "301")
            self.assertEqual(outside["/rare"]["final_url"], f"{site.base}/legacy")
            self.assertEqual(site.count("/cart"), 0)  # forbidden by robots
            self.assertEqual(site.count("/legacy"), 2)  # once as itself, once as the end of /rare

    def test_only_the_most_linked_outside_urls_are_checked_up_to_the_limit(self):
        with self.site(products=["a", "b"]) as site:
            site.routes["/a"] = (200, {}, page("A", links=["/x", "/y", "/z"]))
            site.routes["/b"] = (200, {}, page("B", links=["/y", "/z"]))
            self.run_crawl(site, skip_outside=False, outside_limit=2)
            checked = sorted(r["url"].removeprefix(site.base) for r in self.rows(self.outside))
            self.assertEqual(checked, ["/y", "/z"])

    def test_a_sitemap_that_cannot_be_read_stops_the_run(self):
        with self.site() as site:
            with self.assertRaises(RuntimeError):
                self.run_crawl(site)


if __name__ == "__main__":
    unittest.main()
