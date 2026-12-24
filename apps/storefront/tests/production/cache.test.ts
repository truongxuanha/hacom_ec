import { readdirSync, readFileSync, statSync } from "node:fs";
import { join } from "node:path";
import { afterAll, afterEach, beforeAll, beforeEach, describe, expect, it } from "vitest";
import { FakeApi } from "./fake-api";
import { build, COPY, start, type Running } from "./storefront";

const id = (n: number) => `0197f3a0-0000-7abc-8def-${String(n).padStart(12, "0")}`;
const CATEGORY = id(900);
const INTERNAL_KEY = "internal-key-of-the-test-0123456789";
const REVALIDATE_KEY = "revalidate-key-of-the-test-0123456789";

/** SITE_URL is read when the server runs: a build made with another address must not remember it. */
const ADDRESS_OF_BUILD = "http://address-of-the-build.example";

const api = new FakeApi();
let settings: Record<string, string>;
let site: Running;
/** Pages stay cached for the whole run, so each test has slugs of its own. */
let count = 0;
let slug: string;

beforeAll(async () => {
  settings = {
    OKS_API_BASE_URL: await api.start(),
    OKS_INTERNAL_KEY: INTERNAL_KEY,
    OKS_REVALIDATE_KEY: REVALIDATE_KEY,
    SITE_URL: "http://localhost:3000",
    SITE_ENV: "staging",
  };
  // The first build has no setting at all, the second every one: neither needs them, neither may give them away.
  await build({});
  await build({ ...settings, SITE_URL: ADDRESS_OF_BUILD }, { incompletePage: 1 });
  expect(api.takeRequests()).toEqual([]);
  site = await start(settings);
});

afterAll(async () => {
  await site?.stop();
  api.stop();
});

beforeEach(() => {
  slug = `product-${++count}`;
  api.takeRequests();
});

afterEach(() => {
  api.mode = "answering";
  api.failingPaths.clear();
});

const get = (path: string) => fetch(`${site.origin}${path}`, { redirect: "manual" });
const paths = () => api.takeRequests().map((request) => request.path);

function revalidate(tags: string[], key = REVALIDATE_KEY) {
  return fetch(`${site.origin}/internal/revalidate`, {
    method: "POST",
    headers: { "Content-Type": "application/json", "X-OKS-Revalidate-Key": key },
    body: JSON.stringify({ tags }),
  });
}

describe("a page", () => {
  it("is built once and then answered from the cache", async () => {
    api.add(slug, { id: id(count), name: "First name", categoryId: CATEGORY });

    const first = await get(`/${slug}`);
    expect(first.status).toBe(200);
    expect(await first.text()).toContain("First name");
    const requests = api.takeRequests();
    expect(requests.map(({ path }) => path)).toEqual([
      `/api/v1/routes/${slug}`,
      `/api/v1/products/${slug}`,
      `/api/v1/products/${slug}/related`,
    ]);
    expect(new Set(requests.map(({ key }) => key))).toEqual(new Set([INTERNAL_KEY]));

    const second = await get(`/${slug}`);
    expect(second.headers.get("x-nextjs-cache")).toBe("HIT");
    expect(second.headers.get("Cache-Control")).toMatch(/s-maxage=3600/);
    expect(paths()).toEqual([]);
  });

  it("shows a change to the first request after its tag expired", async () => {
    const product = { id: id(count), name: "First name", categoryId: CATEGORY };
    api.add(slug, product);
    await get(`/${slug}`);

    api.add(slug, { ...product, name: "Second name" });
    expect(await (await get(`/${slug}`)).text()).toContain("First name");
    expect((await revalidate([`product:${product.id}`])).status).toBe(204);
    expect(await (await get(`/${slug}`)).text()).toContain("Second name");
  });

  it("renews its related products by the tag of the category", async () => {
    const categoryId = id(901);
    api.add(slug, { id: id(count), name: "Page", categoryId });
    await get(`/${slug}`);

    api.add(`${slug}-sibling`, { id: id(500 + count), name: "New sibling", categoryId });
    await revalidate([`category:${categoryId}`]);
    expect(await (await get(`/${slug}`)).text()).toContain("New sibling");
  });

  it("stays when another product changed", async () => {
    api.add(slug, { id: id(count), name: "Name", categoryId: CATEGORY });
    await get(`/${slug}`);
    api.takeRequests();
    await revalidate([`product:${id(999)}`, "slug:something-else"]);
    expect((await get(`/${slug}`)).headers.get("x-nextjs-cache")).toBe("HIT");
    expect(paths()).toEqual([]);
  });

  it("becomes a permanent redirect when its slug moved", async () => {
    api.add(slug, { id: id(count), name: "Name", categoryId: CATEGORY });
    await get(`/${slug}`);

    api.routes.set(slug, { type: "PRODUCT", id: id(count), slug: `${slug}-new`, moved: true });
    await revalidate([`slug:${slug}`]);
    const moved = await get(`/${slug}`);
    expect([moved.status, moved.headers.get("Location")]).toEqual([308, `/${slug}-new`]);
  });
});

