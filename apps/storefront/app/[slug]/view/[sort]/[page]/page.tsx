import type { Metadata } from "next";
import { parseListing } from "@/lib/listing";
import { SlugPage, slugMetadata } from "../../../slug-page";

/** `/{slug}?sort=&page=`: next.config.ts turns the query into this path, which nobody can ask for directly. */
interface Props {
  params: Promise<{ slug: string; sort: string; page: string }>;
}

/** As in app/[slug]/page.tsx. */
export const revalidate = 3600;

export function generateStaticParams() {
  return [];
}

export async function generateMetadata({ params }: Props): Promise<Metadata> {
  const { slug, ...listing } = await params;
  return slugMetadata({ slug, listing: parseListing(listing) });
}

export default async function Page({ params }: Props) {
  const { slug, ...listing } = await params;
  return <SlugPage slug={slug} listing={parseListing(listing)} />;
}
