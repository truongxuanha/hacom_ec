import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import type PageCacheClass from "./page-cache";

type Module = typeof import("./page-cache");
type PageCache = PageCacheClass;

let cacheModule: Module;

beforeEach(async () => {
  vi.useFakeTimers();
  delete (globalThis as { [key: symbol]: unknown })[Symbol.for("oks.page-cache")];
  vi.resetModules();
  cacheModule = await import("./page-cache");
});

afterEach(() => vi.useRealTimers());

const open = (maxMemoryCacheSize = 1e6): PageCache =>
  new cacheModule.default({ maxMemoryCacheSize, _requestHeaders: {}, revalidatedTags: [] });

const PAGE = { kind: "APP_PAGE", isFallback: false } as Parameters<PageCache["get"]>[1];
const ANSWER = (tags: string[], fetchUrl = "", softTags: string[] = []) =>
  ({ kind: "FETCH", tags, fetchUrl, softTags }) as Parameters<PageCache["get"]>[1];

/** The tags that Next.js gives to a page itself, and to every request for data while it renders the page. */
const ownTags = (path: string) => [
  "_N_T_/layout",
  "_N_T_/[slug]/layout",
  ...(path.includes("/view/") ? ["_N_T_/[slug]/view/[sort]/[page]/page"] : ["_N_T_/[slug]/page"]),
  `_N_T_${path}`,
];

function store(cache: PageCache, key: string, html: string, tags = "slug:a", revalidate = 3600) {
  const page = { kind: "APP_PAGE", html, headers: { "x-next-cache-tags": tags }, status: 200 };
  return cache.set(key, page as never, { isFallback: false, cacheControl: { revalidate, expire: undefined } });
}

function storeAnswer(cache: PageCache, key: string, tags: string[]) {
  const answer = { kind: "FETCH", data: { headers: {}, body: "body", url: "" }, tags, revalidate: 3600 };
  return cache.set(key, answer as never, { fetchCache: true, tags });
}

const htmlOf = (entry: Awaited<ReturnType<PageCache["get"]>>) => entry && (entry.value as unknown as { html: string }).html;

it("keeps a page with its lifetime and the time it was finished, for every instance", async () => {
  expect(await open().get("/a", PAGE)).toBeNull();
  vi.advanceTimersByTime(1000);
  await store(open(), "/a", "page");
  const entry = await open().get("/a", PAGE);
  expect(entry).toMatchObject({ value: { html: "page" }, cacheControl: { revalidate: 3600 } });
  expect(entry!.lastModified).toBeCloseTo(performance.timeOrigin + performance.now(), 0);
});

it("drops pages and answers with an expired tag, and no others", async () => {
  const cache = open();
  for (const key of ["/a", "/b"]) {
    await cache.get(key, PAGE);
    await store(cache, key, key, `slug:${key[1]},product:${key[1]}`);
    await cache.get(`answer${key}`, ANSWER([`slug:${key[1]}`]));
    await storeAnswer(cache, `answer${key}`, [`slug:${key[1]}`]);
  }
  vi.advanceTimersByTime(1);
  expect(await cacheModule.expireTags(["slug:a"])).toBe(true);
  expect(await cache.get("/a", PAGE)).toBeNull();
  expect(await cache.get("answer/a", ANSWER(["slug:a"]))).toBeNull();
  expect(htmlOf(await cache.get("/b", PAGE))).toBe("/b");
  expect(await cache.get("answer/b", ANSWER(["slug:b"]))).not.toBeNull();
});

it("does not use what was begun before its tag expired and stored after", async () => {
  const cache = open();
  await cache.get("/a", PAGE);
  await cache.get("answer", ANSWER(["slug:a"]));
  vi.advanceTimersByTime(10);
  await cacheModule.expireTags(["slug:a"]);
  vi.advanceTimersByTime(10);
  await storeAnswer(cache, "answer", ["slug:a"]);
  await store(cache, "/a", "old");
  expect(await cache.get("answer", ANSWER(["slug:a"]))).toBeNull();
  expect(await cache.get("/a", PAGE)).toBeNull();

  vi.advanceTimersByTime(10);
  await store(cache, "/a", "new");
  expect(htmlOf(await cache.get("/a", PAGE))).toBe("new");
});

