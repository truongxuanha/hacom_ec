import { describe, expect, it } from "vitest";
import { cardSizes, largeSizes, listCardSizes, mainSizes, smallPicture } from "./picture";

const variants = (...widths: number[]) => widths.map((width) => ({ url: `https://pictures.example/i/abc/${width}.avif`, width }));
const picture = (width: number | null, height: number | null, ...widths: number[]) => ({
  url: "https://old.example/a.jpg",
  variants: variants(...widths),
  fallbackUrl: "https://pictures.example/i/abc/1200.jpg",
  width,
  height,
});
const square = picture(1000, 1000, 160, 320, 480, 640, 960, 1000);
const wide = picture(1280, 500, 160, 320, 480, 640, 960, 1280);
const tall = picture(600, 900, 160, 320, 480, 600);
const small = picture(300, 300, 160, 300);
const unknown = picture(null, null, 160, 320, 480, 640, 960, 1280);

describe("the main picture", () => {
  it.each([
    [
      "a square one is limited by the frame on a tablet and by the height elsewhere",
      square,
      "(max-width: 640px) 218px, (max-width: 900px) calc(46vw - 91px), " +
        "(max-width: 1119px) calc(41vw - 129px), (max-width: 1423px) 330px, 330px",
    ],
    [
      "a wide one is as wide as its frame",
      wide,
      "(max-width: 640px) calc(100vw - 100px), (max-width: 900px) calc(46vw - 91px), " +
        "(max-width: 1423px) calc(41vw - 129px), 442px",
    ],
    [
      "a tall one is limited by the height nearly everywhere",
      tall,
      "(max-width: 640px) 145px, (max-width: 676px) calc(46vw - 91px), (max-width: 900px) 220px, " +
        "(max-width: 1423px) 220px, 220px",
    ],
    [
      "one without known size may be as wide as its frame",
      unknown,
      "(max-width: 640px) calc(100vw - 100px), (max-width: 900px) calc(46vw - 91px), " +
        "(max-width: 1423px) calc(41vw - 129px), 442px",
    ],
  ])("%s", (_, it, sizes) => {
    expect(mainSizes(it)).toBe(sizes);
  });
});

describe("the large picture", () => {
  // It is drawn as large as `sizes` says, unless something limits it: more than its own width would enlarge it.
  it.each([
    ["square", square, "(max-width: 968px) and (orientation: portrait) calc(100vw - 92px), (max-height: 1347px) 65vh, 876px"],
    ["wide", wide, "(max-width: 968px) and (orientation: portrait) calc(100vw - 92px), (max-height: 526px) 167vh, 876px"],
    ["tall", tall, "(max-width: 692px) and (orientation: portrait) calc(100vw - 92px), (max-height: 1384px) 44vh, 600px"],
    ["small", small, "(max-width: 392px) and (orientation: portrait) calc(100vw - 92px), (max-height: 461px) 65vh, 300px"],
    ["of unknown size", unknown, "(max-width: 968px) and (orientation: portrait) calc(100vw - 92px), 876px"],
  ])("%s", (_, it, sizes) => {
    expect(largeSizes(it)).toBe(sizes);
  });
});

it("the picture of a card is limited by the height, or by the width of the card", () => {
  expect([square, wide, tall, unknown].map(cardSizes)).toEqual(["110px", "200px", "73px", "200px"]);
});

describe("the picture of a card in a list", () => {
  it.each([
    ["square", square, "(max-width: 640px) 100px, (max-width: 1000px) 102px, (max-width: 1423px) 110px, 110px"],
    [
      "wide",
      wide,
      "(max-width: 594px) calc(50vw - 41px), (max-width: 640px) 256px, (max-width: 924px) calc(50vw - 201px), " +
        "(max-width: 1000px) 261px, (max-width: 1387px) calc(33.3vw - 180px), (max-width: 1423px) 282px, 282px",
    ],
  ])("%s", (_, it, sizes) => {
    expect(listCardSizes(it)).toBe(sizes);
  });
});

describe("the small picture", () => {
  it("has the sizes up to 320 px and nothing that is not needed to show it", () => {
    expect(smallPicture({ ...square, alt: "x" } as typeof square)).toEqual({
      url: square.url,
      variants: variants(160, 320),
      fallbackUrl: square.fallbackUrl,
    });
    expect(smallPicture(small).variants).toEqual(variants(160, 300));
  });

  it("of one that is not processed is the same", () => {
    const source = { url: "https://old.example/a.jpg", variants: [], fallbackUrl: null };
    expect(smallPicture(source)).toEqual(source);
  });
});
