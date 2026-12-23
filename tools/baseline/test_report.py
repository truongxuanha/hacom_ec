"""Tests for tools/baseline/report.py.

Run with: python3 -I -m unittest discover -s tools/baseline -p 'test_*.py'
"""

import importlib.util
import pathlib
import sys
import unittest

_DIR = pathlib.Path(__file__).parent


def _load(name):
    spec = importlib.util.spec_from_file_location(name, _DIR / f"{name}.py")
    assert spec is not None and spec.loader is not None
    module = importlib.util.module_from_spec(spec)
    sys.modules[name] = module
    spec.loader.exec_module(module)
    return module


crawl = _load("crawl")
report = _load("report")

BASE = "https://x"


def row(slug, sitemap, **kw):
    """One inventory row; defaults describe a healthy page and each test breaks what it wants to see."""
    url = f"{BASE}/{slug}"
    data = {column: "" for column in crawl.CSV_COLUMNS}
    data.update(
        url=url,
        slug=slug,
        sitemap=sitemap,
        sitemap_images="0",
        status="200",
        final_url=url,
        hops="0",
        final_status="200",
        canonical=url,
        title=f"title {slug or 'home'}",
        description=f"description {slug or 'home'}",
        h1_count="1",
        h1=slug,
        fetched_at="2026-12-24T10:00:00Z",
    )
    data.update(kw)
    return data


def outside(path, found_on, status, final_status, **kw):
    data = {"url": f"{BASE}{path}", "found_on_count": str(found_on), "status": status,
            "final_url": f"{BASE}{path}", "final_status": final_status, "note": ""}
    data.update(kw)
    return data


ROWS = [
    row("", "products"),  # the home page lives in the products sitemap
    row("a-b", "products", sitemap_images="1", microdata_types="Product", og_type="product", title="A", description="dA"),
    row("Upper_Case", "products", canonical=f"{BASE}/upper_case", title="A", description="", h1_count="0"),
    row("a-b", "collections", canonical="", description="dA", h1_count="2"),
    row("old", "blogs", status="301", final_url=f"{BASE}/new", hops="1", canonical=f"{BASE}/new"),
    row("gone", "blogs", status="404", final_status="404", canonical="", title="", description="", h1_count="0"),
    row("blocked", "blogs", status="", final_url="", final_status="", canonical="", title="", description="",
        h1_count="0", note="blocked-by-robots"),
    row("x" * 101, "pages", jsonld_types="Organization"),
]
OUTSIDE = [
    outside("/legacy", 5, "200", "200"),
    outside("/missing", 2, "404", "404"),
    outside("/r", 1, "301", "200", final_url=f"{BASE}/legacy"),
]


