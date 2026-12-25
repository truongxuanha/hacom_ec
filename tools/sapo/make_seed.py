"""Makes the development data set, in the format of the catalogue import, from saved pages of the current shop (stdlib only).

Run:  python3 -I tools/sapo/make_seed.py --pages <folder of *.html> --collections <saved /collections/all>
          --inventory docs/baseline/url-inventory.csv --out <file>

The pages are parsed and never executed, and nothing is downloaded. What a page does not say stays empty in the result.
E-mail addresses are replaced, except those of the shop.
Format: apps/backend/README.md, "Nhập danh mục và sản phẩm từ file".
"""

from __future__ import annotations

import argparse
import csv
import html
import io
import json
import re
import sys
from html.parser import HTMLParser
from pathlib import Path
from typing import Any, NamedTuple

FORMAT_VERSION = 1

Record = dict[str, Any]


class Page(NamedTuple):
    product: Record
    category: tuple[str, str] | None
    """Slug and name, as the breadcrumb has them."""


# --------------------------------------------------------------------------------------------------------------------
# Pages of the shop
# --------------------------------------------------------------------------------------------------------------------


def _one(pattern: str, text: str, what: str) -> str:
    found = re.findall(pattern, text, re.DOTALL)
    if len(found) != 1:
        raise ValueError(f"expected one {what}, found {len(found)}")
    return found[0]


def _line(raw: str) -> str:
    """Text of an attribute or of markup without elements, on one line."""
    return " ".join(html.unescape(raw).split())


# With the ways HTML and links can write the @. A picture can have a name that looks the same: logo@2x.png.
_ADDRESS = re.compile(r"[\w.%+-]+(?:@|%40|&#64;|&#x40;)([a-z0-9-]+(?:\.[a-z0-9-]+)+)", re.ASCII | re.IGNORECASE)
_PICTURE = (".png", ".jpg", ".jpeg", ".gif", ".webp", ".svg")


def _without_private_addresses(text: str) -> str:
    """The shop's own addresses are on its pages for everybody; those of people do not belong into a repository."""

    def replaced(found: re.Match[str]) -> str:
        domain = found[1].lower()
        own = domain == "oks.com.vn" or domain.endswith(".oks.com.vn")
        return found[0] if own or domain.endswith(_PICTURE) else "email@example.com"

    return _ADDRESS.sub(replaced, text)


class _TextParser(HTMLParser):
    _NEW_LINE = {"p", "br", "div", "li", "tr", "h1", "h2", "h3", "h4", "h5", "h6"}

    def __init__(self) -> None:
        super().__init__(convert_charrefs=True)
        self.parts: list[str] = []

    def handle_starttag(self, tag: str, attrs: list[tuple[str, str | None]]) -> None:
        if tag in self._NEW_LINE:
            self.parts.append("\n")

    def handle_endtag(self, tag: str) -> None:
        self.handle_starttag(tag, [])

    def handle_data(self, data: str) -> None:
        self.parts.append(data)


def _text(markup: str) -> str | None:
    """The text of some HTML, one line for each paragraph; None when there is none."""
    parser = _TextParser()
    parser.feed(markup)
    parser.close()
    lines = (" ".join(line.split()) for line in "".join(parser.parts).split("\n"))
    return "\n".join(line for line in lines if line) or None


def _media(page: str, name: str) -> list[Record]:
    """The gallery. The head has some of the pictures in a larger size; no size is guessed for the others."""
    larger = {
        address.split("/products/")[-1]: address
        for address in map(html.unescape, re.findall(r'og:image:secure_url" content="([^"]*)"', page))
    }
    gallery = _one(r'<div id="sync1"(.*?)<div id="sync2"', page, "gallery")
    media = []
    for src, alt in re.findall(r'<img class="sp-image" src="([^"]*)"\s*alt="([^"]*)"', gallery):
        address = "https:" + html.unescape(src)
        # The theme puts the name of the product where nobody has described the picture.
        described = _line(alt) if _line(alt) != name else None
        media.append(
            {
                "url": larger.get(address.split("/products/")[-1], address),
                "alt": described or None,
                "width": None,
                "height": None,
            }
        )
    return media


