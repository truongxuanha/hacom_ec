import { readFileSync } from "node:fs";
import { describe, expect, it } from "vitest";
import { breadcrumbOf, CATEGORIES, COLUMNS, MAIN_LINKS, SUPPLIERS } from "./navigation";

const read = (path: string) => readFileSync(new URL(`../../../${path}`, import.meta.url), "utf8");
const addresses = (path: string) =>
  read(path)
    .split("\n")
    .map((line) => line.split(",")[0]!.replace("https://www.oks.com.vn", ""));

const inventory = new Set(addresses("docs/baseline/url-inventory.csv"));
const hrefsOf = (links: readonly { href: string }[]) => links.map(({ href }) => href);

describe("the category menu", () => {
  it("only has addresses of the current site", () => {
    const hrefs = CATEGORIES.flatMap((group) => [group.href, ...hrefsOf(group.children)]);
    expect(hrefs).toHaveLength(27);
    expect(hrefs.filter((href) => !inventory.has(href))).toEqual([]);
  });

  it("is the tree of the current site: names, addresses and order", () => {
    interface Category {
      sourceId: string;
      name: string;
      slug: string;
      parentSourceId: string | null;
    }
    const { categories } = JSON.parse(read("tools/seed/catalog-dev.json")) as { categories: Category[] };
    // The site writes "Điện& Tự"; the specification has the space.
    const link = ({ name, slug }: Category) => ({ name: name.replace(/(\S)& /, "$1 & "), href: `/${slug}` });
    const childrenOf = (id: string | null) => categories.filter(({ parentSourceId }) => parentSourceId === id);
    const tree = childrenOf(null)
      .map((group) => ({ ...link(group), children: childrenOf(group.sourceId).map(link) }))
      // The others are pages outside the menu (spec, section 8.6).
      .filter(({ children }) => children.length > 0);
    expect(CATEGORIES.map(({ name, href, children }) => ({ name, href, children }))).toEqual(tree);
  });
});

it("every other link leads to a page of the current site", () => {
  const hrefs = [...hrefsOf(MAIN_LINKS), ...hrefsOf(COLUMNS.information), SUPPLIERS.href];
  // In no sitemap, but on every page: docs/baseline/README.md.
  const known = new Set([...inventory, "/collections/all"]);
  expect(hrefs.filter((href) => !known.has(href))).toEqual([]);
});

it("the way to a product leads over all products and then its categories", () => {
  const breadcrumb = [
    { id: "1", name: "Phòng sạch", slug: "phong-sach" },
    { id: "2", name: "Quần áo", slug: "quan-ao" },
  ];
  expect(breadcrumbOf({ breadcrumb })).toEqual([
    { name: "Trang chủ", href: "/" },
    { name: "Sản phẩm", href: "/collections/all" },
    { name: "Phòng sạch", href: "/phong-sach" },
    { name: "Quần áo", href: "/quan-ao" },
  ]);
  expect(breadcrumbOf({ breadcrumb: [] })).toHaveLength(2);
});
