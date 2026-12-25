import { afterAll, afterEach, beforeAll, beforeEach, describe, expect, it } from "vitest";
import { FakeApi, PAGE_SIZE } from "./fake-api";
import { build, start, type Running } from "./storefront";

const REVALIDATE_KEY = "revalidate-key-of-the-test-0123456789";
const id = (n: number) => `0197f3a0-0000-7abc-8def-${String(n).padStart(12, "0")}`;

const api = new FakeApi();
let site: Running;
/** Pages stay cached for the whole run, so each test has a category of its own. */
let count = 0;
let slug: string;
let categoryId: string;

beforeAll(async () => {
  const settings = {
    OKS_API_BASE_URL: await api.start(),
    OKS_INTERNAL_KEY: "internal-key-of-the-test-0123456789",
    OKS_REVALIDATE_KEY: REVALIDATE_KEY,
    SITE_URL: "http://localhost:3000",
    SITE_ENV: "staging",
  };
  await build(settings, { incompletePage: 1 });
  // Also /collections/all, which has no parameter: the build has no backend to ask.
  expect(api.takeRequests()).toEqual([]);
  site = await start(settings);
});

afterAll(async () => {
  await site?.stop();
  api.stop();
});

beforeEach(() => {
  slug = `category-${++count}`;
  categoryId = id(count * 1000);
  api.addCategory(slug, { id: categoryId, name: `Danh mục ${count}` });
  fill(2 * PAGE_SIZE + 2);
  api.takeRequests();
});

afterEach(() => {
  api.mode = "answering";
  api.failingPaths.clear();
  api.missingPaths.clear();
  api.products.clear();
  api.categories.clear();
});

/** Products 1 to `size` of the category: the last one is the newest, and the last by name as well. */
function fill(size: number) {
  for (let n = 1; n <= size; n++) {
    api.add(`${slug}-p${n}`, { id: id(count * 1000 + n), name: `Hàng ${String(n).padStart(2, "0")}`, categoryId });
  }
}

async function get(path: string) {
  const response = await fetch(`${site.origin}${path}`, { redirect: "manual" });
  const html = await response.text();
  return {
    status: response.status,
    cache: response.headers.get("x-nextjs-cache"),
    control: response.headers.get("Cache-Control"),
    location: response.headers.get("Location"),
    /** React puts comments between two pieces of text. */
    html: html.replaceAll("<!-- -->", ""),
    h1: /<h1[^>]*>(.*?)<\/h1>/.exec(html)?.[1],
    title: /<title>(.*?)<\/title>/.exec(html)?.[1],
    canonical: [...html.matchAll(/<link rel="canonical" href="([^"]*)"/g)].map(([, href]) => href).join(),
    /** The names on the cards, in their order. */
    names: [...html.matchAll(/<article.*?aria-label="Xem (.*?)"/gs)].map(([, name]) => name),
  };
}

const paths = () => api.takeRequests().map(({ path }) => path);

async function revalidate(...tags: string[]) {
  const { status } = await fetch(`${site.origin}/internal/revalidate`, {
    method: "POST",
    headers: { "X-OKS-Revalidate-Key": REVALIDATE_KEY },
    body: JSON.stringify({ tags }),
  });
  expect(status).toBe(204);
}

const name = (n: number) => `Hàng ${String(n).padStart(2, "0")}`;
const FIRST = [name(50), name(27)];
const SECOND = [name(26), name(3)];
const ends = (names: (string | undefined)[]) => [names[0], names.at(-1)];

