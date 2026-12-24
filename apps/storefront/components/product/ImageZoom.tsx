import type { ReactNode } from "react";
import { Icon } from "@/components/Icon";
import { Badge } from "@/components/ui/Badge";
import { Button } from "@/components/ui/Button";

/** Will show the picture in full size (Task 10). */
export function ImageZoom({ name, className, children }: { name: string; className: string; children: ReactNode }) {
  return (
    <Button
      variant="bare"
      className={`group cursor-zoom-in ${className}`}
      aria-label={`Xem ảnh lớn: ${name}`}
      data-frame
    >
      {children}
      <Badge variant="picture" className="absolute right-[13px] bottom-[13px]">
        <Icon name="search" className="size-3.5" /> Xem ảnh lớn
      </Badge>
    </Button>
  );
}