def parse_page(page: str) -> Page:
    """Reads one product page; a ValueError means that the page does not have the layout this was written for."""
    page = _without_private_addresses(page)
    name = _line(_one(r'<h1\s+itemprop="name">(.*?)</h1>', page, "name"))
    title = _line(_one(r"<title>(.*?)</title>", page, "title"))
    vendor = json.loads(_one(r'meta\.product = \{"id": \d+, "vendor": ("(?:[^"\\]|\\.)*")', page, "vendor")).strip()
    crumbs = _one(r'<div class="breadcrumbs">(.*?)</ul>', page, "breadcrumb")
    # Between the home page, whose address starts with a slash, and the product, which is no link.
    links = re.findall(r'<a href="([^"/][^"]*)"[^>]*>(.*?)</a>', crumbs, re.DOTALL)
    category = (links[-1][0], _line(links[-1][1])) if links else None
    # The markup of a description may close more than it opens, so it ends where the next part of the layout starts.
    description = _one(
        r'<div id="description" class="tab-pane fade in active">(.*?)</div>\s*<div id="reviews" class="tab-pane fade">',
        page,
        "description",
    ).strip()
    summary = _one(r'<p class="des_content">(.*?)</p>\s*</div>\s*<form action="/cart/add"', page, "summary")

    product = {
        "sourceId": _one(r'meta\.product = \{"id": (\d+)', page, "product id"),
        "name": name,
        "slug": _one(r'<link rel="canonical" href="https://www\.oks\.com\.vn/([^"/]+)"', page, "address"),
        "status": "PUBLISHED",
        # Sapo has no id for a vendor: the name is what tells one from another.
        "brandSourceId": vendor or None,
        "primaryCategorySourceId": category[0] if category else None,
        "categorySourceIds": [category[0]] if category else [],
        "summary": _text(summary),
        "descriptionHtml": description or None,
        "specifications": [],
        "variants": [
            {
                "sourceId": _one(r'name="variantId" value="(\d+)"', page, "variant"),
                "name": None,
                "sku": None,
                "price": {"amount": _one(r'"type": "[^"]*", "price": ([\d.]+)', page, "price"), "currency": "VND"},
                "priceVisible": True,
            }
        ],
        "media": _media(page, name),
        "documents": [],
        "seoTitle": title if title != name else None,
        "seoDescription": _line(_one(r'<meta name="description" content="([^"]*)"', page, "meta description")) or None,
    }
    return Page(product, category)


def _category(slug: str, name: str, parent: str | None, position: int) -> Record:
    # The pages do not show the id of a category, so its address stands for it.
    return {"sourceId": slug, "name": name, "slug": slug, "parentSourceId": parent, "position": position}


def parse_menu(page: str) -> list[Record]:
    """The two levels of the category menu on /collections/all, in its order."""
    start = page.find('<ul class="menu_index_lv1')
    if start < 0:
        raise ValueError("the page has no category menu")
    categories: list[Record] = []
    parent: str | None = None
    tops = below = 0
    for level, slug, name in re.findall(
        r'<li class="(li_lv1|li_cate_lv2)[^"]*">\s*<a href="/([^"/]+)">(?:<i[^>]*></i>)?(.*?)</a>', page[start:], re.DOTALL
    ):
        if level == "li_lv1":
            categories.append(_category(slug, _line(name), None, tops))
            parent, below = slug, 0
            tops += 1
        else:
            categories.append(_category(slug, _line(name), parent, below))
            below += 1
    return categories


class SeoTexts(NamedTuple):
    title: str | None
    description: str | None


def parse_inventory(text: str) -> dict[str, SeoTexts]:
    """Title and description of every page of the shop that answered, by slug. crawl.py wrote them as the pages have them."""
    rows = csv.DictReader(io.StringIO(text, newline=""))
    missing = {"slug", "status", "title", "description"}.difference(rows.fieldnames or ())
    if missing:
        raise ValueError(f"the inventory has no column {', '.join(sorted(missing))}")
    pages: dict[str, SeoTexts] = {}
    for row in rows:
        # What a row is too short for is None, and not the empty text of a page that has nothing there.
        absent = [column for column in ("slug", "status", "title", "description") if row[column] is None]
        if absent:
            raise ValueError(f"the row of {row['slug']!r} in the inventory is too short: no {', '.join(absent)}")
        if row["slug"] and row["status"] == "200":
            pages[row["slug"]] = SeoTexts(_seo_text(row["title"], " "), _seo_text(row["description"], "\n"))
    return pages


