"use client";

import type { ReactNode } from "react";
import { Badge } from "@/components/ui/Badge";
import { Button } from "@/components/ui/Button";
import { countPieces, useBasket } from "@/lib/basket";
import { openOverlay } from "@/lib/overlay";

/** Opens the list of products to be quoted. */
export function BasketButton({ className, children }: { className: string; children: ReactNode }) {
  return (
    <Button
      variant="bare"
      className={className}
      aria-haspopup="dialog"
      onClick={() => openOverlay({ name: "basket" })}
    >
      {children}
    </Button>
  );
}

/** How many pieces are on the list. */
export function BasketCount({ className }: { className: string }) {
  const pieces = countPieces(useBasket());
  return (
    <Badge variant="count" className={className}>
      {/* More digits would cover the icon. */}
      {pieces > 999 ? "999+" : pieces}
    </Badge>
  );
}
