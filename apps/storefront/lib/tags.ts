import { isSlug } from "./slug";
import { isUuid } from "./uuid";

/**
 * The tags of cached answers. The backend sends the same texts when something changed: `products` with any product,
 * `categories` with any category (spec of the category page, section 6).
 */
export type CacheTag = "products" | "categories" | `slug:${string}` | `product:${string}` | `category:${string}`;

export const slugTag = (slug: string): CacheTag => `slug:${slug}`;
export const productTag = (id: string): CacheTag => `product:${id}`;
export const categoryTag = (id: string): CacheTag => `category:${id}`;

/** Whether the text is exactly one of the tags. */
export function isCacheTag(text: string): text is CacheTag {
  if (text === "products" || text === "categories") return true;
  const colon = text.indexOf(":");
  const value = text.slice(colon + 1);
  switch (text.slice(0, colon + 1)) {
    case "slug:":
      return isSlug(value);
    case "product:":
    case "category:":
      return isUuid(value);
    default:
      return false;
  }
}
