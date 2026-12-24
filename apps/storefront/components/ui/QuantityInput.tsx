"use client";

import { useState } from "react";
import { MAX_QUANTITY, normalizeQuantity } from "@/lib/quantity";
import { classes } from "./classes";

const SIZES = {
  page: {
    frame: "border-quantity-line",
    button: "h-[38px] w-[34px]",
    input: "w-[55px]",
  },
  /** A line of the list of products. */
  row: {
    frame: "border-quantity-row-line",
    button: "h-[37px] w-[34px] max-sm:w-[25px]",
    input: "w-[42px] text-14 max-sm:w-[38px]",
  },
};

interface Props {
  /** For a `<label>` on the page. */
  id?: string;
  /** Names the field and completes the names of the buttons, "Giảm …" and "Tăng …": `số lượng`. */
  label: string;
  size: keyof typeof SIZES;
  value: number;
  /** Only ever gets a quantity that can be ordered. */
  onChange: (quantity: number) => void;
}

export function QuantityInput({ id, label, size, value, onChange }: Props) {
  // What is being typed, which may be no quantity yet. Null while the field shows the value.
  const [draft, setDraft] = useState<string | null>(null);
  const look = SIZES[size];

  function type(text: string): void {
    setDraft(text);
    const quantity = Number(text);
    if (quantity !== value && quantity === normalizeQuantity(quantity)) onChange(quantity);
  }

  function settle(): void {
    if (draft === null) return;
    setDraft(null);
    const quantity = normalizeQuantity(Number(draft));
    if (quantity !== value) onChange(quantity);
  }

  const step = (change: 1 | -1, name: string, sign: string) => (
    <button
      type="button"
      className={classes(
        "bg-quantity-button-soft text-[19px] font-[650] text-quantity-button hover:bg-control-hover",
        "focus-visible:-outline-offset-3 disabled:pointer-events-none disabled:opacity-42",
        look.button,
      )}
      aria-label={`${name} ${label}`}
      disabled={normalizeQuantity(value + change) === value}
      onClick={() => onChange(value + change)}
    >
      {sign}
    </button>
  );

  return (
    <div className={classes("flex items-center overflow-hidden rounded-[6px] border", look.frame)}>
      {step(-1, "Giảm", "−")}
      <input
        id={id}
        className={classes(
          "[appearance:textfield] text-center font-[650] text-quantity -outline-offset-2",
          "[&::-webkit-inner-spin-button]:appearance-none [&::-webkit-outer-spin-button]:appearance-none",
          look.input,
        )}
        aria-label={label}
        type="number"
        min={1}
        max={MAX_QUANTITY}
        value={draft ?? String(value)}
        onChange={(event) => type(event.target.value)}
        onBlur={settle}
      />
      {step(1, "Tăng", "+")}
    </div>
  );
}
