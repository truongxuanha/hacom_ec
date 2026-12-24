import Link from "next/link";
import type { ReactNode } from "react";
import { buttonClass, type ButtonSize, type ButtonVariant } from "./button-class";

interface Props {
  variant: ButtonVariant;
  size?: ButtonSize;
  /** A path of this site, or an address such as `tel:`. */
  href: string;
  children: ReactNode;
}

/** A link that looks like a Button. */
export function ButtonLink({ variant, size = "medium", href, children }: Props) {
  const className = buttonClass(variant, size);
  return href.startsWith("/") ? (
    <Link className={className} href={href} prefetch={false}>
      {children}
    </Link>
  ) : (
    <a className={className} href={href}>
      {children}
    </a>
  );
}
