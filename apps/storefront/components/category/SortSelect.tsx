"use client";

import { useRouter } from "next/navigation";
import { startTransition, useEffect, useOptimistic, useRef } from "react";
import { Button } from "@/components/ui/Button";
import { Select } from "@/components/ui/Input";
import { FIRST_PAGE, listingHref, SORT_NAMES, type Sort } from "@/lib/listing";
import { LIST_ID } from "./list-id";

/**
 * The address of the order that was chosen last. It is a page of its own, whose list is a new element: that one takes
 * over the focus. No other does, when the visitor has gone elsewhere before it came.
 */
let awaited: string | null = null;

const hrefOf = (path: string, sort: Sort) => listingHref(path, { sort, page: FIRST_PAGE.page });

/** Goes to the first page in the order that is chosen. Without JavaScript it is a form with a button. */
export function SortSelect({ path, sort }: { path: string; sort: Sort }) {
  const router = useRouter();
  const [shown, show] = useOptimistic(sort);
  const select = useRef<HTMLSelectElement>(null);

  useEffect(() => {
    // Whoever goes through the orders with the arrow keys would have to come back here after each.
    if (awaited === hrefOf(path, sort)) select.current?.focus({ preventScroll: true });
    awaited = null;
  }, [path, sort]);

  function change(next: Sort): void {
    const href = hrefOf(path, next);
    awaited = href;
    startTransition(() => {
      show(next);
      router.push(href, { scroll: false });
    });
  }

  return (
    <form className="flex items-center gap-2" action={`${path}#${LIST_ID}`}>
      <Select
        ref={select}
        variant="compact"
        name="sort"
        aria-label="Sắp xếp"
        // Firefox would keep the last choice when the page is loaded again.
        autoComplete="off"
        value={shown}
        onChange={(event) => change(event.target.value as Sort)}
      >
        {Object.entries(SORT_NAMES).map(([value, label]) => (
          <option key={value} value={value}>
            {label}
          </option>
        ))}
      </Select>
      <noscript>
        <Button variant="card" size="card" type="submit">
          Sắp xếp
        </Button>
      </noscript>
    </form>
  );
}
