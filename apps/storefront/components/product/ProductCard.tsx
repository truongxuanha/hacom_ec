import Link from "next/link";
import { Picture } from "@/components/ui/Picture";
import type { ProductCard as Card } from "@/lib/api";
import { cardSizes, smallPicture } from "@/lib/picture";
import { formatPrice } from "@/lib/price";
import type { ProductReference } from "@/lib/product-reference";
import { AddButton } from "./AddButton";
import { SaveButton } from "./SaveButton";

interface Props {
  product: Card;
  /** For the attribute `sizes` of the picture: the width of a card depends on the grid around it. */
  sizesOf?: typeof cardSizes;
  /** `eager` for the cards that a visitor sees first. */
  loading?: "eager" | "lazy";
}

export function ProductCard({ product, sizesOf = cardSizes, loading = "lazy" }: Props) {
  const { slug, name, sku, image, price, brandName } = product;
  const reference: ProductReference = {
    productId: product.id,
    variantId: product.variantId,
    slug,
    name,
    sku,
    image: image && smallPicture(image),
  };
  return (
    <article className="group relative flex h-[328px] min-w-0 flex-col overflow-hidden rounded-card border border-card-line bg-white shadow-card transition-colors duration-200 focus-within:border-brand hover:border-brand max-lg:h-[320px] max-sm:h-[300px]">
      <Link
        className="flex h-[158px] flex-none items-center justify-center overflow-hidden bg-linear-[155deg] from-card-picture to-card-picture-end px-7 py-6 focus-visible:-outline-offset-3 max-lg:h-[150px] max-sm:h-[120px] max-sm:p-2.5"
        href={`/${slug}`}
        prefetch={false}
        aria-label={`Xem ${name}`}
      >
        {image ? (
          <Picture
            className="size-full object-contain mix-blend-multiply transition-transform duration-400 ease-[cubic-bezier(0.22,0.61,0.36,1)] group-hover:scale-[1.035]"
            picture={image}
            sizes={sizesOf(image)}
            alt={image.alt ?? name}
            width={image.width ?? undefined}
            height={image.height ?? undefined}
            loading={loading}
          />
        ) : (
          <img className="w-20 opacity-60 mix-blend-multiply" src="/assets/logo.jpg" alt="" width={80} height={40} loading={loading} />
        )}
      </Link>
      <SaveButton
        product={reference}
        variant="floating"
        className="absolute top-[13px] right-[13px] z-1 max-sm:top-2 max-sm:right-2"
      />
      <div className="flex flex-1 flex-col px-[13px] py-3 max-sm:px-2.5 max-sm:pt-[11px] max-sm:pb-2.5">
        {brandName && (
          <span className="flex-none truncate text-11 leading-[1.35] font-bold tracking-[0.07em] text-card-brand uppercase">
            {brandName}
          </span>
        )}
        <Link
          className="mt-1.5 mb-[7px] line-clamp-2 h-[2.74em] flex-none text-[14.5px] leading-[1.37] font-bold tracking-[-0.025em] text-card-title hover:text-brand max-sm:mt-[5px] max-sm:mb-1.5 max-sm:text-[12.5px]"
          title={name}
          href={`/${slug}`}
          prefetch={false}
        >
          {name}
        </Link>
        {sku && (
          <div className="flex-none truncate text-[11.5px] leading-normal text-card-sku">
            Mã: <b className="font-semibold text-card-sku-value">{sku}</b>
          </div>
        )}
        <div className="mt-auto flex flex-none items-center justify-between gap-1.5 border-t border-card-divider pt-[9px] max-sm:flex-col max-sm:items-stretch">
          <div className="text-12 font-bold text-card-price">{price ? formatPrice(price) : "Liên hệ báo giá"}</div>
          <AddButton product={reference} />
        </div>
      </div>
    </article>
  );
}
