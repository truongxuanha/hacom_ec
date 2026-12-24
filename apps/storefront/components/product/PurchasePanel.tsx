"use client";

import { useState } from "react";
import { Icon } from "@/components/Icon";
import { Button } from "@/components/ui/Button";
import { QuantityInput } from "@/components/ui/QuantityInput";
import type { ProductReference } from "@/lib/product-reference";
import { SaveButton } from "./SaveButton";

/** Quantity and the ways to ask for a quotation. The buttons below the quantity will work with Task 10. */
export function PurchasePanel({ product }: { product: ProductReference }) {
  const [quantity, setQuantity] = useState(1);
  return (
    <>
      <div className="mb-[18px] flex items-center gap-4 text-14 font-[650]">
        <label htmlFor="so-luong">Số lượng</label>
        <QuantityInput id="so-luong" label="số lượng" size="page" value={quantity} onChange={setQuantity} />
      </div>
      <div className="mb-[19px] grid grid-cols-[minmax(0,1.12fr)_minmax(0,1fr)_46px] gap-[9px] max-xl:grid-cols-[minmax(0,1fr)_minmax(0,1fr)_43px] max-md:grid-cols-[minmax(0,1fr)_43px]">
        <Button variant="primary" size="column">
          <Icon name="list" className="size-5" /> Yêu cầu báo giá
        </Button>
        <Button variant="outline" size="column" className="max-md:col-span-full max-md:row-start-2">
          <Icon name="plus" className="size-5" /> Thêm vào danh sách
        </Button>
        <SaveButton product={product} variant="outline" />
      </div>
    </>
  );
}
