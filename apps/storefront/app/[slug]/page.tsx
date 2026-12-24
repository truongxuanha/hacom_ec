import type { Metadata } from "next";
import { notFound, permanentRedirect } from "next/navigation";
import { ProductView } from "@/components/product/ProductView";
import { findRoute, getProduct, getRelatedProducts, refreshSoon, type Product, type ProductCard } from "@/lib/api";
import { env } from "@/lib/env";
import { productMetadata, structuredData } from "@/lib/seo";

interface Props {
  params: Promise<{ slug: string }>;
}

/** Every page is renewed after an hour at the latest, should a change ever go unnoticed. */
export const revalidate = 3600;

/** Nothing is rendered at build time: the build needs no backend, and each page is kept after its first visit. */
export function generateStaticParams() {
  return [];
}

export async function generateMetadata({ params }: Props): Promise<Metadata> {
  return productMetadata(await productAt(params), env().siteUrl);
}

export default async function SlugPage({ params }: Props) {
  const product = await productAt(params);
  return (
    <>
      <script
        type="application/ld+json"
        dangerouslySetInnerHTML={{ __html: structuredData(product, env().siteUrl) }}
      />
      <ProductView product={product} related={await relatedOrNone(product)} />
    </>
  );
}

/** The product of this address. Asked for twice, by the metadata and by the page, and read once (lib/api.ts). */
async function productAt(params: Props["params"]): Promise<Product> {
  const route = await findRoute((await params).slug);
  if (route === null) notFound();
  if (route.moved) permanentRedirect(`/${route.slug}`);
  return (await getProduct(route)) ?? notFound();
}

/** The page is worth showing without its related products (spec, section 9), but not for an hour. */
async function relatedOrNone(product: Product): Promise<ProductCard[]> {
  try {
    return await getRelatedProducts(product);
  } catch (error) {
    console.error(`No related products for ${product.slug}:`, error);
    await refreshSoon(product);
    return [];
  }
}