describe.each([
  { kind: "a category", at: () => `/${slug}`, list: () => `/api/v1/categories/${slug}/products` },
  { kind: "all products", at: () => "/collections/all", list: () => "/api/v1/products" },
])("$kind", ({ kind, at, list }) => {
  beforeEach(async () => {
    await revalidate("products");
  });

  it.each([
    // query, path of the list, first and last product, query of the canonical address
    ["", "", FIRST, ""],
    ["?page=2", "?page=2", SECOND, "?page=2"],
    ["?page=3", "?page=3", [name(2), name(1)], "?page=3"],
    ["?sort=name-asc", "?sort=name-asc", [name(1), name(24)], ""],
    ["?sort=name-asc&page=2", "?sort=name-asc&page=2", [name(25), name(48)], "?page=2"],
    ["?page=2&sort=name-desc", "?sort=name-desc&page=2", SECOND, "?page=2"],
    ["?page=2&utm_source=zalo", "?page=2", SECOND, "?page=2"],
    ["?sort=evil&page=2", "?page=2", SECOND, "?page=2"],
    ["?sort=newest&page=2", "?page=2", SECOND, "?page=2"],
    ["?sort=name-asc&page=1", "?sort=name-asc", [name(1), name(24)], ""],
    ["?page=1", "", FIRST, ""],
    ["?page=0", "", FIRST, ""],
    ["?page=02", "", FIRST, ""],
    ["?page=abc", "", FIRST, ""],
    ["?page=-2", "", FIRST, ""],
    ["?page=2x", "", FIRST, ""],
    ["?page=10000", "", FIRST, ""],
    ["?page=", "", FIRST, ""],
    ["?sort=evil", "", FIRST, ""],
    ["?utm_source=zalo", "", FIRST, ""],
  ])("with %j is built once and then kept", async (query, asked, products, canonical) => {
    const first = await get(`${at()}${query}`);
    expect(first.status).toBe(200);
    expect(ends(first.names)).toEqual(products);
    expect(first.canonical).toBe(`http://localhost:3000${at()}${canonical}`);
    expect(paths().filter((path) => path.includes("products"))).toEqual([`${list()}${asked}`]);

    const second = await get(`${at()}${query}`);
    expect([second.status, second.cache]).toEqual([200, "HIT"]);
    expect(second.control).toMatch(/s-maxage=3600/);
    expect(second.names).toEqual(first.names);
    expect(paths()).toEqual([]);
  });

  it("shares one page among the addresses that differ in what is ignored", async () => {
    await get(at());
    await get(`${at()}?page=2`);
    api.takeRequests();
    for (const query of ["?page=1", "?page=abc", "?utm_source=a", "?page=2&utm_source=b", "?sort=evil&page=2"]) {
      expect((await get(`${at()}${query}`)).cache, query).toBe("HIT");
    }
    expect(paths()).toEqual([]);
  });

  it.each(["?page=4", "?page=10", "?page=9999", "?sort=name-asc&page=4"])("has nothing at %s, which is kept", async (query) => {
    const first = await get(`${at()}${query}`);
    expect([first.status, first.canonical]).toEqual([404, ""]);
    api.takeRequests();
    const second = await get(`${at()}${query}`);
    expect([second.status, second.cache]).toEqual([404, "HIT"]);
    expect(paths()).toEqual([]);
  });

  it("loses its last page when the products of it are hidden, and has it again with new ones", async () => {
    const tag = kind === "a category" ? `category:${categoryId}` : "products";
    expect((await get(`${at()}?page=3`)).names).toHaveLength(2);
    for (const n of [1, 2]) api.products.delete(`${slug}-p${n}`);
    expect((await get(`${at()}?page=3`)).cache).toBe("HIT");
    await revalidate(tag);
    expect((await get(`${at()}?page=3`)).status).toBe(404);
    expect((await get(`${at()}?page=2`)).names).toHaveLength(PAGE_SIZE);

    fill(1);
    await revalidate(tag);
    expect((await get(`${at()}?page=3`)).names).toEqual([name(1)]);
  });

  it("is renewed in every page and order when a category changed", async () => {
    const queries = ["", "?page=2", "?sort=name-asc&page=2"];
    for (const query of queries) await get(`${at()}${query}`);
    await revalidate(`product:${id(999_999)}`, `category:${id(999_998)}`);
    for (const query of queries) expect((await get(`${at()}${query}`)).cache).toBe("HIT");
    api.addCategory(slug, { id: categoryId, name: "Tên mới" });
    await revalidate("categories");
    for (const query of queries) expect((await get(`${at()}${query}`)).html).toContain("Tên mới");
  });

  it("fails without its products, and that is not kept", async () => {
    api.failingPaths.add(`${list()}?page=2`);
    const failed = await get(`${at()}?page=2`);
    expect(failed.status).toBe(500);
    expect(failed.control).toMatch(/no-store/);
    expect(paths().filter((path) => path.includes("products"))).toEqual([`${list()}?page=2`]);
    api.failingPaths.clear();
    expect((await get(`${at()}?page=2`)).status).toBe(200);
  });

  it.each(["", "?sort=name-asc"])("fails when the API has no first page at %j, and is right as soon as it has", async (query) => {
    api.missingPaths.add(`${list()}${query}`);
    for (let i = 0; i < 2; i++) {
      const failed = await get(`${at()}${query}`);
      expect(failed.status).toBe(500);
      expect(failed.control).toMatch(/no-store/);
      expect(paths()).toContain(`${list()}${query}`);
    }
    api.missingPaths.clear();
    expect((await get(`${at()}${query}`)).status).toBe(200);
    expect((await get(`${at()}${query}`)).cache).toBe("HIT");
  });

  it("has a later page again when both tags expire, after an API that did not know the lists", async () => {
    api.missingPaths.add(`${list()}?page=2`);
    expect((await get(`${at()}?page=2`)).status).toBe(404);
    api.missingPaths.clear();
    expect((await get(`${at()}?page=2`)).status).toBe(404);
    await get(`/${slug}-p1`);
    await revalidate("products", "categories");
    expect((await get(`${at()}?page=2`)).status).toBe(200);
    // Which a restart of the storefront would lose.
    expect((await get(`/${slug}-p1`)).cache).toBe("HIT");
  });

  it.each([
    "/view/newest/1", "/view/newest/2", "/view/name-asc/2", "/view/name-asc/2/", "/view/name-asc/2?page=3", "/VIEW/newest/2",
    "/%76iew/newest/2", "/view/newest/%32", "/view/newest/2.rsc", "//view/newest/2", "/view/evil/2", "/view/newest/02", "/view",
  ])("has no second address %s", async (path) => {
    const response = await fetch(`${site.origin}${at()}${path}`);
    expect(response.status).toBe(404);
    expect(await response.text()).not.toContain("<article");
    expect(paths()).toEqual([]);
  });

  it("does without the categories next to it when they fail, for a short time", async () => {
    api.addCategory("nhom-khac", { id: id(999_100), name: "Nhóm khác" });
    await revalidate("categories");
    api.failingPaths.add("/api/v1/categories");
    const incomplete = await get(`${at()}?page=2`);
    expect(incomplete.status).toBe(200);
    expect(ends(incomplete.names)).toEqual(SECOND);
    expect(incomplete.html).not.toContain("Nhóm khác");
    expect(incomplete.control).toMatch(/s-maxage=1,/);

    api.failingPaths.clear();
    await new Promise((resolve) => setTimeout(resolve, 1100));
    // Gets the old page and starts the refresh.
    await get(`${at()}?page=2`);
    await expect.poll(async () => (await get(`${at()}?page=2`)).html).toContain("Nhóm khác");
    expect((await get(`${at()}?page=2`)).control).toMatch(/s-maxage=3600/);
  });

  it("answers HEAD like GET", async () => {
    for (const [query, status] of [["?page=2", 200], ["?page=4", 404]] as const) {
      await get(`${at()}${query}`);
      api.takeRequests();
      const head = await fetch(`${site.origin}${at()}${query}`, { method: "HEAD" });
      expect([head.status, head.headers.get("x-nextjs-cache"), await head.text()]).toEqual([status, "HIT", ""]);
      expect(paths()).toEqual([]);
    }
  });

  it.each([
    ["a prefetch", { RSC: "1", "Next-Router-Prefetch": "1" }],
    ["a prefetch of one segment", { RSC: "1", "Next-Router-Prefetch": "1", "Next-Router-Segment-Prefetch": "/_tree" }],
  ])("answers %s for the page that the address names", async (_name, headers) => {
    await get(at());
    await get(`${at()}?page=2`);
    api.takeRequests();
    const response = await fetch(`${site.origin}${at()}?page=2&_rsc=abc`, { headers });
    expect([response.status, response.headers.get("Content-Type")]).toEqual([200, "text/x-component"]);
    expect(response.headers.get("x-nextjs-rewritten-path")).toBe(`${at()}/view/newest/2`);
    expect(await response.text()).not.toContain(name(50));
    expect(paths()).toEqual([]);
  });

  it("answers the router of the browser from the cache as well", async () => {
    const headers = { RSC: "1" };
    const ask = () => fetch(`${site.origin}${at()}?page=2&_rsc=abc`, { headers });
    const first = await (await ask()).text();
    expect(first).toContain(name(26));
    expect(first).not.toContain(name(27));
    api.takeRequests();
    const second = await ask();
    expect(second.headers.get("x-nextjs-cache")).toBe("HIT");
    expect(second.headers.get("Content-Type")).toBe("text/x-component");
    expect(paths()).toEqual([]);
  });
});

