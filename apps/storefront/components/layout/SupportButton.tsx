import type { ReactNode } from "react";

/** Will open the contact dialog (Task 10). */
export function SupportButton({ className, children }: { className: string; children: ReactNode }) {
  return (
    <button className={className} type="button">
      {children}
    </button>
  );
}
