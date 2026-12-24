import Link from "next/link";
import type { ReactNode } from "react";
import { outlineButton } from "@/components/button-styles";
import { Icon } from "@/components/Icon";
import { SupportButton } from "@/components/layout/SupportButton";
import { MAIN_ID } from "@/components/main-id";
import type { Product, ProductCard as Card } from "@/lib/api";
import { PHONE } from "@/lib/contact";
import { prepareDescription } from "@/lib/description";
import { PRODUCTS_LINK } from "@/lib/navigation";
import { formatPrice } from "@/lib/price";
import { CopySku } from "./CopySku";
import { ImageZoom } from "./ImageZoom";
import { ProductCard } from "./ProductCard";
import { PurchasePanel } from "./PurchasePanel";
import { Specifications } from "./Specifications";
import { panel, panelTitle, SECTIONS } from "./styles";

export function ProductView({ product, related }: { product: Product; related: readonly Card[] }) {
  // There is nothing to choose a variant with yet; the first one stands for the product, as on its card.
  const variant = product.variants[0];
  if (variant === undefined) throw new Error(`Product ${product.id} has no variant`);
  const category = product.breadcrumb.at(-1);
  return (
    <main id={MAIN_ID} tabIndex={-1} data-section="products" className="mx-auto w-page outline-none">
      <Breadcrumb product={product} />
      <Overview product={product} variant={variant} />
      <div className="mt-5 grid grid-cols-[minmax(0,1.5fr)_minmax(300px,0.7fr)] items-start gap-5 max-md:grid-cols-[minmax(0,1fr)] max-sm:mt-3.5 max-sm:gap-3.5">
        <div className={panel}>
          <JumpLinks hasDocuments={product.documents.length > 0} hasRelated={related.length > 0} />
          <Description html={product.descriptionHtml} />
          {product.documents.length > 0 && <Documents documents={product.documents} />}
        </div>
        <Specifications product={product} sku={variant.sku} />
      </div>
      {related.length > 0 && <Related products={related} category={category} />}
    </main>
  );
}

function Breadcrumb({ product }: { product: Product }) {
  const links = [
    { name: "Trang chủ", href: "/", className: "" },
    { ...PRODUCTS_LINK, className: "" },
    // There is no room for them on a phone.
    ...product.breadcrumb.map(({ name, slug }) => ({ name, href: `/${slug}`, className: "max-sm:hidden" })),
  ];
  return (
    <nav className="my-5 text-12 text-[#61798a] max-sm:my-[13px]" aria-label="Đường dẫn">
      <ol className="flex flex-wrap items-center gap-x-[7px] max-sm:gap-x-[5px]">
        {links.map(({ name, href, className }) => (
          <li key={href} className={`flex max-w-full flex-none items-center gap-[7px] max-sm:gap-[5px] ${className}`}>
            <Link className="truncate text-brand" href={href} prefetch={false}>
              {name}
            </Link>
            <Icon name="chevron" className="size-[13px] text-[#94a5af]" />
          </li>
        ))}
        {/* Takes a line of its own only when less than this is left of the last one. */}
        <li className="min-w-[120px] flex-1 truncate" aria-current="page" title={product.name}>
          {product.name}
        </li>
      </ol>
    </nav>
  );
}

