import { classes } from "./classes";

const VARIANTS = {
  primary: "bg-action text-white shadow-button hover:bg-action-dark hover:shadow-button-hover",
  outline: "border border-line-strong bg-white text-outline hover:border-outline-line hover:bg-outline-soft",
  brand: "bg-brand text-white hover:bg-brand-dark",
  card: "border border-card-action-line bg-white text-card-action hover:border-action hover:bg-card-action-soft",
  /** On a dark box. */
  dark: "border border-banner-line text-white hover:bg-banner-hover",
};

const medium = "min-h-[45px] gap-[9px] rounded-control px-[19px] py-3 text-14 whitespace-nowrap";

const SIZES = {
  medium,
  /** Next to a heading: small, and on two lines if need be, on a phone. */
  heading: `${medium} max-sm:max-w-[100px] max-sm:p-[7px] max-sm:text-center max-sm:text-11 max-sm:leading-[1.25] max-sm:whitespace-normal`,
  /** In a banner: smaller on a phone. */
  banner: `${medium} max-sm:min-h-[39px] max-sm:px-[13px] max-sm:py-[9px] max-sm:text-12`,
  /** For a column that may be narrower than the text, which then takes two lines. */
  column: "min-h-[46px] gap-[9px] rounded-control px-[9px] py-2.5 text-14 leading-[1.3] max-sm:text-13",
  card: "min-h-[31px] gap-1 rounded-control px-2 py-[5px] text-[11.5px] whitespace-nowrap max-sm:text-11",
  /** The end of a search box, which cuts off what is outside: corners and focus. */
  search:
    "min-h-12 px-[23px] text-14 whitespace-nowrap focus-visible:-outline-offset-3 max-sm:min-h-11 max-sm:px-[13px] max-sm:text-12",
  /** For IconButton. */
  icon: "min-h-[46px] rounded-control",
};

export type ButtonVariant = keyof typeof VARIANTS;
export type ButtonSize = Exclude<keyof typeof SIZES, "icon">;

/** The look of Button, ButtonLink and IconButton. Use those outside this directory. */
export function buttonClass(variant: ButtonVariant, size: keyof typeof SIZES, className?: string): string {
  return classes(
    "inline-flex items-center justify-center font-bold tracking-control transition duration-200",
    "hover:-translate-y-px active:translate-y-px disabled:pointer-events-none disabled:opacity-42",
    VARIANTS[variant],
    SIZES[size],
    className,
  );
}
