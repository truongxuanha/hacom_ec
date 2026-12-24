import type { ComponentProps } from "react";
import { Icon } from "@/components/Icon";
import type { IconName } from "@/lib/icons";
import { buttonClass } from "./button-class";
import { classes } from "./classes";

const round = "grid flex-none place-items-center rounded-full";

/** With `aria-pressed`: the icon is filled, too. */
const pressed =
  "aria-pressed:border-saved-line aria-pressed:bg-saved-soft aria-pressed:text-saved aria-pressed:[&>svg]:fill-current";
const pressedFloating =
  "aria-pressed:border-floating-saved-line aria-pressed:bg-floating-saved-soft aria-pressed:text-floating-saved aria-pressed:[&>svg]:fill-current";

const VARIANTS = {
  /** In a row with buttons of the size "column". */
  outline: { button: buttonClass("outline", "icon", pressed), icon: "size-5" },
  /** On a picture. */
  floating: {
    button: `${round} size-[35px] border border-floating-line bg-white text-floating-icon shadow-floating max-sm:size-[29px] ${pressedFloating}`,
    icon: "size-[17px] max-sm:size-[15px]",
  },
  /** In the corner of a box, to close it. */
  soft: { button: `${round} size-[34px] bg-close-soft text-close`, icon: "size-5" },
};

interface Props extends Omit<ComponentProps<"button">, "aria-label" | "children"> {
  /** What the button does, for those who do not see the icon. */
  label: string;
  icon: IconName;
  variant: keyof typeof VARIANTS;
}

/** `className` is for the place in the layout only. */
export function IconButton({ label, icon, variant, className, ...props }: Props) {
  const look = VARIANTS[variant];
  return (
    <button type="button" className={classes(look.button, className)} aria-label={label} {...props}>
      <Icon name={icon} className={look.icon} />
    </button>
  );
}