function Overview({ product, variant }: { product: Product; variant: Product["variants"][number] }) {
  const { name, brand, summary, media } = product;
  const category = product.breadcrumb.at(-1);
  return (
    <section
      className="grid grid-cols-[minmax(0,0.82fr)_minmax(0,1.18fr)] gap-8 rounded-card border bg-white p-6 max-xl:gap-6 max-xl:p-5 max-md:grid-cols-[minmax(0,0.85fr)_minmax(0,1fr)] max-md:gap-4 max-md:p-4 max-sm:block max-sm:p-3"
      aria-label="Thông tin chính"
    >
      <Picture image={media[0]} name={name} />
      <div className="pt-1.5 pr-[5px] max-md:p-0 max-sm:px-0.5 max-sm:pt-[17px] max-sm:pb-0.5">
        {(brand || category) && (
          <div className="flex flex-wrap items-center gap-3 text-13 text-[#61798a] max-sm:gap-2 max-sm:text-12">
            {brand && (
              <span className="rounded-chip border border-[#cce3f0] bg-[#eaf6fc] px-[9px] py-[5px] text-12 leading-[1.4] font-[750] text-[#176a99]">
                {brand.name}
              </span>
            )}
            {brand && category && <span className="size-1 rounded-full bg-[#a3b7c5]" />}
            {category && <span>{category.name}</span>}
          </div>
        )}
        <h1 className="mt-3 mb-2.5 text-[clamp(26px,2.5vw,34px)] font-[740] tracking-[-0.033em] wrap-anywhere text-heading max-md:text-25 max-sm:mt-2.5 max-sm:text-[24px]">
          {name}
        </h1>
        {variant.sku && (
          <div className="mb-3.5 flex flex-wrap items-center gap-3.5 text-14 text-[#758b99] max-sm:gap-2 max-sm:text-13">
            <span>
              Mã sản phẩm: <strong className="font-bold wrap-anywhere text-[#27465c]">{variant.sku}</strong>
            </span>
            <CopySku sku={variant.sku} />
          </div>
        )}
        {summary && <p className="mb-[18px] text-14 leading-[1.7] whitespace-pre-line text-[#546b7a]">{summary}</p>}
        <div className="flex flex-wrap items-baseline gap-x-[15px] gap-y-2.5 border-t border-[#e8eef2] pt-[17px] pb-3 max-sm:flex-col max-sm:items-start max-sm:gap-1.5">
          <strong className="text-25 leading-[1.2] font-bold tracking-[-0.025em] text-[#096b9e] max-sm:text-[23px]">
            {variant.price ? formatPrice(variant.price) : "Liên hệ báo giá"}
          </strong>
          {!variant.price && (
            <span className="text-12 text-[#738996]">Giá &amp; khả năng cung ứng theo yêu cầu</span>
          )}
        </div>
        <PurchasePanel
          product={{
            productId: product.id,
            variantId: variant.id,
            slug: product.slug,
            name,
            sku: variant.sku,
            image: media[0]?.url ?? null,
          }}
        />
        <Help />
      </div>
    </section>
  );
}

function Picture({ image, name }: { image: Product["media"][number] | undefined; name: string }) {
  const frame =
    "relative flex h-full max-h-[500px] min-h-[365px] w-full items-center justify-center overflow-hidden rounded-[10px] border border-[#e4ebef] bg-[#f6f8fa] p-10 max-md:min-h-[325px] max-md:p-[22px] max-sm:h-[265px] max-sm:min-h-0";
  const height = "h-[330px] max-sm:h-[218px]";
  if (image === undefined) {
    return (
      <div className={frame} data-frame>
        <img
          className={`${height} w-[180px] object-contain opacity-60 mix-blend-multiply`}
          src="/assets/logo.jpg"
          alt="Chưa có ảnh sản phẩm"
          width={180}
          height={90}
        />
      </div>
    );
  }
  return (
    <ImageZoom name={name} className={frame}>
      <img
        className={`${height} w-full object-contain mix-blend-multiply transition-transform duration-280 group-hover:scale-[1.025]`}
        src={image.url}
        alt={image.alt ?? name}
        width={image.width ?? undefined}
        height={image.height ?? undefined}
        fetchPriority="high"
      />
    </ImageZoom>
  );
}

function Help() {
  return (
    <div className="grid grid-cols-[38px_minmax(0,1fr)_auto_auto] items-center gap-[9px] rounded-field border border-[#dceaf1] bg-[#f6fbfd] px-[11px] py-3 max-xl:grid-cols-[38px_minmax(0,1fr)_auto] max-sm:grid-cols-[34px_minmax(0,1fr)_auto] max-sm:gap-[7px] max-sm:px-[7px] max-sm:py-[9px]">
      <div className="grid size-[38px] place-items-center rounded-control bg-[#e7f2f8] text-[#176b96] max-sm:size-[34px]">
        <Icon name="headset" className="size-[21px]" />
      </div>
      <div>
        <strong className="text-13 font-bold text-[#21485f]">Hỗ trợ kỹ thuật &amp; tìm nguồn hàng</strong>
        <p className="mt-[3px] text-[11.5px] leading-normal text-muted">
          Đối chiếu mã, thông số và thiết bị thay thế.
        </p>
      </div>
      <a className="text-13 font-[750] whitespace-nowrap text-[#126d9d] max-sm:text-12" href={PHONE.href}>
        {PHONE.text}
      </a>
      <SupportButton className="rounded-[6px] border border-[#b6d6e7] bg-white p-2 py-[7px] text-12 font-bold whitespace-nowrap text-brand hover:bg-[#e8f4fa] max-xl:col-[2/4] max-xl:justify-self-start">
        Tư vấn
      </SupportButton>
    </div>
  );
}