def _seo_text(raw: str, line_break: str) -> str | None:
    """As the page has it, but for the line breaks: a title is one line."""
    lines = (line.strip() for line in _without_private_addresses(raw).splitlines())
    return line_break.join(line for line in lines if line) or None


def add_seo_texts(categories: list[Record], pages: dict[str, SeoTexts]) -> None:
    """Null for a category whose page has none, or is not in the inventory."""
    for category in categories:
        texts = pages.get(category["slug"], SeoTexts(None, None))
        category["seoTitle"] = texts.title
        category["seoDescription"] = texts.description


# --------------------------------------------------------------------------------------------------------------------
# Sample products, made by hand: what no page of the shop has. Their names say so, because they look like real ones.
# --------------------------------------------------------------------------------------------------------------------

SAMPLE_BRAND = {"sourceId": "du-lieu-mau", "name": "Thương hiệu mẫu"}


def _sample(key: str, name: str, **members: Any) -> Record:
    product: Record = {
        "sourceId": f"du-lieu-mau-{key}",
        "name": f"Dữ liệu mẫu: {name}",
        "slug": f"du-lieu-mau-{key}",
        "status": "PUBLISHED",
        "brandSourceId": None,
        "primaryCategorySourceId": None,
        "categorySourceIds": [],
        "summary": None,
        "descriptionHtml": None,
        "specifications": [],
        "variants": [{"sourceId": None, "name": None, "sku": None, "price": None, "priceVisible": True}],
        "media": [],
        "documents": [],
        "seoTitle": None,
        "seoDescription": None,
    }
    product.update(members)
    return product


def _long_description() -> str:
    paragraphs = [
        f"<h3>Phần {part}</h3>"
        + "".join(
            f"<p>Đoạn {part}.{number} là chữ mẫu, dùng để xem trang hiển thị một mô tả rất dài như thế nào. "
            "Nội dung này không nói về sản phẩm nào có thật và không dùng để báo giá.</p>"
            for number in range(1, 9)
        )
        for part in range(1, 13)
    ]
    columns = range(1, 15)
    head = "".join(f"<th>Cột mẫu {column}</th>" for column in columns)
    rows = "".join(
        "<tr>" + "".join(f"<td>Mẫu {row}-{column}</td>" for column in columns) + "</tr>" for row in range(1, 31)
    )
    table = f"<table><thead><tr>{head}</tr></thead><tbody>{rows}</tbody></table>"
    return "<h2>Bảng rộng</h2>" + table + "<h2>Văn bản dài</h2>" + "".join(paragraphs)


