"use client";

import { IconButton } from "@/components/ui/IconButton";
import { describeOutcome } from "@/lib/list-texts";
import type { ProductReference } from "@/lib/product-reference";
import { toggleSaved, useSaved } from "@/lib/saved";
import { notify } from "@/lib/toast";

interface Props {
  product: ProductReference;
  variant: "outline" | "floating";
  className?: string;
}

/** Puts the product on the list of saved ones, or takes it off. */
export function SaveButton({ product, variant, className }: Props) {
  const isSaved = useSaved().some(({ productId }) => productId === product.productId);

  function toggle(): void {
    const result = toggleSaved(product);
    const done = result.isSaved ? "Đã lưu sản phẩm" : "Đã bỏ lưu sản phẩm";
    notify(describeOutcome(result.outcome, "Danh sách đã lưu", done));
  }

  return (
    <IconButton
      variant={variant}
      className={className}
      icon="heart"
      label={`Lưu sản phẩm ${product.name}`}
      aria-pressed={isSaved}
      onClick={toggle}
    />
  );
}
