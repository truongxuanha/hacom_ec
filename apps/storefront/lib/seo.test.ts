import { describe, expect, it } from "vitest";
import type { Category, Product } from "./api";
import { categoryMetadata, categoryStructuredData, productMetadata, structuredData } from "./seo";

const SITE = "https://www.oks.com.vn";

const BARE: Product = {
  id: "0197f3a0-0000-7abc-8def-000000000001",
  slug: "passbox",
  name: "Passbox phòng sạch",
  brand: null,
  breadcrumb: [],
  descriptionHtml: null,
  documents: [],
  media: [],
  primaryCategoryId: null,
  seoDescription: null,
  seoTitle: null,
  specifications: [],
  summary: null,
  variants: [{ id: "0197f3a0-0000-7abd-8def-000000000001", name: null, price: null, sku: null }],
};

const variant = (part: Partial<Product["variants"][number]>) => ({ ...BARE.variants[0]!, ...part });
const metadata = (part: Partial<Product> = {}) => productMetadata({ ...BARE, ...part }, SITE);
const descriptionOf = (part: Partial<Product>) => metadata(part).description;

function read(part: Partial<Product> = {}) {
  const [product, breadcrumb] = JSON.parse(structuredData({ ...BARE, ...part }, SITE)) as Record<string, unknown>[];
  return { product: product!, breadcrumb: breadcrumb! };
}

describe("the title", () => {
  it("is the one for search engines, without an addition", () => {
    expect(metadata({ seoTitle: "Passbox | OKS" }).title).toBe("Passbox | OKS");
  });

  it.each([null, "", "  "])("is the name of the product when that is %j", (seoTitle) => {
    expect(metadata({ seoTitle }).title).toBe("Passbox phòng sạch");
  });
});

describe("the description", () => {
  const all = { seoDescription: "Cho Google", summary: "Tóm tắt", descriptionHtml: "<p>Mô tả</p>" };

  it("is the one for search engines, then the summary, then the description of the product", () => {
    expect(descriptionOf(all)).toBe("Cho Google");
    expect(descriptionOf({ ...all, seoDescription: null })).toBe("Tóm tắt");
    expect(descriptionOf({ ...all, seoDescription: " ", summary: "" })).toBe("Mô tả");
  });

  it.each([null, "", '<p><img src="https://cdn.example/a.jpg"></p>'])("is left out when all there is is %j", (html) => {
    const { description, openGraph } = metadata({ descriptionHtml: html });
    expect(description).toBeUndefined();
    expect(openGraph?.description).toBeUndefined();
    expect(read({ descriptionHtml: html }).product).not.toHaveProperty("description");
  });

  it("has the lines of a summary in one", () => {
    expect(descriptionOf({ summary: "Dòng một.\nDòng hai." })).toBe("Dòng một. Dòng hai.");
  });

  it("is not cut when somebody wrote it for this purpose", () => {
    const long = "từ ".repeat(100).trim();
    expect(descriptionOf({ seoDescription: long })).toBe(long);
    expect(descriptionOf({ summary: long })).toBe(long);
  });

  describe("taken from the description of the product", () => {
    const cut = (text: string) => descriptionOf({ descriptionHtml: `<p>${text}</p>` });

    it("has 160 characters at most", () => {
      expect(cut("a".repeat(160))).toBe("a".repeat(160));
      expect(cut(`${"a".repeat(79)} ${"b".repeat(80)}`)).toHaveLength(160);
    });

    it("ends with a whole word", () => {
      expect(cut(`${"a".repeat(150)} ${"b".repeat(20)}`)).toBe("a".repeat(150));
      expect(cut(`${"a".repeat(160)} b`)).toBe("a".repeat(160));
    });

    it("cuts a word only when it is longer than that itself", () => {
      expect(cut("a".repeat(170))).toBe("a".repeat(160));
    });

    it("never ends inside a character", () => {
      // Decomposed: a letter and two marks. And one that is two UTF-16 units.
      for (const character of ["ệ".normalize("NFD"), "😀"]) {
        expect(cut(character.repeat(170))).toBe(character.repeat(160));
      }
    });
  });
});

describe("the address", () => {
  it("is absolute, of the site and with the current slug", () => {
    expect(metadata().alternates?.canonical).toBe("https://www.oks.com.vn/passbox");
    expect(metadata().openGraph?.url).toBe("https://www.oks.com.vn/passbox");
    expect(read().product.url).toBe("https://www.oks.com.vn/passbox");
  });
});

