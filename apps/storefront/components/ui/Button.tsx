import type { ComponentProps } from "react";
import { buttonClass, type ButtonSize, type ButtonVariant } from "./button-class";

export type ButtonLook =
  | { variant: ButtonVariant; size?: ButtonSize }
  /** Has no look of its own, for what does not look like a button: an entry of a menu, a picture. */
  | { variant: "bare"; size?: never; className: string };

/** With a look, `className` is for the place in the layout only. */
export function Button({ variant, size = "medium", className, ...props }: ComponentProps<"button"> & ButtonLook) {
  return (
    <button
      type="button"
      className={variant === "bare" ? className : buttonClass(variant, size, className)}
      {...props}
    />
  );
}
