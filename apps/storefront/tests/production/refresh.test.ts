import { afterAll, afterEach, beforeAll, beforeEach, describe, expect, it } from "vitest";
import { FakeApi } from "./fake-api";
import { build, start, type Running } from "./storefront";

/** Seconds, in place of the hour: long enough to look at a fresh page, short enough to wait for an expired one. */
const LIFETIME = 2;
const REVALIDATE_KEY = "revalidate-key-of-the-test-0123456789";
const CATEGORY = "0197f3a0-0000-7abc-8def-000000000900";

const api = new FakeApi();
let site: Running;
let count = 0;
let slug: string;
let product: { id: string; name: string; categoryId: string };

beforeAll(async () => {
  const settings = {
    OKS_API_BASE_URL: await api.start(),
    OKS_INTERNAL_KEY: "internal-key-of-the-test-0123456789",
    OKS_REVALIDATE_KEY: REVALIDATE_KEY,
    SITE_URL: "http://localhost:3000",
    SITE_ENV: "staging",
  };
  await build(settings, { page: LIFETIME });
  site = await start(settings);
});

afterAll(async () => {
  // First, so that nothing hangs that the server would wait for.
  api.stop();
  await site?.stop();
});

beforeEach(() => {
  slug = `product-${++count}`;
  product = { id: `0197f3a0-0000-7abc-8def-${String(count).padStart(12, "0")}`, name: "Old name", categoryId: CATEGORY };
  api.add(slug, product);
  api.takeRequests();
  api.givenUp.length = 0;
});

afterEach(async () => {
  api.mode = "answering";
  api.missingPaths.clear();
  api.closeConnections();
  await until(() => api.pending === 0);
});

const sleep = (ms: number) => new Promise((resolve) => setTimeout(resolve, ms));

async function until(isTrue: () => boolean, limit = 8000) {
  const end = performance.now() + limit;
  while (!isTrue()) {
    if (performance.now() > end) throw new Error(`Nothing happened within ${limit} ms`);
    await sleep(10);
  }
}

async function see() {
  const begin = performance.now();
  const response = await fetch(`${site.origin}/${slug}`, { redirect: "manual" });
  const name = /<h1[^>]*>(.*?)<\/h1>/.exec(await response.text())?.[1];
  return { status: response.status, name, cache: response.headers.get("x-nextjs-cache"), ms: performance.now() - begin };
}

/** Puts the page into the cache and waits until it is due for a refresh. */
async function cacheAndExpire() {
  expect(await see()).toMatchObject({ status: 200, name: "Old name" });
  await sleep(LIFETIME * 1000 + 100);
}

const change = () => api.add(slug, { ...product, name: "New name" });

async function revalidate(...tags: string[]) {
  if (tags.length === 0) tags = [`product:${product.id}`];
  const begin = performance.now();
  const { status } = await fetch(`${site.origin}/internal/revalidate`, {
    method: "POST",
    headers: { "X-OKS-Revalidate-Key": REVALIDATE_KEY },
    body: JSON.stringify({ tags }),
  });
  return { status, ms: performance.now() - begin };
}

function expectGivenUpAfter5Seconds() {
  expect(api.givenUp).toHaveLength(1);
  expect(api.givenUp[0]).toBeGreaterThan(4500);
  expect(api.givenUp[0]).toBeLessThan(6000);
}

describe.each(["silent", "stalling"] as const)("a %s backend", (mode) => {
  it("is given up after 5 seconds for a page that is not cached", async () => {
    api.mode = mode;
    const page = await see();
    expect(page.status).toBe(500);
    expect(page.ms).toBeLessThan(6000);
    expectGivenUpAfter5Seconds();
  });

  it("is given up after 5 seconds while an expired page is refreshed, and a tag sent later has its effect", async () => {
    await cacheAndExpire();
    api.mode = mode;
    const stale = await see();
    expect(stale).toMatchObject({ status: 200, name: "Old name", cache: "STALE" });
    expect(stale.ms).toBeLessThan(1000);

    await until(() => api.givenUp.length > 0);
    expectGivenUpAfter5Seconds();
    expect(await see()).toMatchObject({ status: 200, name: "Old name" });

    api.mode = "answering";
    change();
    expect((await revalidate()).status).toBe(204);
    expect(await see()).toMatchObject({ status: 200, name: "New name" });
  });

  it("does not hold up the tag of the hanging request, once it answers again", async () => {
    await cacheAndExpire();
    api.mode = mode;
    await see();
    await until(() => api.pending === 1);

    api.mode = "answering";
    change();
    const sent = await revalidate(`slug:${slug}`, `product:${product.id}`);
    expect(sent.status).toBe(204);
    expect(sent.ms).toBeLessThan(1000);
    expect(await see()).toMatchObject({ status: 200, name: "New name" });
  });

  it("does not make a tag wait longer than the worker does, and the old page is not stored again", async () => {
    await cacheAndExpire();
    api.mode = mode;
    await see();
    await until(() => api.pending === 1);

    change();
    const sent = await revalidate();
    expect(sent.status).toBe(204);
    expect(sent.ms).toBeLessThan(6000);
    api.mode = "answering";
    expect(await see()).toMatchObject({ status: 200, name: "New name" });
  });
});

it("an expired page stays while the backend fails, and is renewed afterwards", async () => {
  await cacheAndExpire();
  api.mode = "failing";
  for (let i = 0; i < 3; i++) {
    expect(await see()).toMatchObject({ status: 200, name: "Old name" });
    await sleep(100);
  }
  // Next.js waits 3 seconds after a failure.
  await sleep(3000);
  expect(await see()).toMatchObject({ status: 200, name: "Old name", cache: "STALE" });

  api.mode = "answering";
  change();
  await sleep(3100);
  await see();
  await sleep(500);
  expect(await see()).toMatchObject({ status: 200, name: "New name" });
});

