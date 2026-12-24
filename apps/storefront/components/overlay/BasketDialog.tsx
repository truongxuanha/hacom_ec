"use client";

import Link from "next/link";
import { useRef } from "react";
import { flushSync } from "react-dom";
import { Button } from "@/components/ui/Button";
import { Dialog } from "@/components/ui/Dialog";
import { Picture } from "@/components/ui/Picture";
import { QuantityInput } from "@/components/ui/QuantityInput";
import {
  type BasketLine,
  countPieces,
  removeFromBasket,
  setQuantity,
  useBasket,
  useIsBasketStored,
} from "@/lib/basket";
import { TEMPORARY } from "@/lib/list-texts";
import { closeOverlay, useOverlay } from "@/lib/overlay";
import { formatQuantity } from "@/lib/quantity";
import { ContactPanel } from "./ContactPanel";

export function BasketDialog() {
  const isOpen = useOverlay()?.name === "basket";
  return (
    <Dialog title="Danh sách yêu cầu báo giá" open={isOpen} onClose={closeOverlay}>
      {isOpen && <Basket />}
    </Dialog>
  );
}

function Basket() {
  const lines = useBasket();
  const isStored = useIsBasketStored();
  const summary = useRef<HTMLParagraphElement>(null);
  const list = useRef<HTMLUListElement>(null);

  /** The focus would be lost with the button. It goes to that of the line which takes the place, or is the last now. */
  function remove(variantId: string, index: number): void {
    flushSync(() => removeFromBasket(variantId));
    const buttons = list.current?.querySelectorAll<HTMLButtonElement>("[data-remove]") ?? [];
    (buttons[Math.min(index, buttons.length - 1)] ?? summary.current)?.focus();
  }

  return (
    <>
      <p ref={summary} tabIndex={-1} className="-mt-1.5 text-14 text-muted">
        {lines.length > 0
          ? `Bạn có ${formatQuantity(countPieces(lines))} thiết bị trong danh sách. Điều chỉnh số lượng rồi gọi điện hoặc gửi email cho OKS để nhận báo giá.`
          : "Chưa có sản phẩm trong danh sách. Bạn vẫn có thể gửi yêu cầu cho mã linh kiện khác."}
      </p>
      {!isStored && <p className="mt-2 text-14 text-danger">{TEMPORARY}</p>}
      {lines.length > 0 && (
        <ul ref={list} className="mt-[18px] border-t">
          {lines.map((line, i) => (
            <Line key={line.variantId} line={line} onRemove={() => remove(line.variantId, i)} />
          ))}
        </ul>
      )}
      <ContactPanel lead="Gửi yêu cầu báo giá" />
    </>
  );
}

function Line({ line, onRemove }: { line: BasketLine; onRemove: () => void }) {
  const { variantId, slug, name, sku, image, quantity } = line;
  const attributes = { width: 64, height: 64, loading: "lazy" } as const;
  const place = "size-16 object-contain max-sm:size-[50px]";
  return (
    <li className="grid grid-cols-[64px_minmax(0,1fr)_auto] items-center gap-[13px] border-b py-3 max-sm:grid-cols-[52px_minmax(0,1fr)_auto] max-sm:gap-2">
      {image ? (
        <Picture className={place} picture={image} sizes="64px" alt="" {...attributes} />
      ) : (
        <img className={`${place} opacity-60`} src="/assets/logo.jpg" alt="" {...attributes} />
      )}
      <div className="text-13 text-muted">
        <Link
          className="block text-14 font-bold wrap-anywhere text-ink hover:text-brand"
          href={`/${slug}`}
          prefetch={false}
          onNavigate={closeOverlay}
        >
          {name}
        </Link>
        {sku && <span className="block wrap-anywhere">{sku}</span>}
        <Button
          variant="bare"
          className="mt-[5px] text-12 text-danger hover:underline"
          data-remove
          // The focus moves on to the next of these buttons, so a held key would remove line after line.
          onKeyDown={(event) => {
            if (event.repeat) event.preventDefault();
          }}
          onClick={onRemove}
        >
          Bỏ sản phẩm<span className="sr-only"> {name}</span>
        </Button>
      </div>
      <QuantityInput
        label={`số lượng của ${name}`}
        size="row"
        value={quantity}
        onChange={(wanted) => setQuantity(variantId, wanted)}
      />
    </li>
  );
}