describe("a page whose related products fail", () => {
  const RELATED = "Sản phẩm liên quan";

  it("does without them, and has them again soon after the backend recovered", async () => {
    const categoryId = id(902);
    api.add(slug, { id: id(count), name: "Page", categoryId });
    api.add(`${slug}-sibling`, { id: id(500 + count), name: "Sibling", categoryId });
    api.failingPaths.add(`/api/v1/products/${slug}/related`);

    const incomplete = await get(`/${slug}`);
    expect(incomplete.status).toBe(200);
    expect(incomplete.headers.get("Cache-Control")).toMatch(/s-maxage=1,/);
    const html = await incomplete.text();
    expect(html).toContain("Page");
    expect(html).not.toContain(RELATED);

    api.failingPaths.clear();
    await new Promise((resolve) => setTimeout(resolve, 1100));
    // Gets the old page and starts the refresh.
    await get(`/${slug}`);
    await expect.poll(async () => (await get(`/${slug}`)).text()).toContain("Sibling");
    const complete = await get(`/${slug}`);
    expect(complete.headers.get("Cache-Control")).toMatch(/s-maxage=3600/);
    // Only what had failed was asked for again.
    expect(paths().filter((path) => !path.endsWith("/related"))).toEqual([
      `/api/v1/routes/${slug}`,
      `/api/v1/products/${slug}`,
    ]);
  });

  it("does not hold up a tag", async () => {
    api.add(slug, { id: id(count), name: "First name", categoryId: CATEGORY });
    api.failingPaths.add(`/api/v1/products/${slug}/related`);
    await get(`/${slug}`);
    api.failingPaths.clear();

    api.add(slug, { id: id(count), name: "Second name", categoryId: CATEGORY });
    expect((await revalidate([`product:${id(count)}`])).status).toBe(204);
    expect(await (await get(`/${slug}`)).text()).toContain("Second name");
  });
});

describe("not found", () => {
  it("is remembered, until the tag of the slug expires: then a new product is there at once", async () => {
    expect((await get(`/${slug}`)).status).toBe(404);
    expect(paths()).toEqual([`/api/v1/routes/${slug}`]);

    api.add(slug, { id: id(count), name: "Brand new", categoryId: CATEGORY });
    const remembered = await get(`/${slug}`);
    expect([remembered.status, remembered.headers.get("x-nextjs-cache")]).toEqual([404, "HIT"]);
    expect(paths()).toEqual([]);

    expect((await revalidate([`slug:${slug}`])).status).toBe(204);
    const page = await get(`/${slug}`);
    expect(page.status).toBe(200);
    expect(await page.text()).toContain("Brand new");
  });

  it("does not make the answer for the new product count as older than its tag", async () => {
    await get(`/${slug}`);
    api.add(slug, { id: id(count), name: "Brand new", categoryId: CATEGORY });
    await revalidate([`slug:${slug}`]);
    await get(`/${slug}`);
    api.takeRequests();
    await revalidate([`product:${id(count)}`]);
    await get(`/${slug}`);
    expect(paths()).toEqual([`/api/v1/products/${slug}`, `/api/v1/products/${slug}/related`]);
  });

  it.each(["Upper-Case", "-hyphen", "a.b", "favicon.ico", "%C4%91", "a%2Fb", "products", "admin", "x".repeat(201)])(
    "is the answer for /%s without a request to the backend",
    async (path) => {
      expect((await get(`/${path}`)).status).toBe(404);
      expect(paths()).toEqual([]);
    },
  );

  it("is the answer for a category, which has no page yet", async () => {
    api.routes.set(slug, { type: "CATEGORY", id: CATEGORY, slug, moved: false });
    expect((await get(`/${slug}`)).status).toBe(404);
  });

  const withoutScripts = (html: string) => html.replace(/<script\b[^>]*>.*?<\/script>/gs, "");

  it("says so in Vietnamese for an address that has no route", async () => {
    const html = withoutScripts(await (await get("/not/a/page")).text());
    expect(html).toContain("<title>Không tìm thấy trang</title>");
    expect(html).toContain('<meta name="robots" content="noindex"');
    expect(html).toMatch(/<h1[^>]*>[^<]*Không tìm thấy trang/);
    expect(html).toContain('href="tel:0912371688"');
  });

  it("tells search engines so for a slug, but shows the text only with JavaScript", async () => {
    const html = await (await get(`/${slug}`)).text();
    expect(withoutScripts(html)).toContain("<title>Không tìm thấy trang</title>");
    expect(withoutScripts(html)).toContain('<meta name="robots" content="noindex"');
    // A known limitation of Next.js: when a page calls notFound(), the body comes as script data and the browser
    // builds it. When this fails because the text is there, the limitation is gone: use the test above for both.
    expect(withoutScripts(html)).not.toContain("tel:0912371688");
    expect(html).toContain("tel:0912371688");
  });

  it("names no address that would be the right one", async () => {
    for (const path of [`/${slug}`, "/not/a/page"]) {
      const html = await (await get(path)).text();
      expect(html).not.toContain('rel="canonical"');
      expect(html).not.toContain("application/ld+json");
    }
  });
});

