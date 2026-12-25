"""Tests of make_seed.py. Run: python3 -I -m unittest discover -s tools/sapo -p 'test_*.py'"""

from __future__ import annotations

import contextlib
import io
import json
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import make_seed  # noqa: E402

CDN = "//bizweb.dktcdn.net/thumb"


def page(
    slug="que-han",
    crumb='<li><a href="han"> Thiết bị  hàn &amp; cắt</a><i>/</i></li>',
    title="Que hàn",
    description="Mô tả ngắn",
    summary="<p>Que&nbsp;hàn<br />các loại</p>",
    body='<p>Dòng <b>một</b></p><div>x</div>',
    vendor="",
    price="0",
    variants='<input type="hidden" name="variantId" value="22" />',
):
    return f"""<html><head><title>
        {title}
    </title>
    <meta name="description" content="{description}">
    <meta property="og:image:secure_url" content="https:{CDN}/grande/100/1/products/a.jpg?v=1">
    <link rel="canonical" href="https://www.oks.com.vn/{slug}">
    <script>meta.product = {{"id": 11, "vendor": "{vendor}", "name": "Que \\"hàn\\"",
    "type": "", "price": {price} }};</script></head><body>
    <div class="breadcrumbs"><ul><li class="home"> <a href="/">Trang chủ</a></li>{crumb}
    <li><strong>Que hàn...</strong><li></ul></div>
    <div id="sync1" class="owl-carousel large-image">
      <img class="sp-image" src="{CDN}/large/100/1/products/a.jpg?v=1" alt="Que hàn" />
      <img class="sp-image" src="{CDN}/large/100/1/products/b.jpg?v=2" alt="Mặt &quot;sau&quot;" /></div>
    <div id="sync2" class="owl-carousel"><img src="{CDN}/small/100/1/products/a.jpg?v=1" /></div>
    <h1  itemprop="name">Que hàn</h1>
    <p class="des_content">{summary}</p>
						</div>
						<form action="/cart/add" method="post">{variants}</form>
    <div id="description" class="tab-pane fade in active">
        {body}
    </div>
    <div id="reviews" class="tab-pane fade">Vận chuyển 0900 000 000</div></body></html>"""


COLLECTIONS = """<ul class="menu_index_lv1 show1">
  <li class="li_lv1  icon1"><a href="/dien">Điện& Tự động</a></li>
  <ul class="sup-menu">
    <li class="li_cate_lv2"><a href="/den"><i class="fa"></i> &nbsp;Đèn:  UV,...</a></li>
    <li class="li_cate_lv2"><a href="/cap"><i class="fa"></i> &nbsp;Cáp</a></li>
  </ul>
  <li class="li_lv1  icon1"><a href="/co-khi">Cơ khí</a></li>
</ul><div><a href="/lien-he">Liên hệ</a></div>"""


INVENTORY = """url,slug,status,title,description,note
https://www.oks.com.vn/,,200,Trang chủ,,
https://www.oks.com.vn/dien,dien,200,"Điện, tự động | OKS","Danh mục ""Điện"" & hơn thế",
https://www.oks.com.vn/den,den,200,Đèn,,
https://www.oks.com.vn/cap,cap,404,Không tìm thấy trang,Trang lỗi,
https://www.oks.com.vn/que-han,que-han,200,Que hàn,Mô tả,
"""


