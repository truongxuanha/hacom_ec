"use client";

import type { ReactNode } from "react";
import { Button, type ButtonLook } from "@/components/ui/Button";
import { openOverlay } from "@/lib/overlay";

type Props = ButtonLook & {
  /** The product that the question is about. */
  topic?: string;
  children: ReactNode;
};

/** Opens the dialog with the ways to reach OKS. */
export function SupportButton({ topic, children, ...look }: Props) {
  return (
    <Button
      {...look}
      aria-haspopup="dialog"
      onClick={() => openOverlay({ name: "contact", topic })}
    >
      {children}
    </Button>
  );
}
