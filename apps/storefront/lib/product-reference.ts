import type { PictureSource } from "./picture";
import { isSlug } from "./slug";
import { isUuid } from "./uuid";

/** What the browser keeps of a product, enough to show it without asking the backend. */
export interface ProductReference {
  productId: string;
  variantId: string;
  slug: string;
  name: string;
  sku: string | null;
  image: PictureSource | null;
}

/** The limits of the backend (AdminProductDtos.java). */
const MAX_NAME = 300;
const MAX_SKU = 100;
const MAX_ADDRESS = 2000;
/** As many sizes as the backend makes. */
const MAX_VARIANTS = 6;
const MAX_WIDTH = 100_000;

/** The reference in a stored value, without any other field, or null when one is missing or cannot be right. */
export function parseProductReference(value: unknown): ProductReference | null {
  if (typeof value !== "object" || value === null) return null;
  const { productId, variantId, slug, name, sku, image: storedImage } = value as Record<string, unknown>;
  const image = storedImage === null ? null : parsePicture(storedImage);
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
    image !== undefined;
  return isValid ? { productId, variantId, slug, name, sku, image } : null;
}

/** Undefined when anything is wrong. */
function parsePicture(value: unknown): PictureSource | undefined {
  if (typeof value !== "object" || value === null) return undefined;
  const { url, variants, fallbackUrl } = value as Record<string, unknown>;
  const isValid =
    isAddress(url) &&
    (fallbackUrl === null || isAddress(fallbackUrl)) &&
    Array.isArray(variants) &&
    variants.length <= MAX_VARIANTS &&
    variants.every(isVariant);
  return isValid ? { url, variants: variants.map(({ url, width }) => ({ url, width })), fallbackUrl } : undefined;
}

function isVariant(value: unknown): value is PictureSource["variants"][number] {
  if (typeof value !== "object" || value === null) return false;
  const { url, width } = value as Record<string, unknown>;
  return (
    isAddress(url) &&
    // Either would end the address in `srcset` and begin another one.
    !/[\s,]/.test(url) &&
    typeof width === "number" &&
    Number.isInteger(width) &&
    width > 0 &&
    width <= MAX_WIDTH
  );
}

/** Of a picture: with https, or of the storage on a developer's machine. */
function isAddress(value: unknown): value is string {
  return (
    typeof value === "string" &&
    (value.startsWith("https://") || /^http:\/\/localhost:\d+\//.test(value)) &&
    value.length <= MAX_ADDRESS
  );
}

/** Makes what version 1 stored, where `image` was an address, into what version 2 stores. Checks nothing. */
export function upgradeProductReference(value: unknown): unknown {
  const { image } = (value ?? {}) as { image?: unknown };
  if (typeof image !== "string") return value;
  return { ...(value as object), image: { url: image, variants: [], fallbackUrl: null } };
}
