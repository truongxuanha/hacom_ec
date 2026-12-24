import { createBrowserStore } from "./browser-store";
import { parseProductReference, type ProductReference } from "./product-reference";

/** A product the visitor marked with the heart. The variant is the one the basket gets from the list. */
export type SavedProduct = ProductReference;

const store = createBrowserStore<SavedProduct>({
  key: "oks.saved",
  version: 1,
  parse: parseProductReference,
  idOf: (product) => product.productId,
});

export const useSaved = store.useItems;

/** Saves the product, or forgets it when it is saved already, whichever variant that was. */
export function toggleSaved(product: SavedProduct): void {
  const { productId, variantId, slug, name, sku, image } = product;
  store.update((products) => {
    const others = products.filter((saved) => saved.productId !== productId);
    return others.length < products.length ? others : [...others, { productId, variantId, slug, name, sku, image }];
  });
}
