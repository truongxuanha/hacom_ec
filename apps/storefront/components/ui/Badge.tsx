import type { ReactNode } from "react";
import { classes } from "./classes";

const VARIANTS = {
  brand: "rounded-chip border border-badge-line bg-badge-soft px-[9px] py-[5px] text-12 leading-[1.4] font-[750] text-badge",
  /** A number on the corner of an icon. */
  count:
    "grid h-[17px] min-w-[17px] place-content-center rounded-[20px] border border-white bg-accent px-0.5 text-[10px] leading-[14px] text-white",
  /** What a click on a picture does. */
  picture:
    "flex items-center gap-[5px] rounded-control border border-picture-badge-line bg-white px-[9px] py-1.5 text-12 text-picture-badge shadow-picture-badge",
};

interface Props {
  variant: keyof typeof VARIANTS;
  /** For the place in the layout only. */
  className?: string;
  children: ReactNode;
}

export function Badge({ variant, className, children }: Props) {
  return <span className={classes(VARIANTS[variant], className)}>{children}</span>;
}
