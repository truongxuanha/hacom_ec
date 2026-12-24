import type { ReactNode } from "react";
import { Icon } from "@/components/Icon";

/** Will show the picture in full size (Task 10). */
export function ImageZoom({ name, className, children }: { name: string; className: string; children: ReactNode }) {
  return (
    <button
      className={`group cursor-zoom-in ${className}`}
      type="button"
      aria-label={`Xem ảnh lớn: ${name}`}
      data-frame
    >
      {children}
      <span className="absolute right-[13px] bottom-[13px] flex items-center gap-[5px] rounded-control border border-[#dce7ec] bg-white px-[9px] py-1.5 text-12 text-[#526f81] shadow-[0_2px_10px_#153d5d0a]">
        <Icon name="search" className="size-3.5" /> Xem ảnh lớn
      </span>
    </button>
  );
}