it("a prefetch of an expired page, which refreshes nothing, does not hold up its tag", async () => {
  await cacheAndExpire();
  api.takeRequests();
  const prefetch = { RSC: "1", "Next-Router-Prefetch": "1" };
  expect((await fetch(`${site.origin}/${slug}`, { headers: prefetch })).status).toBe(200);
  expect(api.takeRequests()).toEqual([]);
  change();
  expect((await revalidate()).ms).toBeLessThan(1000);
  expect(await see()).toMatchObject({ status: 200, name: "New name" });
});

it.each(["", "/products"])("an expired list stays while the API does not have %j of its category", async (part) => {
  const category = `${slug}-van`;
  api.categories.clear();
  api.addCategory(category, { id: "0197f3a0-0000-7abc-8def-000000000803", name: "Van" });
  const visit = async () => {
    const response = await fetch(`${site.origin}/${category}`);
    return { status: response.status, hasList: (await response.text()).includes("Van</h1>") };
  };
  expect(await visit()).toEqual({ status: 200, hasList: true });
  await sleep(LIFETIME * 1000 + 100);
  const missing = `/api/v1/categories/${category}${part}`;
  api.missingPaths.add(missing);
  api.takeRequests();
  expect(await visit()).toEqual({ status: 200, hasList: true });
  await until(() => api.takeRequests().some(({ path }) => path === missing) && api.pending === 0);
  await sleep(500);
  expect(await visit()).toEqual({ status: 200, hasList: true });
});

describe("a prefetch of an expired list", () => {
  const prefetch = { RSC: "1", "Next-Router-Prefetch": "1" };
  const van = "0197f3a0-0000-7abc-8def-000000000801";

  beforeEach(() => {
    api.categories.clear();
    api.addCategory(`${slug}-van`, { id: van, name: "Van" });
    api.addCategory(`${slug}-khac`, { id: "0197f3a0-0000-7abc-8def-000000000802", name: "Khác" });
    for (let n = 1; n <= 50; n++) {
      api.add(`${slug}-${n}`, { id: `0197f3a0-0000-7abc-8def-${String(5000 + n)}00000000`, name: `P${n}`, categoryId: van });
    }
  });

  // Both share tags with the old page: `categories` with every list, `slug:` and more with the pages of the same one.
  it.each(["-khac", "-van?page=3"])("does not hold up its tag while %s is rendered", async (other) => {
    const visit = (path: string, headers = {}) => fetch(`${site.origin}/${slug}${path}`, { headers }).then((r) => r.text());
    await visit("-van");
    await sleep(LIFETIME * 1000 + 100);
    await visit("-van", prefetch);
    await visit(other);
    const sent = await revalidate(`category:${van}`);
    expect(sent.status).toBe(204);
    expect(sent.ms).toBeLessThan(1000);
  });
});

describe("a change while a page is being rendered", () => {
  it("is in the page of the visitor who waits, when its answer was still on the way", async () => {
    const release = api.hold(`/api/v1/products/${slug}`);
    const first = see();
    await until(() => api.takeRequests().some(({ path }) => path.endsWith(`products/${slug}`)));
    change();
    expect((await revalidate()).status).toBe(204);
    release();
    expect(await first).toMatchObject({ status: 200, name: "New name" });
    expect(await see()).toMatchObject({ name: "New name" });
  });

  it("is in the next page, when the old answer had arrived", async () => {
    const release = api.hold(`/api/v1/products/${slug}/related`);
    const first = see();
    await until(() => api.takeRequests().some(({ path }) => path.endsWith("/related")));
    api.routes.set(slug, { type: "PRODUCT", id: product.id, slug: `${slug}-new`, moved: true });
    expect((await revalidate(`slug:${slug}`)).status).toBe(204);
    release();
    expect(await first).toMatchObject({ status: 200, name: "Old name" });
    expect(await see()).toMatchObject({ status: 308 });
  });

  it("is waited for, when an expired page is being refreshed", async () => {
    await cacheAndExpire();
    api.takeRequests();
    const release = api.hold(`/api/v1/products/${slug}/related`);
    await see();
    await until(() => api.takeRequests().some(({ path }) => path.endsWith("/related")));
    api.routes.set(slug, { type: "PRODUCT", id: product.id, slug: `${slug}-new`, moved: true });
    setTimeout(release, 500);
    const sent = await revalidate(`slug:${slug}`);
    expect(sent.status).toBe(204);
    expect(sent.ms).toBeGreaterThan(400);
    expect(await see()).toMatchObject({ status: 308 });
  });

  // Next.js gives the second visitor the old page as well, and starts no refresh of its own for him.
  it("is waited for after a second visit too, also while the refresh asks for something without the tag", async () => {
    await cacheAndExpire();
    api.takeRequests();
    const release = api.hold(`/api/v1/routes/${slug}`);
    expect(await see()).toMatchObject({ name: "Old name", cache: "STALE" });
    await until(() => api.takeRequests().some(({ path }) => path.endsWith(`routes/${slug}`)));
    expect(await see()).toMatchObject({ name: "Old name", cache: "STALE" });
    change();
    setTimeout(release, 500);
    const sent = await revalidate(`product:${product.id}`);
    expect(sent.status).toBe(204);
    expect(sent.ms).toBeGreaterThan(400);
    expect(await see()).toMatchObject({ status: 200, name: "New name" });
  });
});
