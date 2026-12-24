import { createBrowserStore, type Outcome } from "./browser-store";
import { describeLoss } from "./list-texts";
import { parseProductReference, type ProductReference, upgradeProductReference } from "./product-reference";
import { notify } from "./toast";

/** A product the visitor marked with the heart. The variant is the one the basket gets from the list. */
export type SavedProduct = ProductReference;

const store = createBrowserStore<SavedProduct>({
  key: "oks.saved",
  version: 2,
  upgrade: upgradeProductReference,
  parse: parseProductReference,
  idOf: (product) => product.productId,
  onLost: () => notify(describeLoss("Danh sách đã lưu")),
});

export const useSaved = store.useItems;

/** Saves the product, or forgets it when it is saved already, whichever variant that was. */
export function toggleSaved(product: SavedProduct): { outcome: Outcome; isSaved: boolean } {
  const { productId, variantId, slug, name, sku, image } = product;
  let wasSaved = false;
  const outcome = store.update((products) => {
    const others = products.filter((saved) => saved.productId !== productId);
    wasSaved = others.length < products.length;
    return wasSaved ? others : [...others, { productId, variantId, slug, name, sku, image }];
  });
  return { outcome, isSaved: !wasSaved && outcome !== "full" };
}