describe("a category", () => {
  it("says what it is", async () => {
    api.addCategory("nhom", { id: id(999_000), name: "Nhóm" });
    api.addCategory(slug, {
      id: categoryId,
      name: "Van & Ống",
      parent: "nhom",
      seoTitle: "Van công nghiệp",
      seoDescription: "Van các loại",
    });
    const first = await get(`/${slug}`);
    expect([first.h1, first.title]).toEqual(["Van &amp; Ống", "Van công nghiệp"]);
    expect(first.html).toContain('<meta name="description" content="Van các loại"/>');
    const [, data = ""] = /<script type="application\/ld\+json">(.*?)<\/script>/s.exec(first.html) ?? [];
    const [breadcrumb] = JSON.parse(data) as [{ "@type": string; itemListElement: { name: string }[] }];
    expect(breadcrumb["@type"]).toBe("BreadcrumbList");
    expect(breadcrumb.itemListElement.map(({ name }) => name)).toEqual(["Trang chủ", "Sản phẩm", "Nhóm", "Van & Ống"]);

    const second = await get(`/${slug}?page=2&sort=name-asc`);
    expect([second.h1, second.title]).toEqual(["Van &amp; Ống", "Van công nghiệp - Trang 2"]);
    expect(second.html).not.toContain('name="description"');
    expect(second.html).toContain(`<meta property="og:url" content="http://localhost:3000/${slug}?page=2"/>`);
  });

  it("without products is a page, and has no second one", async () => {
    api.products.clear();
    const empty = await get(`/${slug}`);
    expect([empty.status, empty.names]).toEqual([200, []]);
    expect(empty.html).toContain("Danh mục chưa có sản phẩm");
    expect((await get(`/${slug}?page=2`)).status).toBe(404);
  });

  it("shows the categories below it, and those next to it while there is nothing in any of them", async () => {
    api.addCategory("ke-ben", { id: id(999_200), name: "Kế bên" });
    api.addCategory("ben-duoi", { id: id(999_201), name: "Bên dưới", parent: slug });
    const shown = async () => {
      const { html } = await get(`/${slug}`);
      return ["Danh mục con", "Bên dưới", "Danh mục cùng cấp", "Kế bên"].filter((text) => html.includes(text));
    };
    await revalidate("categories");
    expect(await shown()).toEqual(["Danh mục con", "Bên dưới"]);
    api.products.clear();
    // As when a product changes: nothing happened to the categories.
    await revalidate(`category:${categoryId}`);
    expect(await shown()).toEqual(["Danh mục cùng cấp", "Kế bên"]);
    fill(1);
    await revalidate(`category:${categoryId}`);
    expect(await shown()).toEqual(["Danh mục con", "Bên dưới"]);
  });

  // The route and the category come from one backend: one of the two answers is wrong, and may be right in a moment.
  it.each(["", "?page=2", "?page=4"])("that only its route knows fails at %j, and is right as soon as the API is", async (query) => {
    api.missingPaths.add(`/api/v1/categories/${slug}`);
    for (let i = 0; i < 2; i++) {
      const failed = await get(`/${slug}${query}`);
      expect(failed.status).toBe(500);
      expect(failed.control).toMatch(/no-store/);
      expect(paths()).toContain(`/api/v1/categories/${slug}`);
    }
    api.missingPaths.clear();
    expect((await get(`/${slug}${query}`)).status).toBe(query === "?page=4" ? 404 : 200);
    expect((await get(`/${slug}${query}`)).cache).toBe("HIT");
  });

  it("that is removed is not found", async () => {
    await get(`/${slug}`);
    api.categories.delete(slug);
    api.routes.delete(slug);
    await revalidate("categories", `slug:${slug}`);
    expect((await get(`/${slug}`)).status).toBe(404);
  });

  it("asks for each thing once", async () => {
    await revalidate("categories");
    await get(`/${slug}?page=2`);
    expect(paths().toSorted()).toEqual([
      "/api/v1/categories",
      `/api/v1/categories/${slug}`,
      `/api/v1/categories/${slug}/products?page=2`,
      `/api/v1/routes/${slug}`,
    ]);
    // Of what is known already, only the list is another one.
    await get(`/${slug}?page=3`);
    expect(paths()).toEqual([`/api/v1/categories/${slug}/products?page=3`]);
  });

  it("leads from a former slug to the current one, with the page and the order", async () => {
    api.routes.set(`${slug}-old`, { type: "CATEGORY", id: categoryId, slug, moved: true });
    for (const [query, target] of [
      ["", ""],
      ["?page=2", "?page=2"],
      ["?page=2&sort=name-asc&utm_source=zalo", "?sort=name-asc&page=2"],
    ]) {
      for (let i = 0; i < 2; i++) {
        const moved = await get(`/${slug}-old${query}`);
        expect([moved.status, moved.location]).toEqual([308, `/${slug}${target}`]);
      }
    }
  });
});