def sample_products(categories: list[Record]) -> list[Record]:
    group, inside = categories[0]["sourceId"], categories[1]["sourceId"]
    return [
        _sample(
            "day-du",
            "sản phẩm có đủ mọi trường",
            brandSourceId=SAMPLE_BRAND["sourceId"],
            primaryCategorySourceId=inside,
            categorySourceIds=[group, inside],
            summary="Sản phẩm không có thật, để xem trang khi mọi trường đều có dữ liệu.\nGiá và mã đều là số mẫu.",
            descriptionHtml="<h2>Mô tả mẫu</h2><p>Chữ <strong>đậm</strong>, chữ <em>nghiêng</em>, 10<sup>-3</sup> m"
            "<sup>2</sup>.</p><ul><li>Mục mẫu một</li><li>Mục mẫu hai</li></ul>",
            specifications=[
                {"label": "Điện áp (mẫu)", "value": "220 V"},
                {"label": "Công suất (mẫu)", "value": "750 W"},
            ],
            variants=[
                {
                    "sourceId": "du-lieu-mau-1",
                    "name": "Loại mẫu 1",
                    "sku": "MAU-001",
                    "price": {"amount": "1250000", "currency": "VND"},
                    "priceVisible": True,
                },
                {
                    "sourceId": "du-lieu-mau-2",
                    "name": "Loại mẫu 2 (giá đang ẩn)",
                    "sku": "MAU-002",
                    "price": {"amount": "2500000", "currency": "VND"},
                    "priceVisible": False,
                },
            ],
            media=[
                {
                    # A picture of the shop itself, from the description of its welding electrodes, with the size it has there.
                    "url": "https://bizweb.dktcdn.net/100/179/443/files/"
                    "que-percentage-20h-percentage-c3-percentage-a0n.jpg?v=1642058577094",
                    "alt": "Ảnh mẫu",
                    "width": 750,
                    "height": 234,
                }
            ],
            documents=[{"name": "Tài liệu mẫu (link không có thật)", "url": "https://example.com/tai-lieu-mau.pdf"}],
            seoTitle="Dữ liệu mẫu: tiêu đề SEO riêng",
            seoDescription="Dữ liệu mẫu: mô tả SEO riêng.",
        ),
        _sample("toi-thieu", "sản phẩm chỉ có tên"),
        _sample(
            "mo-ta-dai",
            "mô tả rất dài có bảng rộng",
            primaryCategorySourceId=group,
            categorySourceIds=[group],
            descriptionHtml=_long_description(),
        ),
    ]


# --------------------------------------------------------------------------------------------------------------------
# The file
# --------------------------------------------------------------------------------------------------------------------


def build(collections: str, pages: dict[str, str], inventory: dict[str, SeoTexts]) -> Record:
    """Puts the import file together. The pages come by the name they were saved under, which is their slug."""
    categories = parse_menu(collections)
    known = {category["sourceId"] for category in categories}
    tops = sum(category["parentSourceId"] is None for category in categories)
    products: list[Record] = []
    seen: dict[str, str] = {}
    others: dict[str, str] = {}
    for saved_as, page in sorted(pages.items()):
        try:
            product, category = parse_page(page)
            if product["slug"] != saved_as:
                raise ValueError(f"the page says its address is {product['slug']}")
            if product["sourceId"] in seen:
                raise ValueError(f"product {product['sourceId']} is in {seen[product['sourceId']]} already")
        except ValueError as e:
            raise ValueError(f"{saved_as}: {e}") from e
        seen[product["sourceId"]] = saved_as
        products.append(product)
        if category and category[0] not in known:
            others[category[0]] = category[1]
    # Categories the menu leaves out; the pages do not say where they belong.
    categories += [_category(slug, name, None, tops + i) for i, (slug, name) in enumerate(sorted(others.items()))]
    add_seo_texts(categories, inventory)
    vendors = sorted({product["brandSourceId"] for product in products if product["brandSourceId"]})
    return {
        "formatVersion": FORMAT_VERSION,
        "brands": [{"sourceId": vendor, "name": vendor} for vendor in vendors] + [SAMPLE_BRAND],
        "categories": categories,
        "products": products + sample_products(categories),
    }


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--pages", type=Path, required=True, help="folder with the saved product pages, <slug>.html")
    parser.add_argument("--collections", type=Path, required=True, help="the saved page /collections/all")
    parser.add_argument("--inventory", type=Path, required=True, help="docs/baseline/url-inventory.csv")
    parser.add_argument("--out", type=Path, required=True)
    args = parser.parse_args(argv)
    try:
        pages = {file.stem: file.read_text(encoding="utf-8") for file in args.pages.glob("*.html")}
        if not pages:
            raise ValueError(f"no *.html in {args.pages}")
        inventory = parse_inventory(args.inventory.read_text(encoding="utf-8"))
        catalogue = build(args.collections.read_text(encoding="utf-8"), pages, inventory)
    except (OSError, ValueError) as e:
        print(f"error: {e}", file=sys.stderr)
        return 1
    args.out.write_text(json.dumps(catalogue, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")
    counts = ", ".join(f"{len(catalogue[kind])} {kind}" for kind in ("brands", "categories", "products"))
    print(f"{args.out}: {counts}", file=sys.stderr)
    return 0


if __name__ == "__main__":
    sys.exit(main())
