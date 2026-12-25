import Link from "next/link";
import { Icon } from "@/components/Icon";
import type { NavigationLink } from "@/lib/navigation";

interface Props {
  /** From the home page down, without the page itself. */
  way: readonly NavigationLink[];
  /** Name of the page. */
  current: string;
}

export function Breadcrumb({ way, current }: Props) {
  return (
    <nav className="my-5 text-12 text-meta max-sm:my-[13px]" aria-label="Đường dẫn">
      <ol className="flex flex-wrap items-center gap-x-[7px] max-sm:gap-x-[5px]">
        {way.map(({ name, href }, i) => (
          <li
            key={href}
            // On a phone there is no room for the categories.
            className={`flex max-w-full flex-none items-center gap-[7px] max-sm:gap-[5px] ${i > 1 ? "max-sm:hidden" : ""}`}
          >
            <Link className="truncate text-brand" href={href} prefetch={false}>
              {name}
            </Link>
            <Icon name="chevron" className="size-[13px] text-meta-arrow" />
          </li>
        ))}
        {/* Takes a line of its own only when less than this is left of the last one. */}
        <li className="min-w-[120px] flex-1 truncate" aria-current="page" title={current}>
          {current}
        </li>
      </ol>
    </nav>
  );
}
