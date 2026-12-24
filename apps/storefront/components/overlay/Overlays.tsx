"use client";

import { usePathname } from "next/navigation";
import { useEffect } from "react";
import { Toast } from "@/components/ui/Toast";
import { closeOverlay } from "@/lib/overlay";
import { BasketDialog } from "./BasketDialog";
import { ContactDialog } from "./ContactDialog";

/** What opens above every page. */
export function Overlays() {
  const pathname = usePathname();
  // They are in the layout, which stays when the visitor goes back to another page.
  useEffect(() => closeOverlay, [pathname]);
  return (
    <>
      <BasketDialog />
      <ContactDialog />
      <Toast />
    </>
  );
}
