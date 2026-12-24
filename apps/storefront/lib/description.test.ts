// @vitest-environment jsdom
import { expect, it } from "vitest";
import { withLazyPictures } from "./description";

it("loads the pictures of a description when they are needed", () => {
  expect(withLazyPictures('<p>a<img src="https://a/1.jpg"></p><img src="https://a/2.jpg" alt="">')).toBe(
    '<p>a<img loading=lazy src="https://a/1.jpg"></p><img loading=lazy src="https://a/2.jpg" alt="">',
  );
});

it("cannot end an attribute that has a tag in its text", () => {
  const html = withLazyPictures('<img src="https://a/1.jpg" alt="<img src=x onerror=alert(1)>">');
  const document = new DOMParser().parseFromString(html, "text/html");
  expect(document.images).toHaveLength(1);
  expect(document.images[0]!.getAttributeNames().sort()).toEqual(["alt", "loading", "src"]);
});
