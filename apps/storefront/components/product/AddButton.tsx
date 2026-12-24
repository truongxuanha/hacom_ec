import { Icon } from "@/components/Icon";
import type { ProductReference } from "@/lib/product-reference";

/** The button of a card. Will add one piece to the list of products to be quoted (Task 10). */
export function AddButton({ product }: { product: ProductReference }) {
  return (
    <button
      className="flex min-h-[31px] items-center justify-center gap-1 rounded-control border border-[#b9d5e7] bg-white px-2 py-[5px] text-[11.5px] font-bold tracking-control whitespace-nowrap text-[#09669d] transition duration-200 hover:-translate-y-px hover:border-action hover:bg-[#eef7fd] active:translate-y-px max-sm:text-11"
      type="button"
      aria-label={`Báo giá: thêm ${product.name} vào danh sách`}
    >
      <Icon name="plus" className="size-3.5" /> Báo giá
    </button>
  );
}
