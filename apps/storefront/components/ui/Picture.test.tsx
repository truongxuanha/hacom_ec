// @vitest-environment jsdom
import { renderToStaticMarkup } from "react-dom/server";
import { expect, it } from "vitest";
import { Picture } from "./Picture";

const SOURCE = "https://old.example/a.jpg";
const JPEG = "https://pictures.example/i/abc/1000.jpg";
const variant = (width: number) => ({ url: `https://pictures.example/i/abc/${width}.avif`, width });

function render(picture: Parameters<typeof Picture>[0]["picture"]) {
  document.body.innerHTML = renderToStaticMarkup(
    <Picture
      picture={picture}
      sizes="64px"
      className="size-full"
      alt="Mặt trước"
      width={1000}
      height={750}
      loading="lazy"
      fetchPriority="high"
    />,
  );
  const image = document.querySelector("img")!;
  expect(document.images).toHaveLength(1);
  // What is said about the picture is said about this element, whichever file the browser takes.
  expect(Object.fromEntries(image.getAttributeNames().map((name) => [name, image.getAttribute(name)]))).toEqual({
    class: "size-full",
    alt: "Mặt trước",
    width: "1000",
    height: "750",
    loading: "lazy",
    fetchpriority: "high",
    src: image.getAttribute("src"),
  });
  return image;
}

it("offers every size, and the JPEG to a browser that cannot read them", () => {
  const image = render({ url: SOURCE, variants: [variant(160), variant(1000)], fallbackUrl: JPEG });
  expect(image.getAttribute("src")).toBe(JPEG);
  const around = image.parentElement!;
  expect(around.tagName).toBe("PICTURE");
  expect(around.className).toBe("contents");
  expect(around.children).toHaveLength(2);
  const source = around.firstElementChild!;
  expect(source.outerHTML).toBe(
    '<source class="hidden" type="image/avif" srcset="https://pictures.example/i/abc/160.avif 160w, https://pictures.example/i/abc/1000.avif 1000w" sizes="64px">',
  );
  expect(document.body.innerHTML).not.toContain(SOURCE);
});

it("is a plain picture at its first address until it is processed", () => {
  const image = render({ url: SOURCE, variants: [], fallbackUrl: null });
  expect(image.getAttribute("src")).toBe(SOURCE);
  expect(image.parentElement).toBe(document.body);
});