class AnalyzeTests(unittest.TestCase):
    def setUp(self):
        self.a = report.analyze(ROWS, OUTSIDE, expected=8)

    def test_counts_per_sitemap_and_in_total(self):
        self.assertEqual(self.a["total"], 8)
        self.assertEqual(self.a["by_sitemap"], {"products": 3, "collections": 1, "blogs": 3, "pages": 1})

    def test_the_total_is_compared_with_the_expected_number(self):
        self.assertTrue(self.a["complete"])
        self.assertFalse(report.analyze(ROWS, OUTSIDE, expected=9)["complete"])
        self.assertIsNone(report.analyze(ROWS, OUTSIDE)["complete"])

    def test_status_distribution_uses_the_first_answer_and_the_final_one(self):
        self.assertEqual(self.a["status_first"], {"200": 5, "301": 1, "404": 1, "(none)": 1})
        self.assertEqual(self.a["status_final"], {"200": 6, "404": 1, "(none)": 1})

    def test_urls_that_do_not_end_in_200_are_listed_with_their_reason(self):
        self.assertEqual(
            self.a["not_ok"],
            [(f"{BASE}/gone", "404", ""), (f"{BASE}/blocked", "(none)", "blocked-by-robots")],
        )

    def test_redirects_are_listed(self):
        self.assertEqual(self.a["redirects"], [(f"{BASE}/old", f"{BASE}/new", 1)])

    def test_a_slug_used_in_two_sitemaps_is_reported_once_with_where(self):
        self.assertEqual(self.a["duplicate_slugs"], [("a-b", ["products", "collections"])])

    def test_odd_slugs_say_why(self):
        odd = dict(self.a["odd_slugs"])
        self.assertEqual(sorted(odd), ["Upper_Case", "x" * 101])
        self.assertEqual(odd["Upper_Case"], ["uppercase", "underscore"])
        self.assertEqual(odd["x" * 101], ["longer than 100"])

    def test_canonical_problems_only_look_at_pages_that_answered_200(self):
        self.assertEqual(self.a["canonical_missing"], [f"{BASE}/a-b"])  # the collection; the 404 is not judged
        self.assertEqual(self.a["canonical_differs"], [(f"{BASE}/Upper_Case", f"{BASE}/upper_case")])

    def test_a_trailing_slash_is_not_a_canonical_difference(self):
        rows = [row("p", "products", canonical=f"{BASE}/p/")]
        self.assertEqual(report.analyze(rows, [])["canonical_differs"], [])

    def test_titles_and_descriptions_missing_or_shared(self):
        self.assertEqual(self.a["title_missing"], [])
        self.assertEqual(self.a["title_duplicates"], [("A", [f"{BASE}/a-b", f"{BASE}/Upper_Case"])])
        self.assertEqual(self.a["description_missing"], [f"{BASE}/Upper_Case"])
        self.assertEqual(self.a["description_duplicates"], [("dA", [f"{BASE}/a-b", f"{BASE}/a-b"])])

    def test_h1_none_and_many(self):
        self.assertEqual(self.a["h1_none"], [f"{BASE}/Upper_Case"])
        self.assertEqual(self.a["h1_many"], [f"{BASE}/a-b"])

    def test_products_without_images_leave_out_the_home_page(self):
        self.assertEqual(self.a["products_without_images"], [f"{BASE}/Upper_Case"])

    def test_structured_data_and_open_graph_types(self):
        self.assertEqual(self.a["with_jsonld"], 1)
        self.assertEqual(self.a["with_microdata"], 1)
        self.assertEqual(self.a["og_types"], {"(none)": 7, "product": 1})

    def test_notes_are_counted(self):
        self.assertEqual(self.a["notes"], {"blocked-by-robots": 1})

    def test_outside_links_keep_their_order_and_flag_the_ones_needing_attention(self):
        self.assertEqual([o[0] for o in self.a["outside"]], [f"{BASE}/legacy", f"{BASE}/missing", f"{BASE}/r"])
        self.assertEqual(self.a["outside_attention"], [f"{BASE}/missing", f"{BASE}/r"])


class RenderTests(unittest.TestCase):
    def setUp(self):
        analysis = report.analyze(ROWS, OUTSIDE, expected=8)
        self.text = report.render_markdown(
            analysis, base="https://x", started="2026-12-24T10:00:00Z", finished="2026-12-24T10:20:00Z"
        )

    def test_it_names_the_site_and_the_time_span(self):
        self.assertIn("https://x", self.text)
        self.assertIn("2026-12-24T10:00:00Z", self.text)
        self.assertIn("2026-12-24T10:20:00Z", self.text)

    def test_it_shows_the_numbers(self):
        self.assertIn("| products | 3 |", self.text)
        self.assertIn("| collections | 1 |", self.text)
        self.assertIn("**8**", self.text)  # total

    def test_it_lists_examples_with_their_urls(self):
        self.assertIn(f"{BASE}/gone", self.text)
        self.assertIn(f"{BASE}/upper_case", self.text)

    def test_long_lists_are_cut_to_twenty_with_the_rest_counted(self):
        rows = [row(f"p{i}", "products", description="") for i in range(30)]
        text = report.render_markdown(report.analyze(rows, []), base="https://x", started="s", finished="f")
        self.assertIn(f"{BASE}/p19", text)
        self.assertNotIn(f"{BASE}/p20", text)
        self.assertIn("và 10 mục nữa", text)


class TimeSpanTests(unittest.TestCase):
    def test_the_span_comes_from_the_first_and_last_fetch_times(self):
        rows = [row("a", "products", fetched_at="2026-12-24T10:05:00Z"), row("b", "products", fetched_at="2026-12-24T10:01:00Z")]
        self.assertEqual(report.time_span(rows), ("2026-12-24T10:01:00Z", "2026-12-24T10:05:00Z"))

    def test_no_rows_no_span(self):
        self.assertEqual(report.time_span([]), ("", ""))


if __name__ == "__main__":
    unittest.main()
