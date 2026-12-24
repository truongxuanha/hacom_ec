import type { ReactNode } from "react";
import { Badge } from "@/components/ui/Badge";
import { Button } from "@/components/ui/Button";

/** Will open the list of products to be quoted (Task 10). */
export function BasketButton({ className, children }: { className: string; children: ReactNode }) {
  return (
    <Button variant="bare" className={className}>
      {children}
    </Button>
  );
}

/** Will show how many products are in the list (Task 10): zero is right for a first visit. */
export function BasketCount({ className }: { className: string }) {
  return (
    <Badge variant="count" className={className}>
      0
    </Badge>
  );
}
