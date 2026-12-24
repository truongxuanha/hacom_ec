/** The rules of the backend (vn.oks.routing.domain.Slug): what they refuse has no page, so nobody needs to be asked. */
const FORMAT = /^[a-z0-9][a-z0-9-]{0,199}$/;

const RESERVED = new Set([
  "about",
  "account",
  "admin",
  "api",
  "blogs",
  "cart",
  "catalogue",
  "collections",
  "internal",
  "news",
  "products",
  "saved",
  "search",
  "services",
  "supplier",
]);

/** Whether a page can have this address, `/<slug>`. */
export function isSlug(text: string): boolean {
  return FORMAT.test(text) && !RESERVED.has(text);
}
