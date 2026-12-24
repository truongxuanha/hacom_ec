"use client";

import { useState } from "react";
import { Button } from "@/components/ui/Button";
import { Picture } from "@/components/ui/Picture";
import type { Product } from "@/lib/api";
import { smallPicture } from "@/lib/picture";
import { ImageZoom } from "./ImageZoom";

/** The main picture and, below it, small ones to choose it from. `images` has one at least. */
export function Gallery({ name, images }: { name: string; images: Product["media"] }) {
  const [chosen, setChosen] = useState(0);
  // A link to the page that is shown keeps the choice, and may bring fewer pictures.
  const index = chosen < images.length ? chosen : 0;
  return (
    <div className="flex min-w-0 flex-col gap-2.5">
      <ImageZoom name={name} images={images} index={index} onChange={setChosen} />
      {images.length > 1 && (
        <ul
          className="flex gap-2 overflow-x-auto overscroll-x-contain [scrollbar-width:thin]"
          aria-label="Các ảnh của sản phẩm"
        >
          {images.map((image, i) => (
            <li key={i} className="flex-none">
              <Button
                variant="bare"
                // Besides the colour, a bar marks the chosen one.
                className="relative block size-16 overflow-hidden rounded-control border border-picture-line bg-picture p-1.5 transition-colors duration-200 after:absolute after:inset-x-0 after:bottom-0 after:h-1 after:bg-brand after:opacity-0 hover:border-brand focus-visible:-outline-offset-3 aria-current:border-brand aria-current:after:opacity-100 max-sm:size-14"
                aria-label={`Ảnh ${i + 1}: ${image.alt ?? name}`}
                aria-current={i === index || undefined}
                onClick={() => setChosen(i)}
              >
                <Picture
                  className="size-full object-contain mix-blend-multiply"
                  picture={smallPicture(image)}
                  sizes="64px"
                  alt=""
                  width={64}
                  height={64}
                  loading="lazy"
                />
              </Button>
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}