class PageTests(unittest.TestCase):
    def test_a_page_becomes_a_product(self):
        product = make_seed.parse_page(page()).product

        self.assertEqual(
            product,
            {
                "sourceId": "11",
                "name": "Que hàn",
                "slug": "que-han",
                "status": "PUBLISHED",
                "brandSourceId": None,
                "primaryCategorySourceId": "han",
                "categorySourceIds": ["han"],
                "summary": "Que hàn\ncác loại",
                "descriptionHtml": "<p>Dòng <b>một</b></p><div>x</div>",
                "specifications": [],
                "variants": [
                    {
                        "sourceId": "22",
                        "name": None,
                        "sku": None,
                        "price": {"amount": "0", "currency": "VND"},
                        "priceVisible": True,
                    }
                ],
                "media": [
                    # The larger of the two sizes the page has, and what only repeats the name describes nothing.
                    {
                        "url": "https:" + CDN + "/grande/100/1/products/a.jpg?v=1",
                        "alt": None,
                        "width": None,
                        "height": None,
                    },
                    {
                        "url": "https:" + CDN + "/large/100/1/products/b.jpg?v=2",
                        "alt": 'Mặt "sau"',
                        "width": None,
                        "height": None,
                    },
                ],
                "documents": [],
                "seoTitle": None,
                "seoDescription": "Mô tả ngắn",
            },
        )

    def test_what_a_page_does_not_have_is_empty(self):
        parsed = make_seed.parse_page(page(crumb="", description="", summary="", body=" \n "))

        self.assertIsNone(parsed.category)
        for member in ("primaryCategorySourceId", "summary", "descriptionHtml", "seoDescription"):
            self.assertIsNone(parsed.product[member], member)
        self.assertEqual(parsed.product["categorySourceIds"], [])

    def test_a_title_of_its_own_and_a_vendor_are_kept(self):
        parsed = make_seed.parse_page(page(title="Que hàn |\n Tổng kho &amp; OKS", vendor="Kim Tín"))

        self.assertEqual(parsed.product["seoTitle"], "Que hàn | Tổng kho & OKS")
        self.assertEqual(parsed.product["brandSourceId"], "Kim Tín")

    def test_the_category_has_the_name_of_the_breadcrumb(self):
        self.assertEqual(make_seed.parse_page(page()).category, ("han", "Thiết bị hàn & cắt"))

    def test_the_description_ends_before_the_next_tab_whatever_is_in_it(self):
        parsed = make_seed.parse_page(page(body="<div>a</div></div><p>b</p>"))

        self.assertEqual(parsed.product["descriptionHtml"], "<div>a</div></div><p>b</p>")

    def test_a_page_with_another_layout_is_refused(self):
        for broken in (
            "<html></html>",
            page(variants=""),
            page(variants='<input name="variantId" value="1" /><input name="variantId" value="2" />'),
            page().replace('id="description"', 'id="text"'),
        ):
            with self.assertRaises(ValueError):
                make_seed.parse_page(broken)


class AddressTests(unittest.TestCase):
    def test_private_addresses_are_replaced_wherever_they_are(self):
        private = "Ten.Rieng+1@Mail.example"
        parsed = make_seed.parse_page(
            page(
                body=f'<p>Gọi/{private}. <a href="mailto:{private}?subject=a">{private}</a></p>'
                '<a href="mailto:ten%40mail.example">x</a> ten&#64;mail.example',
                summary=f"<p>Mail: {private}</p>",
                description=f"Mail {private}",
                title=f"Que hàn {private}",
            )
        )

        text = json.dumps(parsed.product, ensure_ascii=False)
        self.assertNotIn("mail.example", text.lower())
        self.assertNotIn("rieng", text.lower())
        self.assertEqual(
            parsed.product["descriptionHtml"],
            '<p>Gọi/email@example.com. <a href="mailto:email@example.com?subject=a">email@example.com</a></p>'
            '<a href="mailto:email@example.com">x</a> email@example.com',
        )
        self.assertEqual(parsed.product["summary"], "Mail: email@example.com")

    def test_addresses_of_the_shop_and_what_is_no_address_stay(self):
        body = (
            '<p>ban@oks.com.vn, <a href="mailto:Ban@OKS.com.vn">a</a> ban@mail.oks.com.vn 5 @ 3</p>'
            '<img src="https://cdn.example/logo@2x.png?v=1">'
        )
        self.assertEqual(make_seed.parse_page(page(body=body)).product["descriptionHtml"], body)

    def test_an_address_that_only_looks_like_the_shop_is_replaced(self):
        parsed = make_seed.parse_page(page(body="a@xoks.com.vn b@oks.com.vn.example"))

        self.assertEqual(parsed.product["descriptionHtml"], "email@example.com email@example.com")


class CategoryTests(unittest.TestCase):
    def test_the_menu_becomes_a_tree_in_its_order(self):
        self.assertEqual(
            [
                (c["slug"], c["name"], c["parentSourceId"], c["position"])
                for c in make_seed.parse_menu(COLLECTIONS)
            ],
            [
                ("dien", "Điện& Tự động", None, 0),
                ("den", "Đèn: UV,...", "dien", 0),
                ("cap", "Cáp", "dien", 1),
                ("co-khi", "Cơ khí", None, 1),
            ],
        )

    def test_a_page_without_the_menu_is_refused(self):
        with self.assertRaises(ValueError):
            make_seed.parse_menu("<html></html>")