it("keeps the pages of a list, but not a product once for each page number that somebody adds", async () => {
  const cache = open();
  await cache.get("/van/view/newest/2", PAGE);
  await store(cache, "/van/view/newest/2", "list", "slug:van,category:c,categories");
  await cache.get("/bom/view/newest/2", PAGE);
  await store(cache, "/bom/view/newest/2", "product", "slug:bom,product:p,category:c");
  await store(cache, "/bom", "product", "slug:bom,product:p,category:c");
  expect(htmlOf(await cache.get("/van/view/newest/2", PAGE))).toBe("list");
  expect(await cache.get("/bom/view/newest/2", PAGE)).toBeNull();
  expect(htmlOf(await cache.get("/bom", PAGE))).toBe("product");
});

describe("an answer that is never stored", () => {
  const URL_A = "http://api/routes/a";
  const askForAnswer = () => open().get("answer", ANSWER(["slug:a"], URL_A));

  it("leaves no record of the work, so that the next one counts from its own start", async () => {
    await askForAnswer();
    cacheModule.endAnswer(URL_A);
    vi.advanceTimersByTime(10);
    await cacheModule.expireTags(["slug:a"]);
    vi.advanceTimersByTime(10);
    await askForAnswer();
    await storeAnswer(open(), "answer", ["slug:a"]);
    expect(await askForAnswer()).not.toBeNull();
  });

  it("does not make a page usable that was begun before the slug became a product", async () => {
    await open().get("/a", PAGE);
    await askForAnswer();
    cacheModule.endAnswer(URL_A);
    vi.advanceTimersByTime(10);
    await cacheModule.expireTags(["slug:a"]);
    vi.advanceTimersByTime(10);
    await store(open(), "/a", "not found");
    expect(await open().get("/a", PAGE)).toBeNull();
  });

  it("keeps the start for another page that still reads the same address", async () => {
    await askForAnswer();
    await askForAnswer();
    cacheModule.endAnswer(URL_A);
    vi.advanceTimersByTime(10);
    await cacheModule.expireTags(["slug:a"]);
    vi.advanceTimersByTime(10);
    // A third one begins before the second stores what it read before the change.
    await askForAnswer();
    await storeAnswer(open(), "answer", ["slug:a"]);
    expect(await askForAnswer()).toBeNull();
  });

  it("leaves the work on other addresses alone", async () => {
    await askForAnswer();
    cacheModule.endAnswer("http://api/routes/b");
    vi.advanceTimersByTime(10);
    await cacheModule.expireTags(["slug:a"]);
    vi.advanceTimersByTime(10);
    await askForAnswer();
    await storeAnswer(open(), "answer", ["slug:a"]);
    expect(await askForAnswer()).toBeNull();
  });
});

/** A page past its lifetime that is asked for: Next.js refreshes it, unless it was a prefetch. */
async function askForOldPage(path = "/a", tags = "slug:a,product:a") {
  await open().get(path, PAGE);
  await store(open(), path, "old", [...ownTags(path), tags].join(), 10);
  vi.advanceTimersByTime(11_000);
  expect(htmlOf(await open().get(path, PAGE))).toBe("old");
}

/** What the rendering of the page does first. */
const askForData = (path: string, ...tags: string[]) => open().get("answer", ANSWER(tags, "", ownTags(path)));

