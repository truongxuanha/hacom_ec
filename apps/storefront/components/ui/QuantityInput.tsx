"use client";

import { useEffectEvent, useLayoutEffect, useRef, useState } from "react";
import { formatQuantity, MAX_QUANTITY, normalizeQuantity } from "@/lib/quantity";
import { notify } from "@/lib/toast";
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

function tellMaximum(): void {
  notify(`Số lượng tối đa là ${formatQuantity(MAX_QUANTITY)} cho mỗi sản phẩm`);
}

export function QuantityInput({ id, label, size, value, onChange }: Props) {
  const input = useRef<HTMLInputElement>(null);
  // What is being typed, which may be no quantity yet, and the value that goes with it. Null while the field shows the
  // value.
  const [draft, setDraft] = useState<{ text: string; value: number } | null>(null);
  // Someone else has changed the value.
  if (draft !== null && draft.value !== value) setDraft(null);
  /** What the field comes to when it is left now. */
  const settled = draft === null ? value : normalizeQuantity(Number(draft.text));
  const look = SIZES[size];

  function type(text: string): void {
    const typed = Number(text);
    const isTooMany = typed > MAX_QUANTITY;
    // Too many count as the most at once: the last digits must not be left out in silence.
    const quantity = isTooMany || typed === normalizeQuantity(typed) ? normalizeQuantity(typed) : value;
    if (isTooMany && !(Number(draft?.text) > MAX_QUANTITY)) tellMaximum();
    setDraft({ text, value: quantity });
    if (quantity !== value) onChange(quantity);
  }

  function set(quantity: number): void {
    setDraft(null);
    if (quantity !== value) onChange(quantity);
  }

  /** The field is left with this text in it. */
  function settle(text: string): void {
    if (Number(text) > MAX_QUANTITY) tellMaximum();
    set(normalizeQuantity(Number(text)));
  }

  // The visitor can type before React takes over, which leaves the field as it is and says nothing.
  const adoptTyped = useEffectEvent(() => {
    const field = input.current;
    if (field === null || field.value === String(value)) return;
    if (field === document.activeElement) {
      type(field.value);
    } else {
      const { value: text } = field;
      field.value = String(normalizeQuantity(Number(text)));
      settle(text);
    }
  });
  // A field that is taken out of the page, as when its dialog closes, gets no blur event.
  const leave = useEffectEvent(() => {
    if (draft) settle(draft.text);
  });
  useLayoutEffect(() => {
    adoptTyped();
    return () => leave();
  }, []);

  const step = (change: 1 | -1, name: string, sign: string) => (
    <button
      type="button"
      className={classes(
        "bg-quantity-button-soft select-none text-[19px] font-[650] text-quantity-button hover:bg-control-hover",
        "focus-visible:-outline-offset-3 disabled:pointer-events-none disabled:opacity-42",
        look.button,
      )}
      aria-label={`${name} ${label}`}
      disabled={normalizeQuantity(settled + change) === settled}
      onClick={() => set(settled + change)}
      // Firefox would bring back `disabled` with the page.
      {...{ autoComplete: "off" }}
    >
      {sign}
    </button>
  );

  return (
    <div className={classes("flex items-center overflow-hidden rounded-[6px] border", look.frame)}>
      {step(-1, "Giảm", "−")}
      <input
        ref={input}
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
        autoComplete="off"
        value={draft?.text ?? String(value)}
        onChange={(event) => type(event.target.value)}
        onBlur={() => draft && settle(draft.text)}
        // The wheel changes a number only while it has the focus. Without it, the wheel scrolls the page as elsewhere.
        onWheel={(event) => event.currentTarget.blur()}
      />
      {step(1, "Tăng", "+")}
    </div>
  );
}
