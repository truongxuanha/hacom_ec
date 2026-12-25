"use client";

import { useRouter } from "next/navigation";
import { startTransition, useEffect, useOptimistic, useRef } from "react";
import { Button } from "@/components/ui/Button";
import { Select } from "@/components/ui/Input";
import { FIRST_PAGE, listingHref, type Sort } from "@/lib/listing";
import { LIST_ID } from "./list-id";

const LABELS: Record<Sort, string> = { newest: "Mới nhất", "name-asc": "Tên A – Z", "name-desc": "Tên Z – A" };

/** Each order is a page of its own, whose list is a new element: that one takes over the focus. */
let isChanging = false;

/** Goes to the first page in the order that is chosen. Without JavaScript it is a form with a button. */
export function SortSelect({ path, sort }: { path: string; sort: Sort }) {
  const router = useRouter();
  const [shown, show] = useOptimistic(sort);
  const select = useRef<HTMLSelectElement>(null);

  useEffect(() => {
    // Whoever goes through the orders with the arrow keys would have to come back here after each.
    if (isChanging) select.current?.focus({ preventScroll: true });
    isChanging = false;
  }, [sort]);

  function change(next: Sort): void {
    isChanging = true;
    startTransition(() => {
      show(next);
      router.push(listingHref(path, { sort: next, page: FIRST_PAGE.page }), { scroll: false });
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
        {Object.entries(LABELS).map(([value, label]) => (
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
