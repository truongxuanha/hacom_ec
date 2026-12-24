import { isSlug } from "./slug";
import { isUuid } from "./uuid";

/** The tags of cached answers. The backend sends the same texts when something changed (spec, section 7). */
export type CacheTag = `slug:${string}` | `product:${string}` | `category:${string}`;

export const slugTag = (slug: string): CacheTag => `slug:${slug}`;
export const productTag = (id: string): CacheTag => `product:${id}`;
export const categoryTag = (id: string): CacheTag => `category:${id}`;

/** Whether the text is exactly one of the three tags. */
export function isCacheTag(text: string): text is CacheTag {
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
