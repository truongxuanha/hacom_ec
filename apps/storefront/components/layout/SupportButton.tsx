"use client";

import type { ReactNode } from "react";
import { Button } from "@/components/ui/Button";
import { openOverlay } from "@/lib/overlay";

interface Props {
  className: string;
  /** The product that the question is about. */
  topic?: string;
  children: ReactNode;
}

/** Opens the dialog with the ways to reach OKS. */
export function SupportButton({ className, topic, children }: Props) {
  return (
    <Button
      variant="bare"
      className={className}
      aria-haspopup="dialog"
      onClick={() => openOverlay({ name: "contact", topic })}
    >
      {children}
    </Button>
  );
}
