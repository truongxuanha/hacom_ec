import Link from "next/link";
import { Icon } from "@/components/Icon";
import type { CategoryLink } from "@/lib/api";
import { formatQuantity } from "@/lib/quantity";

interface Props {
  /** What the categories are to the page. */
  title: string;
  links: readonly CategoryLink[];
  /** Slug of the category that the page shows. */
  current: string | undefined;
  /** Whether the categories are open on a phone at first. */
  isOpen: boolean;
}

const heading = "flex items-center gap-2 text-18 leading-[1.22] font-bold tracking-[-0.025em]";

const label = (
  <>
    <Icon name="filter" className="size-5" /> Danh mục
  </>
);

/** The categories to go on to: a box that is always open, and on a phone one that opens. */
export function CategorySidebar({ title, links, current, isOpen }: Props) {
  return (
    <nav
      className="self-start rounded-panel border bg-white p-[21px] max-sm:mb-[13px] max-sm:p-3.5"
      aria-label="Danh mục"
    >
      <h2 className={`${heading} max-sm:hidden`}>{label}</h2>
      {/* What it opens comes after it: inside, older browsers could not show it on a wide screen, where nothing opens. */}
      <details className="peer sm:hidden" open={isOpen}>
        <summary className={`${heading} cursor-pointer list-none [&::-webkit-details-marker]:hidden`}>
          {label}
          <Icon name="down" className="ml-auto size-5 transition-transform duration-200 in-open:rotate-180" />
        </summary>
      </details>
      <div className="mt-[15px] border-t pt-[15px] max-sm:hidden max-sm:peer-open:block">
        <h3 className="mb-[5px] text-14 leading-[1.6] tracking-normal">{title}</h3>
        <ul>
          {links.map(({ id, name, slug, productCount }) => (
            <li key={id}>
              <Link
                className="flex items-center gap-[9px] py-[5px] text-14 leading-[1.3] hover:text-brand aria-[current]:font-bold aria-[current]:text-brand"
                href={`/${slug}`}
                prefetch={false}
                aria-current={slug === current ? "page" : undefined}
              >
                <span className="min-w-0 flex-1 wrap-anywhere">{name}</span>
                {productCount !== undefined && (
                  <small className="text-[11.67px] text-filter-count">
                    {formatQuantity(productCount)}
                    <span className="sr-only"> sản phẩm</span>
                  </small>
                )}
              </Link>
            </li>
          ))}
        </ul>
      </div>
    </nav>
  );
}
