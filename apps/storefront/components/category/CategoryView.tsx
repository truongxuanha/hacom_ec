import { Breadcrumb } from "@/components/layout/Breadcrumb";
import { ContactBanner } from "@/components/layout/ContactBanner";
import { SupportButton } from "@/components/layout/SupportButton";
import { MAIN_ID } from "@/components/main-id";
import { ProductCard } from "@/components/product/ProductCard";
import { ButtonLink } from "@/components/ui/ButtonLink";
import { Panel } from "@/components/ui/Panel";
import type { Category, CategoryLink, ProductList } from "@/lib/api";
import type { Sort } from "@/lib/listing";
import { ALL_PRODUCTS, breadcrumbOf, HOME_LINK, PRODUCTS_LINK } from "@/lib/navigation";
import { listCardSizes } from "@/lib/picture";
import { formatQuantity } from "@/lib/quantity";
import { CategorySidebar } from "./CategorySidebar";
import { LIST_ID } from "./list-id";
import { Pagination } from "./Pagination";
import { SortSelect } from "./SortSelect";

interface Props {
  /** null for all products. */
  category: Category | null;
  /** Shown when the category has no children. For all products, the categories of the first level. */
  siblings: readonly CategoryLink[];
  list: ProductList;
  sort: Sort;
}

/** Cards in the first row of a wide window. */
const FIRST_ROW = 3;

export function CategoryView({ category, siblings, list, sort }: Props) {
  const name = category?.name ?? ALL_PRODUCTS;
  const path = category ? `/${category.slug}` : PRODUCTS_LINK.href;
  const isEmpty = list.items.length === 0;
  return (
    <main id={MAIN_ID} tabIndex={-1} data-section="products" className="mx-auto w-page outline-none">
      <Breadcrumb way={category ? breadcrumbOf(category) : [HOME_LINK]} current={name} />
      <h1 className="text-[37px] wrap-anywhere max-sm:text-[28px]">{name}</h1>
      <p className="mt-2 text-muted max-sm:text-14">Tra cứu sản phẩm công nghiệp theo danh mục.</p>
      <div className="mt-[26px] grid grid-cols-[260px_minmax(0,1fr)] gap-6 max-lg:grid-cols-[210px_minmax(0,1fr)] max-lg:gap-[15px] max-sm:block">
        <CategorySidebar {...categoriesAround(category, siblings)} current={category?.slug} isOpen={isEmpty} />
        <section id={LIST_ID} className="scroll-mt-4" aria-label="Danh sách sản phẩm">
          <Panel className="mb-4 flex min-h-[66px] flex-wrap items-center justify-between gap-2.5 rounded-field px-4 py-[13px] max-sm:min-h-0 max-sm:p-3">
            <Range list={list} />
            {list.totalItems > 1 && <SortSelect path={path} sort={sort} />}
          </Panel>
          {isEmpty ? (
            <Empty isCategory={category !== null} />
          ) : (
            <ul className="grid grid-cols-3 gap-[18px] max-lg:grid-cols-2 max-lg:gap-[13px] max-sm:gap-2.5">
              {list.items.map((product, i) => (
                <li key={product.id} className="min-w-0">
                  <ProductCard product={product} sizesOf={listCardSizes} loading={i < FIRST_ROW ? "eager" : "lazy"} />
                </li>
              ))}
            </ul>
          )}
          <Pagination path={path} sort={sort} page={list.page} totalPages={list.totalPages} />
        </section>
      </div>
      <ContactBanner />
    </main>
  );
}

function categoriesAround(category: Category | null, siblings: readonly CategoryLink[]) {
  if (category === null) return { title: "Danh mục chính", links: siblings };
  if (category.children.length > 0) return { title: "Danh mục con", links: category.children };
  return { title: "Danh mục cùng cấp", links: siblings };
}

/** Which products the page shows, and of how many. */
function Range({ list: { items, page, pageSize, totalItems } }: { list: ProductList }) {
  const first = (page - 1) * pageSize + 1;
  const last = first + items.length - 1;
  const value = (text: string) => <strong className="font-bold text-range-value">{text}</strong>;
  return (
    <p className="text-14 text-range max-sm:text-13">
      {items.length > 0 && (
        <>
          Hiển thị {value(first === last ? formatQuantity(first) : `${formatQuantity(first)}–${formatQuantity(last)}`)} /{" "}
        </>
      )}
      {value(formatQuantity(totalItems))} sản phẩm
    </p>
  );
}

function Empty({ isCategory }: { isCategory: boolean }) {
  return (
    <Panel className="px-5 py-10 text-center">
      <h2 className="mb-2.5 text-18 leading-[1.22] tracking-[-0.025em]">
        {isCategory ? "Danh mục chưa có sản phẩm" : "Chưa có sản phẩm"}
      </h2>
      <p className="mb-4 text-muted">Liên hệ OKS để được hỗ trợ tìm sản phẩm, hoặc xem danh mục khác.</p>
      <div className="flex flex-wrap justify-center gap-2.5">
        <SupportButton variant="primary">Liên hệ OKS</SupportButton>
        {isCategory && (
          <ButtonLink variant="outline" href={PRODUCTS_LINK.href}>
            Xem tất cả sản phẩm
          </ButtonLink>
        )}
      </div>
    </Panel>
  );
}
