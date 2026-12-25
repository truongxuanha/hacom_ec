import type { Metadata } from "next";
import { notFound, permanentRedirect } from "next/navigation";
import { CategoryView } from "@/components/category/CategoryView";
import { ProductView } from "@/components/product/ProductView";
import {
  findRoute,
  getCategory,
  getCategoryProducts,
  getProduct,
  getRelatedProducts,
  getSiblings,
  linksOrNone,
  refreshSoon,
  type Category,
  type Product,
  type ProductCard,
  type ProductList,
} from "@/lib/api";
import { env } from "@/lib/env";
import { listingHref, type Listing } from "@/lib/listing";
import { categoryMetadata, categoryStructuredData, productMetadata, structuredData } from "@/lib/seo";
import { categoryTag, productTag } from "@/lib/tags";

/*
 * What a slug leads to: a product or a category. Two routes show it: page.tsx without parameters, and
 * view/[sort]/[page] for an address with a page number or an order (`rewrites` in next.config.ts).
 */

interface Address {
  slug: string;
  /** null for an internal path that the rewrites do not make: there is no such page. */
  listing: Listing | null;
}

export async function slugMetadata(address: Address): Promise<Metadata> {
  const { product, category, list } = await contentOf(address);
  const { siteUrl } = env();
  return product ? productMetadata(product, siteUrl) : categoryMetadata(category, list.page, siteUrl);
}

export async function SlugPage(address: Address) {
  const { product, category, list, listing } = await contentOf(address);
  const { siteUrl } = env();
  if (product) {
    return (
      <>
        <script type="application/ld+json" dangerouslySetInnerHTML={{ __html: structuredData(product, siteUrl) }} />
        <ProductView product={product} related={await relatedOrNone(product)} />
      </>
    );
  }
  // An empty list means that those below are empty, too: they would lead nowhere.
  const showsChildren = category.children.length > 0 && list.totalItems > 0;
  const siblings = showsChildren ? null : await linksOrNone(getSiblings(category), categoryTag(category.id));
  return (
    <>
      <script
        type="application/ld+json"
        dangerouslySetInnerHTML={{ __html: categoryStructuredData(category, siteUrl) }}
      />
      <CategoryView category={category} siblings={siblings} list={list} sort={listing.sort} />
    </>
  );
}

type Content = { listing: Listing } & (
  | { product: Product; category?: undefined; list?: undefined }
  | { product?: undefined; category: Category; list: ProductList }
);

/** Asked for twice, by the metadata and by the page, and read once (lib/api.ts). */
async function contentOf({ slug, listing }: Address): Promise<Content> {
  if (listing === null) notFound();
  const route = await findRoute(slug);
  if (route === null) notFound();
  if (route.moved) permanentRedirect(listingHref(`/${route.slug}`, listing));
  if (route.type === "PRODUCT") {
    // A page number means nothing here. lib/page-cache.ts keeps no copy of the product for it.
    return { product: (await getProduct(route)) ?? notFound(), listing };
  }
  const [category, list] = await Promise.all([getCategory(route), getCategoryProducts(route, listing)]);
  if (category === null || list === null) notFound();
  return { category, list, listing };
}

/** The page is worth showing without its related products (spec, section 9), but not for an hour. */
async function relatedOrNone(product: Product): Promise<ProductCard[]> {
  try {
    return await getRelatedProducts(product);
  } catch (error) {
    console.error(`No related products for ${product.slug}:`, error);
    await refreshSoon(productTag(product.id));
    return [];
  }
}
