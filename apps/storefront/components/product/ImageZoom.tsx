"use client";

import { useState } from "react";
import { Icon } from "@/components/Icon";
import { Badge } from "@/components/ui/Badge";
import { Button } from "@/components/ui/Button";
import { Dialog } from "@/components/ui/Dialog";
import { IconButton } from "@/components/ui/IconButton";
import { Picture } from "@/components/ui/Picture";
import type { Product } from "@/lib/api";
import { largeSizes, mainSizes } from "@/lib/picture";
import { pictureFrame, pictureHeight } from "./styles";

interface Props {
  name: string;
  images: Product["media"];
  /** The picture that is shown. */
  index: number;
  onChange: (index: number) => void;
}

/** A picture in its frame, which opens it in full size. */
export function ImageZoom({ name, images, index, onChange }: Props) {
  const [isOpen, setIsOpen] = useState(false);
  const image = images[index]!;
  const alt = image.alt ?? name;
  const attributes = {
    picture: image,
    width: image.width ?? undefined,
    height: image.height ?? undefined,
  };
  const hasMore = images.length > 1;
  const step = (change: number) => onChange((index + change + images.length) % images.length);
  return (
    <>
      <Button
        variant="bare"
        className={`group flex-1 cursor-zoom-in max-sm:flex-none ${pictureFrame}`}
        aria-label={`Xem ảnh lớn: ${alt}`}
        aria-haspopup="dialog"
        data-frame
        onClick={() => setIsOpen(true)}
      >
        <Picture
          className={`${pictureHeight} w-full object-contain mix-blend-multiply transition-transform duration-280 group-hover:scale-[1.025]`}
          {...attributes}
          sizes={mainSizes(image)}
          alt={alt}
          fetchPriority="high"
        />
        <Badge variant="picture" className="absolute right-[13px] bottom-[13px]">
          <Icon name="search" className="size-3.5" /> Xem ảnh lớn
        </Badge>
      </Button>
      <Dialog title={name} size="picture" open={isOpen} onClose={() => setIsOpen(false)}>
        {isOpen && (
          <>
            {/* As high for each picture: the buttons below keep their place. */}
            <div
              className={`flex items-center justify-center rounded-[8px] bg-picture-large p-4 ${hasMore ? "h-[min(65dvh,90vw)]" : ""}`}
            >
              <Picture
                className={`w-auto object-contain ${hasMore ? "max-h-full" : "max-h-[65dvh]"}`}
                {...attributes}
                sizes={largeSizes(image)}
                alt={alt}
              />
            </div>
            {hasMore && (
              <div className="mt-3 flex items-center justify-center gap-4 text-14 text-muted">
                <IconButton variant="soft" icon="back" label="Ảnh trước" onClick={() => step(-1)} />
                <span aria-live="polite">
                  Ảnh {index + 1} / {images.length}
                </span>
                <IconButton variant="soft" icon="chevron" label="Ảnh sau" onClick={() => step(1)} />
              </div>
            )}
          </>
        )}
      </Dialog>
    </>
  );
}