it("waits until a refresh of an affected page has ended, and does not take the old page back", async () => {
  await askForOldPage();
  await askForData("/a", "slug:a");
  let done: boolean | undefined;
  const expired = cacheModule.expireTags(["slug:a"]).then((result) => (done = result));
  await vi.advanceTimersByTimeAsync(5000);
  expect(done).toBeUndefined();
  // What Next.js does when the refresh failed.
  await store(open(), "/a", "old", "slug:a,product:a", 30);
  await vi.advanceTimersByTimeAsync(1);
  await expired;
  expect(done).toBe(true);
  expect(await open().get("/a", PAGE)).toBeNull();
});

it("waits for 8 seconds at most, and says so", async () => {
  await askForOldPage();
  await askForData("/a", "slug:a");
  const expired = cacheModule.expireTags(["slug:a"]);
  await vi.advanceTimersByTimeAsync(8001);
  expect(await expired).toBe(false);
});

it("waits for a refresh that begins to ask for data only now", async () => {
  await askForOldPage();
  const expired = cacheModule.expireTags(["slug:a"]);
  await vi.advanceTimersByTimeAsync(10);
  await askForData("/a", "slug:a");
  await vi.advanceTimersByTimeAsync(9000);
  expect(await expired).toBe(false);
});

it("waits for a refresh whose first request has a tag that the old page has not", async () => {
  await askForOldPage();
  await askForData("/a", "product:new");
  const expired = cacheModule.expireTags(["slug:a"]);
  await vi.advanceTimersByTimeAsync(8001);
  expect(await expired).toBe(false);
});

it.each([
  ["the refresh of another page", "/a", ["slug:a"], "slug:b", 1],
  ["a prefetch, which asks for no data", "/a", [], "slug:a", 251],
  ["a prefetch while a page with a tag in common is rendered", "/b", ["product:a"], "slug:a", 251],
  ["a prefetch while another page of the same slug is rendered", "/a/view/newest/2", ["slug:a"], "slug:a", 251],
])("does not wait for %s", async (_, rendered, data, tag, ms) => {
  await askForOldPage();
  if (data.length > 0) await askForData(rendered, ...data);
  const expired = cacheModule.expireTags([tag]);
  await vi.advanceTimersByTimeAsync(ms);
  expect(await expired).toBe(true);
});

it("waits only for the lists that are refreshed, whatever tags they share with others", async () => {
  await askForOldPage("/van", "slug:van,category:van,categories");
  await askForOldPage("/van/view/newest/3", "slug:van,category:van,categories");
  await askForData("/khac", "categories");
  await askForData("/van/view/newest/2", "slug:van");
  await askForData("/van/view/newest/2", "category:van", "categories");
  const prefetched = cacheModule.expireTags(["category:van"]);
  await vi.advanceTimersByTimeAsync(251);
  expect(await prefetched).toBe(true);

  await askForOldPage("/van/view/newest/3", "slug:van,category:van,categories");
  await askForData("/van/view/newest/3", "slug:van");
  const refreshed = cacheModule.expireTags(["category:van"]);
  await vi.advanceTimersByTimeAsync(8001);
  expect(await refreshed).toBe(false);
});

it("drops the least recently used page when it is full", async () => {
  const cache = open(5000);
  await store(cache, "/a", "a".repeat(900));
  await store(cache, "/b", "b".repeat(900));
  await cache.get("/a", PAGE);
  await store(cache, "/c", "c".repeat(900));
  expect(await cache.get("/b", PAGE)).toBeNull();
  expect(htmlOf(await cache.get("/a", PAGE))).toHaveLength(900);
  expect(htmlOf(await cache.get("/c", PAGE))).toHaveLength(900);

  await store(cache, "/huge", "x".repeat(5000));
  expect(await cache.get("/huge", PAGE)).toBeNull();
  expect(htmlOf(await cache.get("/a", PAGE))).toHaveLength(900);
});

it("counts a page once that is stored again and again", async () => {
  const cache = open(5000);
  await store(cache, "/a", "a".repeat(900));
  for (let i = 0; i < 20; i++) await store(cache, "/b", "b".repeat(900));
  expect(await cache.get("/a", PAGE)).not.toBeNull();
});
