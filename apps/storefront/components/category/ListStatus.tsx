"use client";

import { useSearchParams } from "next/navigation";
import { useEffect, useRef } from "react";
import { readListing, SORT_NAMES } from "@/lib/listing";

/**
 * Tells a screen reader which page of the list, in which order, has taken the place of another. In a layout that these
 * pages share: a new element would be silent, and one that came along from another list would speak as well as Next.js.
 *
 * Next.js reads the title when the page has changed. Usually it is not there yet, and the heading in its place is the
 * same for the whole list. After Back or Forward the title is there, with the page number unless that is 1.
 */
export function ListStatus() {
  const { sort, page } = readListing(useSearchParams());
  const region = useRef<HTMLParagraphElement>(null);
  const shown = useRef(`${sort} ${page}`);

  useEffect(() => {
    const listing = `${sort} ${page}`;
    // Nothing about the first page: the screen reader reads that one by itself.
    if (shown.current === listing || region.current === null) return;
    shown.current = listing;
    const order = `sắp xếp: ${SORT_NAMES[sort]}`;
    const isPageRead = page > 1 && document.title !== "";
    region.current.textContent = isPageRead ? order : `Trang ${page}, ${order}`;
  }, [sort, page]);

  return <p ref={region} role="status" className="sr-only" data-list-status />;
}