it("the numbers next to all products are right, also when a category has read the same answer without needing them", async () => {
  await revalidate("products", "categories");
  await get("/collections/all");
  await revalidate("categories");
  const page = await get(`/${slug}`);
  expect(numberNextTo(page.html, `Danh mục ${count}`)).toBeNull();

  api.products.delete(`${slug}-p1`);
  await revalidate("products");
  expect(numberNextTo((await get("/collections/all")).html, `Danh mục ${count}`)).toBe("49");
});

/** How many products the link to a category names, or null when it names none. */
function numberNextTo(html: string, category: string): string | null {
  const [, content] = new RegExp(`<a [^>]*><span[^>]*>${category}</span>(.*?)</a>`).exec(html) ?? [];
  if (content === undefined) throw new Error(`No link to ${category}`);
  return /^<small[^>]*>(\d+)</.exec(content)?.[1] ?? null;
}

describe("a slug with encoded letters", () => {
  it("leads to the same page as without, with and without a query", async () => {
    const encoded = slug.replace("a", "%61");
    for (const [query, products] of [["", FIRST], ["?page=2", SECOND]] as const) {
      const page = await get(`/${encoded}${query}`);
      expect([page.status, ends(page.names)]).toEqual([200, products]);
      expect(page.canonical).toBe(`http://localhost:3000/${slug}${query}`);
      expect((await get(`/${slug}${query}`)).cache).toBe("HIT");
    }
  });
});

