import type { ComponentProps } from "react";
import type { PictureSource } from "@/lib/picture";

interface Props extends Omit<ComponentProps<"img">, "src" | "srcSet" | "sizes"> {
  picture: PictureSource;
  /** How wide it is drawn, for the browser to choose a file by: see lib/picture.ts. */
  sizes: string;
}

/** A picture of the API. The browser takes the file that fits, or the first address while there are no others. */
export function Picture({ picture: { url, variants, fallbackUrl }, sizes, alt, ...props }: Props) {
  const image = <img alt={alt} {...props} src={fallbackUrl ?? url} />;
  if (variants.length === 0) return image;
  return (
    // Only the picture itself has a place in the layout. `source` would be an empty cell of a grid.
    <picture className="contents">
      <source
        className="hidden"
        type="image/avif"
        srcSet={variants.map(({ url, width }) => `${url} ${width}w`).join(", ")}
        sizes={sizes}
      />
      {image}
    </picture>
  );
}