class CatalogueTests(unittest.TestCase):
    def build(self, **pages):
        return make_seed.build(
            COLLECTIONS,
            {name.replace("_", "-"): html for name, html in pages.items()},
            make_seed.parse_inventory(INVENTORY),
        )

    def test_categories_have_the_seo_texts_of_their_page(self):
        texts = {
            category["slug"]: (category["seoTitle"], category["seoDescription"])
            for category in self.build(que_han=page())["categories"]
        }

        self.assertEqual(
            texts,
            {
                "dien": ("Điện, tự động | OKS", 'Danh mục "Điện" & hơn thế'),
                # Taken as it is, also when it only repeats the name.
                "den": ("Đèn", None),
                # The text of an error page is not that of the category.
                "cap": (None, None),
                "co-khi": (None, None),
                "han": (None, None),
            },
        )

    def test_the_seo_texts_replace_nothing_else_and_can_be_added_again(self):
        category = make_seed.parse_menu(COLLECTIONS)[0]
        before = dict(category)

        for _ in range(2):
            make_seed.add_seo_texts([category], make_seed.parse_inventory(INVENTORY))

        self.assertEqual({member: category[member] for member in before}, before)
        self.assertEqual(list(category), [*before, "seoTitle", "seoDescription"])

    def test_a_row_that_is_too_short_is_refused_with_its_slug(self):
        header = "url,slug,status,title,description\n"
        for row in ("https://x/dien,dien,200,Điện", "https://x/dien,dien,200", "https://x/dien,dien"):
            with self.assertRaisesRegex(ValueError, "dien"):
                make_seed.parse_inventory(header + row + "\n")

    def test_a_title_is_one_line_and_a_description_keeps_its_own(self):
        texts = make_seed.parse_inventory(
            'slug,status,title,description\ndien,200,"Điện  nhẹ |\r\n  OKS\n","Một\nhai"\n'
        )["dien"]

        self.assertEqual(texts, ("Điện  nhẹ | OKS", "Một\nhai"))

    def test_an_inventory_without_the_columns_is_refused(self):
        with self.assertRaises(ValueError):
            make_seed.parse_inventory("url,slug,status,title\n")

    def test_categories_that_are_only_in_breadcrumbs_come_after_the_menu(self):
        catalogue = self.build(que_han=page())

        self.assertEqual(catalogue["formatVersion"], 1)
        self.assertEqual(
            catalogue["categories"][-1],
            {
                "sourceId": "han",
                "name": "Thiết bị hàn & cắt",
                "slug": "han",
                "parentSourceId": None,
                "position": 2,
                "seoTitle": None,
                "seoDescription": None,
            },
        )

    def test_a_vendor_becomes_one_brand(self):
        catalogue = self.build(a=page(slug="a", vendor="KT"), b=page(slug="b", vendor="KT").replace('"id": 11', '"id": 12'))

        self.assertIn({"sourceId": "KT", "name": "KT"}, catalogue["brands"])
        self.assertEqual(len(catalogue["brands"]), 2)  # with the one of the sample data

    def test_a_page_saved_under_another_name_is_refused_with_its_name(self):
        with self.assertRaisesRegex(ValueError, "khac"):
            self.build(khac=page())

    def test_one_product_twice_is_refused(self):
        with self.assertRaisesRegex(ValueError, "11"):
            self.build(a=page(slug="a"), b=page(slug="b"))

    def test_the_sample_products_say_what_they_are(self):
        catalogue = self.build(que_han=page())
        samples = catalogue["products"][1:]

        self.assertEqual(len(samples), 3)
        self.assertTrue(all(p["name"].startswith("Dữ liệu mẫu") for p in samples))
        self.assertTrue(all("mẫu" in b["name"] for b in catalogue["brands"]))
        full, minimal, long = samples
        self.assertFalse([member for member, value in full.items() if not value])
        self.assertEqual(
            {member for member, value in minimal.items() if value},
            {"sourceId", "name", "slug", "status", "variants"},
        )
        self.assertGreater(len(long["descriptionHtml"]), 20_000)
        self.assertIn("<table>", long["descriptionHtml"])
        known = {c["sourceId"] for c in catalogue["categories"]}
        for sample in samples:
            self.assertLessEqual(set(sample["categorySourceIds"]), known)

    def test_the_command_writes_the_same_file_every_time(self):
        with tempfile.TemporaryDirectory() as name:
            folder = Path(name)
            (folder / "pages").mkdir()
            (folder / "pages" / "que-han.html").write_text(page(), encoding="utf-8")
            (folder / "all.html").write_text(COLLECTIONS, encoding="utf-8")
            (folder / "inventory.csv").write_text(INVENTORY, encoding="utf-8")
            args = [
                *("--pages", str(folder / "pages")),
                *("--collections", str(folder / "all.html")),
                *("--inventory", str(folder / "inventory.csv")),
                "--out",
            ]

            with contextlib.redirect_stderr(io.StringIO()):
                for out in ("1.json", "2.json"):
                    self.assertEqual(make_seed.main([*args, str(folder / out)]), 0)

            first = (folder / "1.json").read_text(encoding="utf-8")
            self.assertEqual(first, (folder / "2.json").read_text(encoding="utf-8"))
            self.assertEqual(len(json.loads(first)["products"]), 4)


if __name__ == "__main__":
    unittest.main()
