import { createBrowserStore, type Outcome } from "./browser-store";
import { describeLoss } from "./list-texts";
import { parseProductReference, type ProductReference } from "./product-reference";
import { normalizeQuantity } from "./quantity";
import { notify } from "./toast";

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
  onLost: () => notify(describeLoss("Danh sách báo giá")),
});

export const useBasket = store.useItems;
export const useIsBasketStored = store.useIsStored;

/** All products together, as the header shows it. */
export function countPieces(lines: readonly BasketLine[]): number {
  return lines.reduce((sum, { quantity }) => sum + quantity, 0);
}

/**
 * Adds a product. When its variant is there already, the quantities add up and the other fields are renewed.
 *
 * @returns what came of it, and the quantity that is wanted of the variant now: no more than MAX_QUANTITY
 */
export function addToBasket(product: ProductReference, quantity: number): { outcome: Outcome; quantity: number } {
  const { productId, variantId, slug, name, sku, image } = product;
  let total = 0;
  const outcome = store.update((lines) => {
    const present = lines.find((line) => line.variantId === variantId);
    total = normalizeQuantity(normalizeQuantity(quantity) + (present?.quantity ?? 0));
    const added = { productId, variantId, slug, name, sku, image, quantity: total };
    return present ? lines.map((line) => (line === present ? added : line)) : [...lines, added];
  });
  return { outcome, quantity: total };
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
