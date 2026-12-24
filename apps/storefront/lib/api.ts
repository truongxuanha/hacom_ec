import "server-only";
import { unstable_cache } from "next/cache";
import { workAsyncStorage } from "next/dist/server/app-render/work-async-storage.external";
import { cache } from "react";
import type { components } from "@oks/api-client";
import type { BackendRequestInit } from "./backend-fetch";
import { env } from "./env";
import { isSlug } from "./slug";
import { categoryTag, productTag, slugTag, type CacheTag } from "./tags";

type Schemas = components["schemas"];

export type Product = Schemas["ProductResponse"];
export type ProductCard = Schemas["ProductCardResponse"];
/** What a slug leads to. Only types that have a page: the others are not found. */
export type Route = Schemas["RouteResponse"] & { type: "PRODUCT" };

const HOUR = 3600;
const MINUTE = 60;

/** For each request that Next.js works on: the paths that failed, and how. */
const failures = new WeakMap<object, Map<string, unknown>>();

/**
 * Fails at once when the path has failed for the same request before. After an error Next.js renders its error page,
 * and for that it asks for the metadata again, outside the `cache` of the first render. With a backend that hangs, the
 * visitor would wait twice, and so would a tag that expires.
 */
async function read<T>(path: string, tags: CacheTag[]): Promise<T | null> {
  const request = workAsyncStorage.getStore();
  if (request === undefined) return ask<T>(path, tags);
  let failed = failures.get(request);
  if (failed === undefined) failures.set(request, (failed = new Map()));
  if (failed.has(path)) throw failed.get(path);
  try {
    return await ask<T>(path, tags);
  } catch (error) {
    failed.set(path, error);
    throw error;
  }
}

/**
 * Asks the backend. The time limit is in lib/backend-fetch.ts, below the cache of Next.js. Each reader below is wrapped
 * in `cache`: the metadata and the page of one render share the answer.
 *
 * @returns null when the backend answers 404
 */
async function ask<T>(path: string, tags: CacheTag[]): Promise<T | null> {
  const { apiBaseUrl, internalKey } = env();
  const init: BackendRequestInit = {
    headers: { "X-OKS-Internal-Key": internalKey },
    next: { tags, revalidate: HOUR },
    cacheTags: tags,
  };
  const response = await fetch(`${apiBaseUrl}${path}`, init);
  if (response.status === 404) return null;
  // Thrown, not returned: Next.js then keeps the page it has instead of storing a failure.
  if (!response.ok) throw new Error(`The API answered ${response.status} for ${path}`);
  return (await response.json()) as T;
}

/**
 * What the slug leads to, or null when there is no page. With `moved`, the slug is a former one and `route.slug` the
 * current one.
 */
export const findRoute = cache(async (slug: string): Promise<Route | null> => {
  if (!isSlug(slug)) return null;
  const route = await read<Schemas["RouteResponse"]>(`/api/v1/routes/${slug}`, [slugTag(slug)]);
  return route !== null && isProduct(route) ? route : null;
});

const isProduct = (route: Schemas["RouteResponse"]): route is Route => route.type === "PRODUCT";

const readProduct = cache((slug: string, id: string) =>
  read<Product>(`/api/v1/products/${slug}`, [productTag(id)]),
);

/** The product of a route that has not moved, or null when it is gone since. */
export function getProduct(route: Pick<Route, "id" | "slug">): Promise<Product | null> {
  return readProduct(route.slug, route.id);
}

const readRelated = cache((slug: string, id: string, categoryId: string) =>
  read<ProductCard[]>(`/api/v1/products/${slug}/related`, [productTag(id), categoryTag(categoryId)]),
);

/**
 * Up to 5 products of the same primary category. Throws like the others: a page that does without them calls
 * `refreshSoon`.
 */
export async function getRelatedProducts(
  product: Pick<Product, "id" | "slug" | "primaryCategoryId">,
): Promise<ProductCard[]> {
  if (product.primaryCategoryId === null) return [];
  return (await readRelated(product.slug, product.id, product.primaryCategoryId)) ?? [];
}

/**
 * Lets the page that is being rendered live for a minute instead of an hour, because something is missing from it.
 * Next.js gives a page the shortest lifetime among all that was read for it, so this reads something short-lived.
 */
export async function refreshSoon(product: Pick<Product, "id">): Promise<void> {
  const readNothing = unstable_cache(async () => null, ["incomplete-page", product.id], {
    revalidate: MINUTE,
    tags: [productTag(product.id)],
  });
  await readNothing();
}