describe("Open Graph", () => {
  it("has what a shared link shows", () => {
    const part = {
      seoTitle: "Tiêu đề",
      summary: "Tóm tắt",
      media: [
        { url: "https://cdn.example/a.jpg", alt: "Mặt trước", width: 800, height: 600, variants: [], fallbackUrl: null },
        { url: "https://cdn.example/b.jpg", alt: null, width: null, height: null, variants: [], fallbackUrl: null },
      ],
    };
    expect(metadata(part).openGraph).toEqual({
      type: "website",
      siteName: "OKS Việt Nam",
      locale: "vi_VN",
      title: "Tiêu đề",
      description: "Tóm tắt",
      url: "https://www.oks.com.vn/passbox",
      images: [{ url: "https://cdn.example/a.jpg", alt: "Mặt trước", width: 800, height: 600 }],
    });
  });

  describe("of a processed picture shows the JPEG", () => {
    const JPEG = "https://pictures.example/i/abc/1200.jpg";
    const imageOf = (width: number | null, height: number | null) =>
      metadata({
        media: [
          {
            url: "https://cdn.example/a.jpg",
            alt: "Mặt trước",
            width,
            height,
            variants: [{ url: "https://pictures.example/i/abc/160.avif", width: 160 }],
            fallbackUrl: JPEG,
          },
        ],
      }).openGraph?.images;

    it.each([
      [1280, 853, 1200, 800],
      [1280, 3, 1200, 3],
      [2000, 1, 1200, 1],
      [1200, 900, 1200, 900],
      [300, 200, 300, 200],
    ])("%i × %i as %i × %i", (width, height, shownWidth, shownHeight) => {
      expect(imageOf(width, height)).toEqual([{ url: JPEG, alt: "Mặt trước", width: shownWidth, height: shownHeight }]);
    });

    it("without its size when that is not known", () => {
      expect(imageOf(null, null)).toEqual([{ url: JPEG, alt: "Mặt trước" }]);
    });
  });

  it("does without the size of the picture, and names it after the product when it has no text", () => {
    const media = [{ url: "https://cdn.example/b.jpg", alt: null, width: null, height: null, variants: [], fallbackUrl: null }];
    expect(metadata({ media }).openGraph?.images).toEqual([
      { url: "https://cdn.example/b.jpg", alt: "Passbox phòng sạch" },
    ]);
  });

  it("has no picture when the product has none", () => {
    expect(metadata().openGraph?.images).toEqual([]);
  });
});

describe("the structured data", () => {
  it("of a product with everything", () => {
    const { product, breadcrumb } = read({
      brand: { id: "b", name: "Airtech" },
      summary: "Tóm tắt",
      media: [
        { url: "https://cdn.example/a.jpg", alt: null, width: null, height: null, variants: [], fallbackUrl: null },
        { url: "https://cdn.example/b.jpg", alt: null, width: null, height: null, variants: [], fallbackUrl: null },
      ],
      breadcrumb: [{ id: "c", name: "Phòng sạch", slug: "phong-sach" }],
      variants: [variant({ sku: "PB-01", price: { amount: "1250000.50", currency: "VND" } })],
    });
    expect(product).toEqual({
      "@context": "https://schema.org",
      "@type": "Product",
      name: "Passbox phòng sạch",
      url: "https://www.oks.com.vn/passbox",
      description: "Tóm tắt",
      image: ["https://cdn.example/a.jpg", "https://cdn.example/b.jpg"],
      sku: "PB-01",
      brand: { "@type": "Brand", name: "Airtech" },
      offers: {
        "@type": "Offer",
        url: "https://www.oks.com.vn/passbox",
        price: "1250000.50",
        priceCurrency: "VND",
      },
    });
    expect(breadcrumb).toEqual({
      "@context": "https://schema.org",
      "@type": "BreadcrumbList",
      itemListElement: [
        { "@type": "ListItem", position: 1, name: "Trang chủ", item: "https://www.oks.com.vn/" },
        { "@type": "ListItem", position: 2, name: "Sản phẩm", item: "https://www.oks.com.vn/collections/all" },
        { "@type": "ListItem", position: 3, name: "Phòng sạch", item: "https://www.oks.com.vn/phong-sach" },
        { "@type": "ListItem", position: 4, name: "Passbox phòng sạch", item: "https://www.oks.com.vn/passbox" },
      ],
    });
  });

  it("names the JPEG of a picture that is processed, and the first address of one that is not", () => {
    const { product } = read({
      media: [
        { url: "https://cdn.example/a.jpg", alt: null, width: 300, height: 300, variants: [], fallbackUrl: "https://pictures.example/i/abc/300.jpg" },
        { url: "https://cdn.example/b.jpg", alt: null, width: null, height: null, variants: [], fallbackUrl: null },
      ],
    });
    expect(product.image).toEqual(["https://pictures.example/i/abc/300.jpg", "https://cdn.example/b.jpg"]);
  });

  it("of a product that only has a name leaves everything else out", () => {
    const { product, breadcrumb } = read();
    expect(Object.keys(product)).toEqual(["@context", "@type", "name", "url"]);
    expect(breadcrumb.itemListElement).toHaveLength(3);
  });

  it("offers what the page shows: a price of another variant is not mentioned", () => {
    const hidden = variant({ sku: "A" });
    const text = structuredData(
      { ...BARE, variants: [hidden, variant({ sku: "B", price: { amount: "777000", currency: "VND" } })] },
      SITE,
    );
    expect(text).not.toContain("offers");
    expect(text).not.toContain("777000");
  });

  it("cannot end its script element, and stays what it was", () => {
    const name = "A</script><script>alert(1)</script><!--\u2028\u2029&";
    const text = structuredData({ ...BARE, name }, SITE);
    expect(text).not.toMatch(/[<\u2028\u2029]/);
    expect(read({ name }).product.name).toBe(name);
  });
});

