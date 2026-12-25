import Link from "next/link";
import { listingHref, type Sort } from "@/lib/listing";

interface Props {
  /** Address of the list without parameters. */
  path: string;
  sort: Sort;
  page: number;
  totalPages: number;
}

export function Pagination({ path, sort, page, totalPages }: Props) {
  if (totalPages <= 1) return null;
  const link = (target: number, text: string) => (
    <Link
      className="text-brand aria-[current]:font-bold aria-[current]:text-ink"
      href={listingHref(path, { sort, page: target })}
      prefetch={false}
      aria-current={target === page ? "page" : undefined}
    >
      {text}
    </Link>
  );
  return (
    <nav className="my-5" aria-label="Phân trang">
      <ul className="flex flex-wrap justify-center gap-4">
        {page > 1 && <li>{link(page - 1, "Trang trước")}</li>}
        {Array.from({ length: totalPages }, (_, i) => (
          <li key={i}>{link(i + 1, String(i + 1))}</li>
        ))}
        {page < totalPages && <li>{link(page + 1, "Trang sau")}</li>}
      </ul>
    </nav>
  );
}
