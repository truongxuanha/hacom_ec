import { Icon } from "@/components/Icon";
import { Button } from "@/components/ui/Button";

/** Will copy the text (Task 10). */
export function CopySku({ sku }: { sku: string }) {
  return (
    <Button
      variant="bare"
      className="flex items-center gap-[5px] py-[3px] text-12 font-[650] text-brand hover:underline"
      data-sku={sku}
    >
      <Icon name="file" className="size-3.5" /> Sao chép
    </Button>
  );
}
