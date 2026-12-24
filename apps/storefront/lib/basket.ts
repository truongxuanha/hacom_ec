import { createBrowserStore } from "./browser-store";
import { parseProductReference, type ProductReference } from "./product-reference";
import { MAX_QUANTITY } from "./quantity";

/** The list of products the visitor wants a quotation for. One line for each variant. */
export interface BasketLine extends ProductReference {
  /** 1 to 9,999. */
  quantity: number;
}

const store = createBrowserStore<BasketLine>({
  key: "oks.basket",
  version: 1,
  parse(value) {
    const product = parseProductReference(value);
    if (product === null) return null;
    const { quantity } = value as { quantity?: unknown };
    return typeof quantity === "number" && quantity === normalizeQuantity(quantity) ? { ...product, quantity } : null;
  },
  idOf: (line) => line.variantId,
});

/** The nearest quantity that can be ordered; 1 for what is no number. */
export function normalizeQuantity(value: number): number {
  return Math.min(MAX_QUANTITY, Math.max(1, Math.trunc(value) || 1));
}

export const useBasket = store.useItems;

/** Adds a product. When its variant is there already, the quantities add up and the other fields are renewed. */
export function addToBasket(product: ProductReference, quantity: number): void {
  const { productId, variantId, slug, name, sku, image } = product;
  store.update((lines) => {
    const present = lines.find((line) => line.variantId === variantId);
    const total = normalizeQuantity(normalizeQuantity(quantity) + (present?.quantity ?? 0));
    const added = { productId, variantId, slug, name, sku, image, quantity: total };
    return present ? lines.map((line) => (line === present ? added : line)) : [...lines, added];
  });
}

export function setQuantity(variantId: string, quantity: number): void {
  const wanted = normalizeQuantity(quantity);
  store.update((lines) =>
    lines.some((line) => line.variantId === variantId && line.quantity !== wanted)
      ? lines.map((line) => (line.variantId === variantId ? { ...line, quantity: wanted } : line))
      : lines,
  );
}

export function removeFromBasket(variantId: string): void {
  store.update((lines) =>
    lines.some((line) => line.variantId === variantId) ? lines.filter((line) => line.variantId !== variantId) : lines,
  );
}

export function clearBasket(): void {
  store.update((lines) => (lines.length === 0 ? lines : []));
}
