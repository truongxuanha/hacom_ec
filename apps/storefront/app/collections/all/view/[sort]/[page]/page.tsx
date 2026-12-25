import type { Metadata } from "next";
import { notFound } from "next/navigation";
import { CategoryView } from "@/components/category/CategoryView";
import { getProducts, getTopCategories, linksOrNone } from "@/lib/api";
import { env } from "@/lib/env";
import { parseListing } from "@/lib/listing";
import { categoryMetadata, categoryStructuredData } from "@/lib/seo";

/** `/collections/all`, with or without a query: next.config.ts turns it into this path. */
interface Props {
  params: Promise<{ sort: string; page: string }>;
}

/** As in app/[slug]/page.tsx. */
export const revalidate = 3600;

export function generateStaticParams() {
  return [];
}

export async function generateMetadata({ params }: Props): Promise<Metadata> {
  const { list } = await listAt(params);
  return categoryMetadata(null, list.page, env().siteUrl);
}

export default async function AllProductsPage({ params }: Props) {
  const [{ list, sort }, categories] = await Promise.all([
    listAt(params),
    linksOrNone(getTopCategories(), "products"),
  ]);
  return (
    <>
      <script
        type="application/ld+json"
        dangerouslySetInnerHTML={{ __html: categoryStructuredData(null, env().siteUrl) }}
      />
      <CategoryView category={null} siblings={categories} list={list} sort={sort} />
    </>
  );
}

async function listAt(params: Props["params"]) {
  const listing = parseListing(await params) ?? notFound();
  return { list: (await getProducts(listing)) ?? notFound(), sort: listing.sort };
}
