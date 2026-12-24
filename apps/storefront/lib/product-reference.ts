import { isSlug } from "./slug";
import { isUuid } from "./uuid";

/** What the browser keeps of a product, enough to show it without asking the backend. */
export interface ProductReference {
  productId: string;
  variantId: string;
  slug: string;
  name: string;
  sku: string | null;
  /** An https address. */
  image: string | null;
}

/** The reference in a stored value, without any other field, or null when one is missing or cannot be right. */
export function parseProductReference(value: unknown): ProductReference | null {
  if (typeof value !== "object" || value === null) return null;
  const { productId, variantId, slug, name, sku, image } = value as Record<string, unknown>;
  const isValid =
    typeof productId === "string" &&
    isUuid(productId) &&
    typeof variantId === "string" &&
    isUuid(variantId) &&
    // It becomes a link: "/evil.example" would lead off the site.
    typeof slug === "string" &&
    isSlug(slug) &&
    typeof name === "string" &&
    name !== "" &&
    (sku === null || typeof sku === "string") &&
    (image === null || (typeof image === "string" && image.startsWith("https://")));
  return isValid ? { productId, variantId, slug, name, sku, image } : null;
}