it.each(["/icon.png", "/assets/logo.jpg", "/favicon.ico", "/products", "/search", "/Van", "/v%2Fan", "/%25", "/%C4%91", "/%E0%A4%A", "/"])(
  "a page number does not change the answer of %s",
  async (path) => {
    const [plain, numbered] = [await get(path), await get(`${path}?page=2`)];
    expect([numbered.status, numbered.html.length > 0]).toEqual([plain.status, plain.html.length > 0]);
    expect(paths()).toEqual([]);
  },
);

describe("a product", () => {
  it("leads from a former slug to the current one, with the parameters", async () => {
    const product = `${slug}-p1`;
    api.routes.set(`${product}-cu`, { type: "PRODUCT", id: api.products.get(product)!.id, slug: product, moved: true });
    const moved = await get(`/${product}-cu?page=2&sort=name-asc`);
    expect([moved.status, moved.location]).toEqual([308, `/${product}?sort=name-asc&page=2`]);
  });

  it("is the same with a page number or an order, of which no copy is kept", async () => {
    const product = `${slug}-p1`;
    const clean = await get(`/${product}`);
    api.takeRequests();
    for (const query of ["?page=2", "?page=2", "?page=3", "?sort=name-asc"]) {
      const page = await get(`/${product}${query}`);
      expect([page.status, page.h1, page.title, page.canonical]).toEqual([200, name(1), clean.title, clean.canonical]);
      expect(page.cache, query).not.toBe("HIT");
    }
    // The answers of the backend are kept all the same.
    expect(paths()).toEqual([]);
    for (const query of ["", "?page=1", "?page=abc"]) expect((await get(`/${product}${query}`)).cache).toBe("HIT");
  });
});

it("an unknown slug is not found with a page number either", async () => {
  expect((await get("/khong-co?page=2")).status).toBe(404);
  expect((await get("/products?page=2")).status).toBe(404);
  expect(paths()).toEqual(["/api/v1/routes/khong-co"]);
});