describe("what search engines read", () => {
  const headOf = (html: string) => html.slice(0, html.indexOf("</head>"));
  const structuredDataOf = (html: string) => {
    const [, text = "[]"] = /<script type="application\/ld\+json">(.*?)<\/script>/s.exec(html) ?? [];
    return JSON.parse(text) as Record<string, unknown>[];
  };

  it("is in the HTML of the server, on the first visit and from the cache, whatever the query", async () => {
    api.add(slug, {
      id: id(count),
      name: 'Van </script> 1/2"',
      categoryId: null,
      summary: "Tóm tắt",
      media: [{ url: "https://cdn.example/van.jpg?v=1&w=2", alt: null, width: null, height: null, variants: [], fallbackUrl: null }],
      variants: [{ id: id(800), name: null, price: { amount: "1250000", currency: "VND" }, sku: "VAN-1" }],
    });
    const address = `http://localhost:3000/${slug}`;
    for (const query of ["?utm_source=zalo", "", "?q=1"]) {
      const html = await (await get(`/${slug}${query}`)).text();
      const head = headOf(html);
      expect(head).toContain("<title>Van &lt;/script&gt; 1/2&quot;</title>");
      expect(head).toContain('<meta name="description" content="Tóm tắt"/>');
      expect(head.match(/<link rel="canonical"[^>]*>/g)).toEqual([`<link rel="canonical" href="${address}"/>`]);
      for (const [property, content] of [
        ["type", "website"],
        ["title", "Van &lt;/script&gt; 1/2&quot;"],
        ["description", "Tóm tắt"],
        ["url", address],
        ["site_name", "OKS Việt Nam"],
        ["locale", "vi_VN"],
        ["image", "https://cdn.example/van.jpg?v=1&amp;w=2"],
      ]) {
        expect(head).toContain(`<meta property="og:${property}" content="${content}"/>`);
      }
      const [product, breadcrumb] = structuredDataOf(html);
      expect(product).toMatchObject({ name: 'Van </script> 1/2"', url: address, offers: { price: "1250000" } });
      expect(breadcrumb).toMatchObject({ "@type": "BreadcrumbList" });
    }
  });

  it("leaves out what a product does not have", async () => {
    api.add(slug, { id: id(count), name: "Name", categoryId: null });
    const html = await (await get(`/${slug}`)).text();
    const head = headOf(html);
    expect(head).toContain("<title>Name</title>");
    expect(head).toContain('rel="canonical"');
    expect(head).not.toMatch(/name="description"|og:description|og:image|twitter:image/);
    expect(Object.keys(structuredDataOf(html)[0]!)).toEqual(["@context", "@type", "name", "url"]);
  });

  it("keeps nothing of the address the build was made with", () => {
    const files = readdirSync(join(COPY, ".next"), { recursive: true, encoding: "utf8" }).filter((file) =>
      statSync(join(COPY, ".next", file)).isFile(),
    );
    expect(files.length).toBeGreaterThan(50);
    expect(
      files.filter((file) => readFileSync(join(COPY, ".next", file), "utf8").includes(ADDRESS_OF_BUILD)),
    ).toEqual([]);
  });
});

