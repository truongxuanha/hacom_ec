import { notFound, permanentRedirect } from "next/navigation";
import { findRoute, getProduct, getRelatedProducts } from "@/lib/api";

/** The least page that reads everything: the test puts it into the application until the real one exists. */
export const revalidate = 3600;

export function generateStaticParams() {
  return [];
}

export default async function Page({ params }: { params: Promise<{ slug: string }> }) {
  const route = await findRoute((await params).slug);
  if (route === null) notFound();
  if (route.moved) permanentRedirect(`/${route.slug}`);
  const product = await getProduct(route);
  if (product === null) notFound();
  const related = await getRelatedProducts(product);
  return (
    <main>
      <h1>{product.name}</h1>
      <p>Related: {related.map((card) => card.name).join(", ")}</p>
    </main>
  );
}