function JumpLinks({ hasDocuments, hasRelated }: { hasDocuments: boolean; hasRelated: boolean }) {
  const link = (id: string, text: ReactNode) => (
    <a
      className="-mb-px border-b-2 border-transparent py-[15px] text-13 font-[650] whitespace-nowrap text-[#647b8b] hover:border-brand hover:text-brand focus-visible:border-brand focus-visible:text-brand max-sm:py-3 max-sm:text-12"
      href={`#${id}`}
    >
      {text}
    </a>
  );
  return (
    <nav
      className="flex flex-wrap items-center gap-4 border-b px-[23px] max-sm:gap-x-[15px] max-sm:gap-y-2 max-sm:px-3.5"
      aria-label="Nội dung chi tiết"
    >
      {link(SECTIONS.description, "Mô tả sản phẩm")}
      {link(SECTIONS.specifications, "Thông số kỹ thuật")}
      {hasDocuments && link(SECTIONS.documents, "Tài liệu kỹ thuật")}
      {hasRelated && link(SECTIONS.related, "Sản phẩm liên quan")}
    </nav>
  );
}

const content = "scroll-mt-[18px] px-6 py-[22px] max-sm:px-[15px] max-sm:py-[17px]";

function Description({ html }: { html: string | null }) {
  return (
    <article id={SECTIONS.description} className={content}>
      <h2 className={panelTitle}>Mô tả sản phẩm</h2>
      {html ? (
        // The backend has cleaned it (spec, section 6).
        <div className="description" dangerouslySetInnerHTML={{ __html: prepareDescription(html) }} />
      ) : (
        <p className="mt-3 text-muted">Thông tin chi tiết đang được cập nhật. Liên hệ OKS để được hỗ trợ.</p>
      )}
    </article>
  );
}

function Documents({ documents }: { documents: Product["documents"] }) {
  return (
    <section id={SECTIONS.documents} className={`border-t ${content}`}>
      <h2 className={panelTitle}>Tài liệu kỹ thuật</h2>
      <div className="mt-3.5 grid gap-2">
        {documents.map(({ name, url }, i) => (
          <a
            key={i}
            className="flex items-center gap-2.5 rounded-[8px] border p-3 text-14 wrap-anywhere text-[#24475c] hover:border-[#8fbfda] hover:bg-[#f7fbfd]"
            href={url}
            target="_blank"
            rel="noopener noreferrer"
          >
            <Icon name="file" className="size-5 text-[#176c9d]" />
            <span>{name}</span>
            <span className="ml-auto flex flex-none items-center gap-[5px] text-12 text-brand">
              Xem tài liệu <Icon name="chevron" className="size-3.5" />
            </span>
          </a>
        ))}
      </div>
    </section>
  );
}

function Related({
  products,
  category,
}: {
  products: readonly Card[];
  category: Product["breadcrumb"][number] | undefined;
}) {
  return (
    <section
      id={SECTIONS.related}
      className={`${panel} mt-[26px] p-[18px] max-sm:mt-4 max-sm:px-2.5 max-sm:py-3`}
      aria-labelledby="tieu-de-lien-quan"
    >
      <div className="mb-[15px] flex items-center justify-between gap-3">
        <h2 id="tieu-de-lien-quan" className={panelTitle}>
          Sản phẩm liên quan
        </h2>
        {category && (
          <Link
            className={`${outlineButton} max-sm:max-w-[100px] max-sm:p-[7px] max-sm:text-center max-sm:text-11 max-sm:leading-[1.25] max-sm:whitespace-normal`}
            href={`/${category.slug}`}
            prefetch={false}
          >
            Xem cùng danh mục
          </Link>
        )}
      </div>
      <div className="grid grid-cols-5 gap-3 max-xl:grid-cols-4 max-md:grid-cols-3 max-sm:grid-cols-2 max-sm:gap-[9px]">
        {products.map((product) => (
          <ProductCard key={product.id} product={product} />
        ))}
      </div>
    </section>
  );
}