describe("a failing backend", () => {
  it("does not touch the pages that are cached", async () => {
    api.add(slug, { id: id(count), name: "Name", categoryId: CATEGORY });
    await get(`/${slug}`);
    api.mode = "failing";
    expect((await get(`/${slug}`)).status).toBe(200);
  });

  it("gives 500 for a page that is not, and that is not remembered", async () => {
    api.add(slug, { id: id(count), name: "Name", categoryId: CATEGORY });
    api.mode = "failing";
    const failed = await get(`/${slug}`);
    expect(failed.status).toBe(500);
    expect(failed.headers.get("Cache-Control")).toMatch(/no-store/);
    // Next.js asks for the metadata a second time then: a hanging backend would take the visitor's time twice.
    expect(paths()).toEqual([`/api/v1/routes/${slug}`]);
    api.mode = "answering";
    expect((await get(`/${slug}`)).status).toBe(200);
  });
});

describe("/internal/revalidate", () => {
  it("refuses a wrong key and leaves the pages alone", async () => {
    api.add(slug, { id: id(count), name: "Name", categoryId: CATEGORY });
    await get(`/${slug}`);
    expect((await revalidate([`slug:${slug}`], "x".repeat(40))).status).toBe(401);
    expect((await get(`/${slug}`)).headers.get("x-nextjs-cache")).toBe("HIT");
  });

  it("is a POST that nobody caches", async () => {
    expect((await get("/internal/revalidate")).status).toBe(405);
    const statuses = [];
    for (let i = 0; i < 2; i++) {
      const response = await revalidate(["slug:a"]);
      statuses.push(response.status, response.headers.get("Cache-Control"), response.headers.get("x-nextjs-cache"));
    }
    expect(statuses).toEqual([204, "no-store", null, 204, "no-store", null]);
  });
});

describe("the server", () => {
  it("keeps crawlers off outside production and does not name its framework", async () => {
    for (const path of ["/some-page", "/assets/logo.jpg"]) {
      const { headers } = await get(path);
      expect(headers.get("X-Robots-Tag")).toBe("noindex");
      expect(headers.get("X-Powered-By")).toBeNull();
    }
  });

  it("serves its icon, which is part of the build", async () => {
    const icon = await get("/icon.png");
    expect([icon.status, icon.headers.get("Content-Type")]).toEqual([200, "image/png"]);
  });

  it("writes no page and no answer to the disk", async () => {
    const files = () =>
      readdirSync(join(COPY, ".next"), { recursive: true, encoding: "utf8" }).filter((file) =>
        statSync(join(COPY, ".next", file)).isFile(),
      );
    const before = files();
    api.add(slug, { id: id(count), name: "Name", categoryId: CATEGORY });
    await get(`/${slug}`);
    await get(`/${slug}-unknown`);
    // Next.js writes after it answered.
    await new Promise((resolve) => setTimeout(resolve, 500));
    expect(files().filter((file) => !before.includes(file))).toEqual([]);
  });

  it("does not start without its settings, and names them", async () => {
    const incomplete = { ...settings, OKS_REVALIDATE_KEY: "" };
    const failure = await start(incomplete).then(
      (running) => running.stop().then(() => "it started"),
      (error: Error) => error.message,
    );
    expect(failure).toContain("OKS_REVALIDATE_KEY");
    expect(failure).not.toContain(INTERNAL_KEY);
  });

  it("does not start in production from a build with the noindex header", async () => {
    const failure = await start({ ...settings, SITE_ENV: "production", SITE_URL: "https://www.oks.com.vn" }).then(
      (running) => running.stop().then(() => "it started"),
      (error: Error) => error.message,
    );
    expect(failure).toContain("SITE_ENV");
  });
});

it("gives neither the keys nor their names to the browser", () => {
  const files = readdirSync(join(COPY, ".next/static"), { recursive: true, encoding: "utf8" }).filter((file) =>
    /\.(js|css|json|map|txt)$/.test(file),
  );
  expect(files.length).toBeGreaterThan(5);
  const secret = [INTERNAL_KEY, REVALIDATE_KEY, "OKS_INTERNAL_KEY", "OKS_REVALIDATE_KEY", "X-OKS-", "OKS_API_BASE_URL"];
  for (const file of files) {
    const content = readFileSync(join(COPY, ".next/static", file), "utf8");
    expect(secret.filter((text) => content.includes(text)), file).toEqual([]);
  }
});
