"use client";

import { usePathname, useSearchParams } from "next/navigation";
import { useEffect, useRef } from "react";

/**
 * Loads the page anew where the browser's history and Next.js do not agree. A plain link to a section makes an entry
 * without the state of Next.js, which ignores it when the visitor comes back to it from another page: the address
 * changes and the product does not.
 */
export function HistoryGuard() {
  const pathname = usePathname();
  const search = useSearchParams().toString();
  const shown = useRef(`${pathname}?${search}`);

  useEffect(() => {
    const address = `${pathname}?${search}`;
    if (shown.current !== address) {
      shown.current = address;
      // Without popover the category menu is open while it is the target, which a move to another page does not change.
      // Never on the first page: a link to the menu may be encoded, which no reload changes.
      const menu = document.querySelector(".category-menu:target");
      if (menu && location.hash !== `#${menu.id}`) location.reload();
    }

    function onPopState(event: PopStateEvent): void {
      if (event.state) return;
      if (location.pathname !== pathname || new URLSearchParams(location.search).toString() !== search) {
        location.reload();
      }
    }
    window.addEventListener("popstate", onPopState);
    return () => window.removeEventListener("popstate", onPopState);
  }, [pathname, search]);

  return null;
}
