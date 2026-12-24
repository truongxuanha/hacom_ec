"use client";

import { Icon } from "@/components/Icon";
import { Button } from "@/components/ui/Button";
import { notify } from "@/lib/toast";

export function CopySku({ sku }: { sku: string }) {
  async function copy(): Promise<void> {
    try {
      // Missing without https, and the browser may refuse it.
      await navigator.clipboard.writeText(sku);
      notify(`Đã sao chép mã ${sku}`);
    } catch {
      notify(`Trình duyệt không cho sao chép. Mã sản phẩm: ${sku}`);
    }
  }
  return (
    <Button
      variant="bare"
      className="flex items-center gap-[5px] py-[3px] text-12 font-[650] text-brand hover:underline"
      onClick={copy}
    >
      <Icon name="file" className="size-3.5" /> Sao chép
    </Button>
  );
}
