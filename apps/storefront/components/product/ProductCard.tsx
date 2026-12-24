import Link from "next/link";
import type { ProductCard as Card } from "@/lib/api";
import { formatPrice } from "@/lib/price";
import type { ProductReference } from "@/lib/product-reference";
import { AddButton } from "./AddButton";
import { SaveButton } from "./SaveButton";

export function ProductCard({ product }: { product: Card }) {
  const { slug, name, sku, image, price, brandName } = product;
  const reference: ProductReference = {
    productId: product.id,
    variantId: product.variantId,
    slug,
    name,
    sku,
    image: image?.url ?? null,
  };
  return (
    <article className="group relative flex h-[328px] min-w-0 flex-col overflow-hidden rounded-card border border-[#e0e7ed] bg-white shadow-card transition-colors duration-200 focus-within:border-brand hover:border-brand max-lg:h-[320px] max-sm:h-[300px]">
      <Link
        className="flex h-[158px] flex-none items-center justify-center overflow-hidden bg-linear-[155deg] from-[#f3f6f8] to-[#fafbfd] px-7 py-6 focus-visible:-outline-offset-3 max-lg:h-[150px] max-sm:h-[120px] max-sm:p-2.5"
        href={`/${slug}`}
        prefetch={false}
        aria-label={`Xem ${name}`}
      >
        {image ? (
          <img
            className="size-full object-contain mix-blend-multiply transition-transform duration-400 ease-[cubic-bezier(0.22,0.61,0.36,1)] group-hover:scale-[1.035]"
            src={image.url}
            alt={image.alt ?? name}
            width={image.width ?? undefined}
            height={image.height ?? undefined}
            loading="lazy"
          />
        ) : (
          <img className="w-20 opacity-60 mix-blend-multiply" src="/assets/logo.jpg" alt="" width={80} height={40} loading="lazy" />
        )}
      </Link>
      <SaveButton
        product={reference}
        className="absolute top-[13px] right-[13px] z-1 grid size-[35px] place-items-center rounded-full border border-[#e3e9ef] bg-white text-[#7993a3] shadow-[0_1px_3px_#15324b0b] max-sm:top-2 max-sm:right-2 max-sm:size-[29px]"
        iconClassName="size-[17px] max-sm:size-[15px]"
      />
      <div className="flex flex-1 flex-col px-[13px] py-3 max-sm:px-2.5 max-sm:pt-[11px] max-sm:pb-2.5">
        {brandName && (
          <span className="flex-none truncate text-11 leading-[1.35] font-bold tracking-[0.07em] text-[#65798d] uppercase">
            {brandName}
          </span>
        )}
        <Link
          className="mt-1.5 mb-[7px] line-clamp-2 h-[2.74em] flex-none text-[14.5px] leading-[1.37] font-bold tracking-[-0.025em] text-[#102e49] hover:text-brand max-sm:mt-[5px] max-sm:mb-1.5 max-sm:text-[12.5px]"
          title={name}
          href={`/${slug}`}
          prefetch={false}
        >
          {name}
        </Link>
        {sku && (
          <div className="flex-none truncate text-[11.5px] leading-normal text-[#748596]">
            Mã: <b className="font-semibold text-[#506b84]">{sku}</b>
          </div>
        )}
        <div className="mt-auto flex flex-none items-center justify-between gap-1.5 border-t border-[#e8edf2] pt-[9px] max-sm:flex-col max-sm:items-stretch">
          <div className="text-12 font-bold text-[#163754]">{price ? formatPrice(price) : "Liên hệ báo giá"}</div>
          <AddButton product={reference} />
        </div>
      </div>
    </article>
  );
}
