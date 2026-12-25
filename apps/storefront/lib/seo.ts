import type { Metadata } from "next";
import type { Category, Product } from "./api";
import { textOf } from "./description";
import { listingHref } from "./listing";
import { ALL_PRODUCTS, breadcrumbOf, HOME_LINK, PRODUCTS_LINK, type NavigationLink } from "./navigation";

/** About as much as a search engine shows. */
const DESCRIPTION_LENGTH = 160;

/** The backend makes no JPEG wider than this. */
const JPEG_WIDTH = 1200;

const CHARACTERS = new Intl.Segmenter("vi");

/** "product" is no type that Next.js knows: it would throw. */
const OPEN_GRAPH = { type: "website", siteName: "OKS Việt Nam", locale: "vi_VN" } as const;

/** What the head of a product page says (spec, section 8.4). */
export function productMetadata(product: Product, siteUrl: string): Metadata {
  const title = oneLine(product.seoTitle) || product.name;
  const description = descriptionOf(product);
  const url = addressOf(product, siteUrl);
  const [picture] = product.media;
  return {
    title,
    description,
    alternates: { canonical: url },
    openGraph: {
      ...OPEN_GRAPH,
      title,
      description,
      url,
      images: picture
        ? [
            {
              url: sharedAddressOf(picture),
              alt: picture.alt ?? product.name,
              ...sharedSizeOf(picture),
            },
          ]
        : [],
    },
  };
}

/**
 * The product and the way to it, as schema.org describes them, for a script element. It says no more than the page
 * shows: there is an offer only with a price, and the first variant stands for the product.
 */
export function structuredData(product: Product, siteUrl: string): string {
  const url = addressOf(product, siteUrl);
  const variant = product.variants[0];
  const price = variant?.price;
  // JSON leaves out what is undefined.
  return scriptText([
    {
      "@context": "https://schema.org",
      "@type": "Product",
      name: product.name,
      url,
      description: descriptionOf(product),
      image: product.media.length > 0 ? product.media.map(sharedAddressOf) : undefined,
      sku: variant?.sku ?? undefined,
      brand: product.brand ? { "@type": "Brand", name: product.brand.name } : undefined,
      offers: price ? { "@type": "Offer", url, price: price.amount, priceCurrency: price.currency } : undefined,
    },
    breadcrumbList([...breadcrumbOf(product), { name: product.name, href: `/${product.slug}` }], siteUrl),
  ]);
}

/**
 * What the head of a list of products says (spec of the category page, section 7.3): of a category, or of all products
 * with null. Each page has an address of its own, whatever its order. The description is only on the first one.
 */
export function categoryMetadata(category: Category | null, page: number, siteUrl: string): Metadata {
  const name = (category && (oneLine(category.seoTitle) || category.name)) ?? ALL_PRODUCTS;
  const title = page > 1 ? `${name} - Trang ${page}` : name;
  const description = page > 1 ? undefined : oneLine(category?.seoDescription ?? null) || undefined;
  const url = `${siteUrl}${listingHref(linkTo(category).href, { sort: "newest", page })}`;
  return {
    title,
    description,
    alternates: { canonical: url },
    openGraph: { ...OPEN_GRAPH, title, description, url },
  };
}

/** The way to a list of products, for a script element. */
export function categoryStructuredData(category: Category | null, siteUrl: string): string {
  const above = category ? breadcrumbOf(category) : [HOME_LINK];
  return scriptText([breadcrumbList([...above, linkTo(category)], siteUrl)]);
}

const linkTo = (category: Category | null): NavigationLink =>
  category ? { name: category.name, href: `/${category.slug}` } : { name: ALL_PRODUCTS, href: PRODUCTS_LINK.href };

function breadcrumbList(way: readonly NavigationLink[], siteUrl: string) {
  return {
    "@context": "https://schema.org",
    "@type": "BreadcrumbList",
    itemListElement: way.map(({ name, href }, i) => ({
      "@type": "ListItem",
      position: i + 1,
      name,
      item: `${siteUrl}${href}`,
    })),
  };
}

function scriptText(data: readonly object[]): string {
  // "</script>" in a name would end the element. JavaScript once took the other two for the end of a line.
  return JSON.stringify(data).replace(
    /[<\u2028\u2029]/g,
    (character) => `\\u${character.charCodeAt(0).toString(16).padStart(4, "0")}`,
  );
}

const addressOf = (product: Product, siteUrl: string) => `${siteUrl}/${product.slug}`;

/** For other sites, not all of which read AVIF. */
const sharedAddressOf = ({ fallbackUrl, url }: Product["media"][number]) => fallbackUrl ?? url;

function sharedSizeOf({ fallbackUrl, width, height }: Product["media"][number]) {
  if (!width || !height) return {};
  if (fallbackUrl === null || width <= JPEG_WIDTH) return { width, height };
  return { width: JPEG_WIDTH, height: Math.max(1, Math.round((height * JPEG_WIDTH) / width)) };
}

const oneLine = (text: string | null) => (text ?? "").replace(/\s+/g, " ").trim();

function descriptionOf({ seoDescription, summary, descriptionHtml }: Product): string | undefined {
  return oneLine(seoDescription) || oneLine(summary) || beginningOf(textOf(descriptionHtml ?? "")) || undefined;
}

/** As many whole words as fit. A character may be several code units, as in decomposed Vietnamese. */
function beginningOf(text: string): string {
  let count = 0;
  for (const { index } of CHARACTERS.segment(text)) {
    if (count++ < DESCRIPTION_LENGTH) continue;
    const space = text.lastIndexOf(" ", index);
    return text.slice(0, space > 0 ? space : index);
  }
  return text;
}
