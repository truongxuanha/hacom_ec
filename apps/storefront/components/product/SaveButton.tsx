import { IconButton } from "@/components/ui/IconButton";
import type { ProductReference } from "@/lib/product-reference";

/** Will put the product on the list of saved ones, or take it off (Task 10). */
export function SaveButton({
  product,
  variant,
  className,
}: {
  product: ProductReference;
  variant: "outline" | "floating";
  className?: string;
}) {
  return (
    <IconButton
      variant={variant}
      className={className}
      icon="heart"
      label={`Lưu sản phẩm ${product.name}`}
      aria-pressed={false}
    />
  );
}
