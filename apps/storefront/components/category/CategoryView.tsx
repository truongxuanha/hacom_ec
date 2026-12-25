import Link from "next/link";
import { Breadcrumb } from "@/components/layout/Breadcrumb";
import { MAIN_ID } from "@/components/main-id";
import { ProductCard } from "@/components/product/ProductCard";
import type { Category, CategoryLink, ProductList } from "@/lib/api";
import type { Sort } from "@/lib/listing";
import { ALL_PRODUCTS, breadcrumbOf, HOME_LINK, PRODUCTS_LINK } from "@/lib/navigation";
import { Pagination } from "./Pagination";

interface Props {
  /** null for all products. */
  category: Category | null;
  /** Shown when the category has no children. For all products, the categories of the first level. */
  siblings: readonly CategoryLink[];
  list: ProductList;
  sort: Sort;
}

export function CategoryView({ category, siblings, list, sort }: Props) {
  const name = category?.name ?? ALL_PRODUCTS;
  const path = category ? `/${category.slug}` : PRODUCTS_LINK.href;
  const links: readonly CategoryLink[] = category?.children.length ? category.children : siblings;
  return (
    <main id={MAIN_ID} tabIndex={-1} data-section="products" className="mx-auto w-page outline-none">
      <Breadcrumb way={category ? breadcrumbOf(category) : [HOME_LINK]} current={name} />
      <h1 className="text-25 text-heading">{name}</h1>
      <p className="text-muted">{list.totalItems} sản phẩm</p>
      {links.length > 0 && (
        <nav className="my-5" aria-label="Danh mục">
          <ul className="flex flex-wrap gap-4">
            {links.map(({ id, name, slug, productCount }) => (
              <li key={id}>
                <Link
                  className="text-brand aria-[current]:font-bold"
                  href={`/${slug}`}
                  prefetch={false}
                  aria-current={slug === category?.slug ? "page" : undefined}
                >
                  {name}
                </Link>
                {productCount !== undefined && ` (${productCount})`}
              </li>
            ))}
          </ul>
        </nav>
      )}
      {list.items.length > 0 ? (
        <ul className="grid grid-cols-5 gap-3 max-xl:grid-cols-4 max-md:grid-cols-3 max-sm:grid-cols-2 max-sm:gap-[9px]">
          {list.items.map((product) => (
            <li key={product.id} className="min-w-0">
              <ProductCard product={product} />
            </li>
          ))}
        </ul>
      ) : (
        <p>Chưa có sản phẩm trong danh mục này.</p>
      )}
      <Pagination path={path} sort={sort} page={list.page} totalPages={list.totalPages} />
    </main>
  );
}
