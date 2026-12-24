import type { Product } from "./api";

/** What it takes to show a picture. `url` is its first address, which a processed picture no longer needs. */
export type PictureSource = Pick<Product["media"][number], "url" | "variants" | "fallbackUrl">;

type SizedPicture = PictureSource & Pick<Product["media"][number], "width" | "height">;

const SMALL = 320;

/** The picture with the sizes for a small place only, for browser storage. */
export function smallPicture({ url, variants, fallbackUrl }: PictureSource): PictureSource {
  return {
    url,
    variants: variants.filter(({ width }) => width <= SMALL).map(({ url, width }) => ({ url, width })),
    fallbackUrl,
  };
}

/*
 * How wide a picture is drawn, for the attribute `sizes`. The frames limit the height, so it depends on the proportions.
 * No min(): a browser that does not know it there would take the width of the window.
 */

/** Width by height, or without limit where that is not known: the picture may then be as wide as its frame. */
const proportionsOf = ({ width, height }: SizedPicture) => (width && height ? width / height : Infinity);

/**
 * The frame of the main picture (`pictureFrame` in components/product/styles.ts) in windows of `from` to `until` px: it
 * is `share` % of the window less `less` px wide. Measured in a browser.
 */
const MAIN_FRAMES = [
  { from: 320, until: 640, height: 218, share: 100, less: 100 },
  { from: 641, until: 900, height: 330, share: 46, less: 91 },
  { from: 901, until: 1423, height: 330, share: 41, less: 129 },
];
/** In windows that are wider still, the page grows no more. */
const WIDEST_MAIN_FRAME = { height: 330, width: 442 };

export function mainSizes(picture: SizedPicture): string {
  const proportions = proportionsOf(picture);
  const sizes: string[] = [];
  for (const { from, until, height, share, less } of MAIN_FRAMES) {
    const width = Math.round(height * proportions);
    // Up to this window the frame is the narrower one.
    const turn = Math.min(until, Math.floor(((width + less) / share) * 100));
    if (turn >= from) sizes.push(`(max-width: ${turn}px) calc(${share}vw - ${less}px)`);
    if (turn < until) sizes.push(`(max-width: ${until}px) ${width}px`);
  }
  const { height, width } = WIDEST_MAIN_FRAME;
  return [...sizes, `${Math.min(width, Math.round(height * proportions))}px`].join(", ");
}

/**
 * In its dialog a picture is drawn in its own width, which `sizes` also decides, or as large as there is room. So this
 * may be too wide, which the room then limits, but never too narrow.
 */
export function largeSizes(picture: SizedPicture): string {
  const width = Math.min(picture.variants.at(-1)?.width ?? Infinity, 876);
  const sizes = [`(max-width: ${width + 92}px) and (orientation: portrait) calc(100vw - 92px)`];
  const proportions = proportionsOf(picture);
  if (proportions < Infinity) {
    sizes.push(`(max-height: ${Math.floor(width / proportions / 0.65)}px) ${Math.ceil(65 * proportions)}vh`);
  }
  return [...sizes, `${width}px`].join(", ");
}

/**
 * The picture of a card is 110 px high at most. The room beside it is 107 to 205 px wide, and up to 268 px in windows of
 * 500 to 640 px, which are rare: a very wide picture is a little less sharp there.
 */
export function cardSizes(picture: SizedPicture): string {
  return `${Math.min(200, Math.round(110 * proportionsOf(picture)))}px`;
}
