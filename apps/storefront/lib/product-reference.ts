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

/** The limits of the backend (AdminProductDtos.java). */
const MAX_NAME = 300;
const MAX_SKU = 100;
const MAX_IMAGE = 2000;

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
    name.length <= MAX_NAME &&
    (sku === null || (typeof sku === "string" && sku.length <= MAX_SKU)) &&
    (image === null ||
      (typeof image === "string" && image.startsWith("https://") && image.length <= MAX_IMAGE));
  return isValid ? { productId, variantId, slug, name, sku, image } : null;
}
