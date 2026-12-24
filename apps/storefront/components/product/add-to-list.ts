import { addToBasket } from "@/lib/basket";
import { describeOutcome } from "@/lib/list-texts";
import type { ProductReference } from "@/lib/product-reference";
import { formatQuantity, MAX_QUANTITY } from "@/lib/quantity";
import { notify } from "@/lib/toast";

/** Puts the product on the list to be quoted, and tells the visitor what came of it. */
export function addToList(product: ProductReference, wanted: number): void {
  const { outcome, quantity } = addToBasket(product, wanted);
  const done =
    quantity === MAX_QUANTITY
      ? `Số lượng trong danh sách là ${formatQuantity(quantity)}, mức tối đa cho mỗi sản phẩm`
      : "Đã thêm vào danh sách báo giá";
  notify(describeOutcome(outcome, "Danh sách báo giá", done));
}
