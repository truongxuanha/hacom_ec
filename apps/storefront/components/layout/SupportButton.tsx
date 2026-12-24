import type { ReactNode } from "react";
import { Button } from "@/components/ui/Button";

/** Will open the contact dialog (Task 10). */
export function SupportButton({ className, children }: { className: string; children: ReactNode }) {
  return (
    <Button variant="bare" className={className}>
      {children}
    </Button>
  );
}
