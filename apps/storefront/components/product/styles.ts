/** The headings of the white boxes. */
export const panelTitle = "text-21 tracking-[-0.02em] text-heading max-sm:text-[19px]";

/** The frame of the product's picture, or of what stands in for it, and the height of what is inside. */
export const pictureFrame =
  "relative flex max-h-[500px] min-h-[365px] w-full items-center justify-center overflow-hidden rounded-[10px] border border-picture-line bg-picture p-10 max-md:min-h-[325px] max-md:p-[22px] max-sm:h-[265px] max-sm:min-h-0";
export const pictureHeight = "h-[330px] max-sm:h-[218px]";

/** Ids that the links above the description lead to. */
export const SECTIONS = {
  description: "mo-ta",
  specifications: "thong-so",
  documents: "tai-lieu",
  related: "san-pham-lien-quan",
} as const;
