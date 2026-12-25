import Link from "next/link";
import { listingHref, shownPages, type Sort } from "@/lib/listing";
import { LIST_ID } from "./list-id";

interface Props {
  /** Address of the list without parameters. */
  path: string;
  sort: Sort;
  page: number;
  totalPages: number;
}

const box =
  "grid min-h-10 min-w-10 place-items-center rounded-control border border-page-link-line bg-white px-2.5 py-[7px] text-14 font-[650] text-page-link max-sm:min-h-[38px] max-sm:min-w-9";
const link =
  `${box} transition-colors duration-200 hover:border-brand hover:bg-page-link-soft hover:text-brand ` +
  "aria-[current]:border-brand aria-[current]:bg-brand aria-[current]:text-white";

export function Pagination({ path, sort, page, totalPages }: Props) {
  if (totalPages <= 1) return null;
  const hrefOf = (target: number) => `${listingHref(path, { sort, page: target })}#${LIST_ID}`;
  const step = (target: number, text: string, label: string) =>
    target < 1 || target > totalPages ? (
      <span className={`${box} px-3.5 opacity-42`} aria-hidden="true">
        {text}
      </span>
    ) : (
      <Link className={`${link} px-3.5`} href={hrefOf(target)} prefetch={false} aria-label={label}>
        {text}
      </Link>
    );
  return (
    <nav
      className="mt-6 flex flex-wrap items-center justify-center gap-2 rounded-panel border bg-white px-2.5 py-6 max-sm:gap-1.5 max-sm:px-[9px] max-sm:py-[17px]"
      aria-label="Phân trang"
    >
      {step(page - 1, "Trước", "Trang trước")}
      <ul className="contents">
        {shownPages(page, totalPages).map((target, i) => (
          <li key={i}>
            {target === null ? (
              <span className="px-0.5 text-page-gap">…</span>
            ) : (
              <Link
                className={link}
                href={hrefOf(target)}
                prefetch={false}
                aria-current={target === page ? "page" : undefined}
              >
                {target}
              </Link>
            )}
          </li>
        ))}
      </ul>
      {step(page + 1, "Sau", "Trang sau")}
      <span className="ml-2 text-13 text-page-note max-sm:mt-1 max-sm:ml-0 max-sm:basis-full max-sm:text-center">
        Trang {page} / {totalPages}
      </span>
    </nav>
  );
}
