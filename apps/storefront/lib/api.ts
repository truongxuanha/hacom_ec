import "server-only";
import { unstable_cache } from "next/cache";
import { workAsyncStorage } from "next/dist/server/app-render/work-async-storage.external";
import { cache } from "react";
import type { components } from "@oks/api-client";
import type { BackendRequestInit } from "./backend-fetch";
import { env } from "./env";
import { FIRST_PAGE, listingHref, type Listing } from "./listing";
import { isSlug } from "./slug";
import { categoryTag, productTag, slugTag, type CacheTag } from "./tags";

type Schemas = components["schemas"];

export type Product = Schemas["ProductResponse"];
export type ProductCard = Schemas["ProductCardResponse"];
export type Category = Schemas["CategoryResponse"];
export type ProductList = Schemas["ProductListResponse"];
/** A category in the list next to the products. The number is missing where nothing would keep it right. */
export type CategoryLink = Omit<Schemas["CategoryLinkResponse"], "productCount"> & { productCount?: number };
/** What a slug leads to. */
export type Route = Schemas["RouteResponse"];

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
 * Asks the backend. The time limit is in lib/backend-fetch.ts, below the cache of Next.js. The readers below that both the
 * metadata and the page use are wrapped in `cache`: the two share the answer in one render.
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
 * As `read`, for what the backend has if it is right about the rest. A 404 is an error here and not an answer: "not
 * found" would be kept for an hour, also when the backend was an old one, or removed the category a moment ago. An error is
 * not kept, and an older page stays.
 */
async function readExisting<T>(path: string, tags: CacheTag[]): Promise<T> {
  const answer = await read<T>(path, tags);
  if (answer === null) throw new Error(`The API answered 404 for ${path}`);
  return answer;
}

/** A page of a list, or null beyond the last one. Every list has a first page, be it empty. */
function readList(address: string, tags: CacheTag[], page: number): Promise<ProductList | null> {
  return page === FIRST_PAGE.page ? readExisting(address, tags) : read(address, tags);
}

/**
 * What the slug leads to, or null when there is no page. With `moved`, the slug is a former one and `route.slug` the
 * current one.
 */
export const findRoute = cache(async (slug: string): Promise<Route | null> => {
  if (!isSlug(slug)) return null;
  return read<Route>(`/api/v1/routes/${slug}`, [slugTag(slug)]);
});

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
 * `refreshSoon`. The same goes for `getTopCategories` and `getSiblings`.
 */
export async function getRelatedProducts(
  product: Pick<Product, "id" | "slug" | "primaryCategoryId">,
): Promise<ProductCard[]> {
  if (product.primaryCategoryId === null) return [];
  return (await readRelated(product.slug, product.id, product.primaryCategoryId)) ?? [];
}

const readCategory = cache((slug: string, id: string) =>
  readExisting<Category>(`/api/v1/categories/${slug}`, [categoryTag(id), "categories"]),
);

/** The category of a route that has not moved. Throws when the backend does not have it. */
export function getCategory(route: Pick<Route, "id" | "slug">): Promise<Category> {
  return readCategory(route.slug, route.id);
}

const readCategoryProducts = cache((address: string, id: string, page: number) =>
  readList(address, [categoryTag(id), "categories"], page),
);

/** The products of the category and of every one below it, or null beyond the last page. */
export function getCategoryProducts(route: Pick<Route, "id" | "slug">, listing: Listing): Promise<ProductList | null> {
  return readCategoryProducts(listingHref(`/api/v1/categories/${route.slug}/products`, listing), route.id, listing.page);
}

const readProducts = cache((address: string, page: number) => readList(address, ["products", "categories"], page));

/** All products, or null beyond the last page. */
export function getProducts(listing: Listing): Promise<ProductList | null> {
  return readProducts(listingHref("/api/v1/products", listing), listing.page);
}

/** The categories of the first level. For a page of all products: the numbers change with any of them. */
export async function getTopCategories(): Promise<CategoryLink[]> {
  return (await read<CategoryLink[]>("/api/v1/categories", ["products", "categories"])) ?? [];
}

/**
 * The categories next to one, itself among them. Without numbers: a change of a product in another category does not
 * renew the page.
 */
export async function getSiblings({ breadcrumb }: Category): Promise<CategoryLink[]> {
  const parent = breadcrumb.at(-1);
  const siblings = parent
    ? (await read<Category>(`/api/v1/categories/${parent.slug}`, ["categories"]))?.children
    : await read<CategoryLink[]>("/api/v1/categories", ["categories"]);
  return (siblings ?? []).map(({ id, name, slug }) => ({ id, name, slug }));
}

/**
 * Lets the page that is being rendered live for a minute instead of an hour, because something is missing from it.
 * Next.js gives a page the shortest lifetime among all that was read for it, so this reads something short-lived.
 *
 * @param tag one that the page has anyway
 */
export async function refreshSoon(tag: CacheTag): Promise<void> {
  const readNothing = unstable_cache(async () => null, ["incomplete-page", tag], {
    revalidate: MINUTE,
    tags: [tag],
  });
  await readNothing();
}

/** The links to other categories, or none when they fail: the page is worth showing without them, but not for an hour. */
export async function linksOrNone(links: Promise<CategoryLink[]>, tag: CacheTag): Promise<CategoryLink[]> {
  try {
    return await links;
  } catch (error) {
    console.error(`No category links for a page with the tag ${tag}:`, error);
    await refreshSoon(tag);
    return [];
  }
}
