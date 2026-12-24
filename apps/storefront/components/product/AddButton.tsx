"use client";

import { Icon } from "@/components/Icon";
import { Button } from "@/components/ui/Button";
import type { ProductReference } from "@/lib/product-reference";
import { addToList } from "./add-to-list";

/** The button of a card: adds one piece to the list of products to be quoted. */
export function AddButton({ product }: { product: ProductReference }) {
  return (
    <Button
      variant="card"
      size="card"
      aria-label={`Báo giá: thêm ${product.name} vào danh sách`}
      onClick={() => addToList(product, 1)}
    >
      <Icon name="plus" className="size-3.5" /> Báo giá
    </Button>
  );
}
