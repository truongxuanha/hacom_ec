import { outlineButton, primaryButton } from "@/components/button-styles";
import { Icon } from "@/components/Icon";
import type { ProductReference } from "@/lib/product-reference";
import { MAX_QUANTITY } from "@/lib/quantity";
import { SaveButton } from "./SaveButton";

const step = "h-[38px] w-[34px] bg-[#f6f9fb] text-[19px] font-[650] text-[#486b80] hover:bg-[#e8f4fa] focus-visible:-outline-offset-3";
const action = "min-h-[46px]! px-[9px]! py-2.5! leading-[1.3] whitespace-normal! max-sm:text-13";

/** Quantity and the ways to ask for a quotation. The buttons will work with Task 10. */
export function PurchasePanel({ product }: { product: ProductReference }) {
  return (
    <>
      <div className="mb-[18px] flex items-center gap-4 text-14 font-[650]">
        <label htmlFor="so-luong">Số lượng</label>
        <div className="flex items-center overflow-hidden rounded-[6px] border border-[#cbdce5]">
          <button className={step} type="button" aria-label="Giảm số lượng">
            −
          </button>
          <input
            id="so-luong"
            className="w-[55px] [appearance:textfield] text-center text-[#28465c] -outline-offset-2! [&::-webkit-inner-spin-button]:appearance-none [&::-webkit-outer-spin-button]:appearance-none"
            type="number"
            min={1}
            max={MAX_QUANTITY}
            defaultValue={1}
          />
          <button className={step} type="button" aria-label="Tăng số lượng">
            +
          </button>
        </div>
      </div>
      <div className="mb-[19px] grid grid-cols-[minmax(0,1.12fr)_minmax(0,1fr)_46px] gap-[9px] max-xl:grid-cols-[minmax(0,1fr)_minmax(0,1fr)_43px] max-md:grid-cols-[minmax(0,1fr)_43px]">
        <button className={`${primaryButton} ${action}`} type="button">
          <Icon name="list" className="size-5" /> Yêu cầu báo giá
        </button>
        <button className={`${outlineButton} ${action} max-md:col-span-full max-md:row-start-2`} type="button">
          <Icon name="plus" className="size-5" /> Thêm vào danh sách
        </button>
        <SaveButton product={product} className={`${outlineButton} min-h-[46px]! p-0!`} iconClassName="size-5" />
      </div>
    </>
  );
}