describe("a list of products", () => {
  const CATEGORY: Category = {
    id: "0197f3a0-0000-7abc-8def-000000000900",
    name: "Quần áo phòng sạch",
    slug: "quan-ao",
    seoTitle: "Quần áo | OKS",
    seoDescription: "Cho\nGoogle",
    breadcrumb: [{ name: "Phòng sạch", slug: "phong-sach" }],
    children: [],
  };

  it("has the title and the description for search engines", () => {
    expect(categoryMetadata(CATEGORY, 1, SITE)).toMatchObject({
      title: "Quần áo | OKS",
      description: "Cho Google",
      alternates: { canonical: `${SITE}/quan-ao` },
      openGraph: { title: "Quần áo | OKS", description: "Cho Google", url: `${SITE}/quan-ao` },
    });
  });

  it("falls back to the name, and to no description", () => {
    const { title, description } = categoryMetadata({ ...CATEGORY, seoTitle: " ", seoDescription: null }, 1, SITE);
    expect([title, description]).toEqual(["Quần áo phòng sạch", undefined]);
  });

  it("says from page 2 on which page it is, with an address of its own and no second description", () => {
    const { title, description, alternates, openGraph } = categoryMetadata(CATEGORY, 2, SITE);
    expect(title).toBe("Quần áo | OKS - Trang 2");
    expect(description).toBeUndefined();
    expect(openGraph?.description).toBeUndefined();
    expect(alternates?.canonical).toBe(`${SITE}/quan-ao?page=2`);
  });

  it("is called the same everywhere when it has every product", () => {
    expect(categoryMetadata(null, 3, SITE)).toMatchObject({
      title: "Tất cả sản phẩm - Trang 3",
      alternates: { canonical: `${SITE}/collections/all?page=3` },
    });
  });

  it("has the way to it", () => {
    const wayOf = (category: Category | null) => {
      const [breadcrumb] = JSON.parse(categoryStructuredData(category, SITE)) as [
        { "@type": string; itemListElement: { position: number; name: string; item: string }[] },
      ];
      expect(breadcrumb["@type"]).toBe("BreadcrumbList");
      return breadcrumb.itemListElement.map(({ position, name, item }) => [position, name, item]);
    };
    expect(wayOf(CATEGORY)).toEqual([
      [1, "Trang chủ", `${SITE}/`],
      [2, "Sản phẩm", `${SITE}/collections/all`],
      [3, "Phòng sạch", `${SITE}/phong-sach`],
      [4, "Quần áo phòng sạch", `${SITE}/quan-ao`],
    ]);
    expect(wayOf(null)).toEqual([
      [1, "Trang chủ", `${SITE}/`],
      [2, "Tất cả sản phẩm", `${SITE}/collections/all`],
    ]);
  });
});
