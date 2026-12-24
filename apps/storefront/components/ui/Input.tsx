import type { ComponentProps } from "react";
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

export function Select({ className, ...props }: ComponentProps<"select">) {
  return <select className={classes(framed, className)} {...props} />;
}
