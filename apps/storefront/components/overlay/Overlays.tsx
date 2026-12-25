"use client";

import { usePathname, useSearchParams } from "next/navigation";
import { Suspense, useEffect } from "react";
import { Toast } from "@/components/ui/Toast";
import { closeOverlay } from "@/lib/overlay";
import { BasketDialog } from "./BasketDialog";
import { ContactDialog } from "./ContactDialog";

/** What opens above every page. */
export function Overlays() {
  return (
    <>
      <BasketDialog />
      <ContactDialog />
      <Toast />
      {/* It reads the query, which no page has when it is rendered for the cache. */}
      <Suspense>
        <CloseOnMove />
      </Suspense>
    </>
  );
}

/** Overlays are in the layout, which stays when the visitor goes back to another page, or to another one of a list. */
function CloseOnMove() {
  const address = `${usePathname()}?${useSearchParams()}`;
  useEffect(() => closeOverlay, [address]);
  return null;
}
