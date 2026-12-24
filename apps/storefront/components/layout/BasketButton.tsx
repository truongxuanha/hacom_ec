import type { ReactNode } from "react";

/** Will open the list of products to be quoted (Task 10). */
export function BasketButton({ className, children }: { className: string; children: ReactNode }) {
  return (
    <button className={className} type="button">
      {children}
    </button>
  );
}

/** Will show how many products are in the list (Task 10): zero is right for a first visit. */
export function BasketCount({ className }: { className: string }) {
  return (
    <span
      className={`grid h-[17px] min-w-[17px] place-content-center rounded-[20px] border border-white bg-accent text-[10px] leading-[14px] text-white ${className}`}
    >
      0
    </span>
  );
}
