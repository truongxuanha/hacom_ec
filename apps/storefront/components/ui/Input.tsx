import type { ComponentProps } from "react";
import { Icon } from "@/components/Icon";
import { classes } from "./classes";

const framed =
  "min-h-[43px] w-full rounded-control border border-field-line bg-white px-3 py-2.5 text-14 font-[650] text-ink " +
  "placeholder:text-placeholder aria-invalid:border-danger disabled:cursor-not-allowed disabled:opacity-65";

interface InputProps extends ComponentProps<"input"> {
  /** `bare` has neither a frame nor a sign of the focus: the box around it must show both. */
  variant?: "framed" | "bare";
}

export function Input({ variant = "framed", className, ...props }: InputProps) {
  return (
    <input
      className={classes(variant === "framed" ? framed : "outline-none placeholder:text-placeholder", className)}
      {...props}
    />
  );
}

export function Textarea({ className, ...props }: ComponentProps<"textarea">) {
  return <textarea className={classes(framed, className)} {...props} />;
}

interface SelectProps extends ComponentProps<"select"> {
  /** `compact` is as wide as its longest option, for a bar above a list. */
  variant?: "framed" | "compact";
}

export function Select({ variant = "framed", className, ...props }: SelectProps) {
  if (variant === "framed") return <select className={classes(framed, className)} {...props} />;
  return (
    <span className={classes("relative inline-flex", className)}>
      <select
        className="min-h-9 appearance-none rounded-[6px] border border-compact-line bg-white py-[7px] pr-[30px] pl-2.5 text-14 text-compact max-sm:text-12"
        {...props}
      />
      <Icon
        name="down"
        className="pointer-events-none absolute top-1/2 right-2 size-[15px] -translate-y-1/2 stroke-2 text-compact-arrow"
      />
    </span>
  );
}
