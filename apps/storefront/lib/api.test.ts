import { workAsyncStorage, type WorkStore } from "next/dist/server/app-render/work-async-storage.external";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { findRoute, getProduct, getRelatedProducts } from "./api";

// Next.js takes it from here, where its server puts it.
await vi.hoisted(async () => {
  const { AsyncLocalStorage } = await import("node:async_hooks");
  Object.assign(globalThis, { AsyncLocalStorage });
});

const PRODUCT_ID = "0197f3a0-1111-7abc-8def-0123456789ab";
const CATEGORY_ID = "0197f3a0-2222-7abc-8def-0123456789ab";
const ROUTE = { type: "PRODUCT", id: PRODUCT_ID, slug: "passbox", moved: false } as const;
const PRODUCT = { id: PRODUCT_ID, slug: "passbox", primaryCategoryId: CATEGORY_ID };

const backend = vi.fn<typeof fetch>();

beforeEach(() => {
  backend.mockReset();
  vi.stubGlobal("fetch", backend);
  vi.stubEnv("OKS_API_BASE_URL", "http://api:8080");
  vi.stubEnv("OKS_INTERNAL_KEY", "i".repeat(32));
  vi.stubEnv("OKS_REVALIDATE_KEY", "r".repeat(32));
  vi.stubEnv("SITE_URL", "http://localhost:3000");
  vi.stubEnv("SITE_ENV", "development");
});

afterEach(() => {
  vi.unstubAllGlobals();
  vi.unstubAllEnvs();
});

const READS = [
  {
    name: "findRoute",
    read: () => findRoute("passbox"),
    path: "/api/v1/routes/passbox",
    tags: ["slug:passbox"],
    body: ROUTE,
    unknown: null,
  },
  {
    name: "getProduct",
    read: () => getProduct(ROUTE),
    path: "/api/v1/products/passbox",
    tags: [`product:${PRODUCT_ID}`],
    body: PRODUCT,
    unknown: null,
  },
  {
    name: "getRelatedProducts",
    read: () => getRelatedProducts(PRODUCT),
    path: "/api/v1/products/passbox/related",
    tags: [`product:${PRODUCT_ID}`, `category:${CATEGORY_ID}`],
    body: [{ slug: "other" }],
    unknown: [],
  },
];

describe.each(READS)("$name", ({ read, path, tags, body, unknown }) => {
  it("asks the backend with the key and keeps the answer under its tags for an hour", async () => {
    backend.mockResolvedValue(Response.json(body));

    expect(await read()).toEqual(body);

    expect(backend).toHaveBeenCalledOnce();
    const [url, init] = backend.mock.calls[0]!;
    expect(url).toBe(`http://api:8080${path}`);
    expect(new Headers(init?.headers).get("X-OKS-Internal-Key")).toBe("i".repeat(32));
    expect(init?.next).toEqual({ tags, revalidate: 3600 });
    expect(init).toHaveProperty("cacheTags", tags);
  });

  it("takes 404 for an answer", async () => {
    backend.mockResolvedValue(new Response("{}", { status: 404 }));
    expect(await read()).toEqual(unknown);
  });

  it.each([401, 429, 500, 503])("throws on %i, without the key in the message", async (status) => {
    backend.mockResolvedValue(new Response("{}", { status }));
    const error = await Promise.resolve(read()).catch((thrown: unknown) => thrown);
    expect(String(error)).toMatch(new RegExp(`${status}.*${path}`));
    expect(String(error)).not.toContain("iiii");
  });

  it("throws when there is no connection", async () => {
    backend.mockRejectedValue(new TypeError("fetch failed"));
    await expect(read()).rejects.toThrow("fetch failed");
  });
});

it.each(["", "Passbox", "a/../b", "a%2Fb", "favicon.ico", "products", "admin", "x".repeat(201)])(
  "does not ask the backend for the slug %j",
  async (slug) => {
    expect(await findRoute(slug)).toBeNull();
    expect(backend).not.toHaveBeenCalled();
  },
);

it("tells where a former slug moved, under the tag of the former slug", async () => {
  backend.mockResolvedValue(Response.json({ ...ROUTE, moved: true }));
  expect(await findRoute("old-name")).toEqual({ ...ROUTE, moved: true });
  expect(backend.mock.calls[0]![1]?.next?.tags).toEqual(["slug:old-name"]);
});

it("has no page for a category yet", async () => {
  backend.mockResolvedValue(Response.json({ ...ROUTE, type: "CATEGORY" }));
  expect(await findRoute("phong-sach-cleanroom")).toBeNull();
});

it("knows without asking that a product without a category has no related ones", async () => {
  expect(await getRelatedProducts({ ...PRODUCT, primaryCategoryId: null })).toEqual([]);
  expect(backend).not.toHaveBeenCalled();
});

it("asks a failing backend once for each request of a visitor", async () => {
  backend.mockImplementation(async () => new Response(null, { status: 503 }));
  const visit = () =>
    workAsyncStorage.run({} as WorkStore, async () => {
      await expect(findRoute("passbox")).rejects.toThrow("503");
      await expect(findRoute("passbox")).rejects.toThrow("503");
    });
  await visit();
  expect(backend).toHaveBeenCalledTimes(1);
  await visit();
  expect(backend).toHaveBeenCalledTimes(2);
});
