import { Icon } from "@/components/Icon";
import type { ProductReference } from "@/lib/product-reference";

/** Will put the product on the list of saved ones, or take it off (Task 10). */
export function SaveButton({
  product,
  className,
  iconClassName,
}: {
  product: ProductReference;
  className: string;
  iconClassName: string;
}) {
  return (
    <button className={className} type="button" aria-pressed={false} aria-label={`Lưu sản phẩm ${product.name}`}>
      <Icon name="heart" className={iconClassName} />
    </button>
  );
}
