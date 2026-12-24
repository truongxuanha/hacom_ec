import type { ComponentPropsWithoutRef } from "react";
import { classes } from "./classes";

interface Props extends ComponentPropsWithoutRef<"div"> {
  as?: "div" | "section" | "aside";
  /** The corners: those of a box of the page, or the slightly larger ones of a card. */
  radius?: "panel" | "card";
}

/** The white box with a frame. `className` brings its padding and its place in the layout. */
export function Panel({ as: Element = "div", radius = "panel", className, ...props }: Props) {
  return (
    <Element
      className={classes("min-w-0 border bg-white", radius === "panel" ? "rounded-panel" : "rounded-card", className)}
      {...props}
    />
  );
}
