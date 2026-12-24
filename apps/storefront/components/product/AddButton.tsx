import { Icon } from "@/components/Icon";
import { Button } from "@/components/ui/Button";
import type { ProductReference } from "@/lib/product-reference";

/** The button of a card. Will add one piece to the list of products to be quoted (Task 10). */
export function AddButton({ product }: { product: ProductReference }) {
  return (
    <Button variant="card" size="card" aria-label={`Báo giá: thêm ${product.name} vào danh sách`}>
      <Icon name="plus" className="size-3.5" /> Báo giá
    </Button>
  );
}
