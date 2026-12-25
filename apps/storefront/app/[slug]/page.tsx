import type { Metadata } from "next";
import { FIRST_PAGE } from "@/lib/listing";
import { SlugPage, slugMetadata } from "./slug-page";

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
  return slugMetadata({ slug: (await params).slug, listing: FIRST_PAGE });
}

export default async function Page({ params }: Props) {
  return <SlugPage slug={(await params).slug} listing={FIRST_PAGE} />;
}
