// @vitest-environment jsdom
import { describe, expect, it } from "vitest";
import { prepareDescription, textOf } from "./description";

const parse = (html: string) => new DOMParser().parseFromString(html, "text/html");
const table = (text: string) => `<table><tbody><tr><td colspan="2">${text}</td></tr></tbody></table>`;

it("loads the pictures of a description when they are needed", () => {
  expect(prepareDescription('<p>a<img src="https://a/1.jpg"></p><img src="https://a/2.jpg" alt="">')).toBe(
    '<p>a<img loading="lazy" src="https://a/1.jpg"></p><img loading="lazy" src="https://a/2.jpg" alt="">',
  );
});

it("says how wide a processed picture is drawn", () => {
  const source = (sizes: string) => `<source${sizes} type="image/avif" srcset="https://p/160.avif 160w, https://p/300.avif 300w">`;
  const picture = (sizes: string, loading: string) => `<p>a <picture>${source(sizes)}<img${loading} src="https://p/300.jpg" width="300" height="200"></picture></p>`;
  const sizes =
    "(max-width: 640px) calc(100vw - 60px), (max-width: 900px) calc(100vw - 98px), " +
    "(max-width: 1011px) calc(100vw - 418px), (max-width: 1423px) calc(68.2vw - 96px), 864px";
  expect(prepareDescription(picture("", ""))).toBe(picture(` sizes="${sizes}"`, ' loading="lazy"'));
});

it("puts each table into a box that takes the focus and has a name", () => {
  const { body } = parse(prepareDescription(`<p>a</p>${table("one")}<ul><li>${table("two")}</li></ul><p>b</p>`));
  const tables = [...body.querySelectorAll("table")];
  expect(tables.map(({ textContent }) => textContent)).toEqual(["one", "two"]);
  const boxes = tables.map(({ parentElement }) => parentElement!);
  expect(boxes.map((box) => box.getAttribute("role"))).toEqual(["group", "group"]);
  expect(boxes.map((box) => box.getAttribute("aria-label"))).toEqual(["Bảng 1", "Bảng 2"]);
  expect(boxes.map((box) => box.tabIndex)).toEqual([0, 0]);
  expect(boxes.map((box) => box.childNodes.length)).toEqual([1, 1]);
  expect([...body.children].map(({ tagName }) => tagName)).toEqual(["P", "DIV", "UL", "P"]);
});

it("leaves a table inside a table to the box around both", () => {
  const nested = table(`before ${table("inner")}${table("inner")} after`);
  const { body } = parse(prepareDescription(`${nested}<p>b</p>${table("next")}`));
  expect(body.querySelectorAll("table")).toHaveLength(4);
  expect([...body.querySelectorAll("div")].map((box) => box.getAttribute("aria-label"))).toEqual(["Bảng 1", "Bảng 2"]);
  expect([...body.children].map(({ tagName }) => tagName)).toEqual(["DIV", "P", "DIV"]);
});

it("changes nothing else", () => {
  const html = '<h2>1 &lt; 2 &lt;table&gt;</h2><p><a href="https://a/?b=1&amp;c=2">x</a><br>H<sub>2</sub>O</p>';
  expect(prepareDescription(html)).toBe(html);
  expect(prepareDescription("a</table>b")).toBe("a</table>b");
  expect(prepareDescription("")).toBe("");
});

it.each([
  '<img src="https://a/1.jpg" alt="<img src=x onerror=alert(1)>">',
  '<img src="https://a/1.jpg" alt="<table>">',
  "<img src='https://a/1.jpg' alt='\"</table>'>",
  '<a href="https://a/<table><img src=x>">x</a>',
])("takes no text in an attribute for a tag: %s", (html) => {
  const { body } = parse(prepareDescription(`${html}${table("t")}`));
  expect(body.querySelectorAll("div, table")).toHaveLength(2);
  expect(body.querySelectorAll("img, a")).toHaveLength(1);
  const element = body.firstElementChild!;
  element.removeAttribute("loading");
  expect(element.isEqualNode(parse(html).body.firstElementChild)).toBe(true);
});

describe("the text of a description", () => {
  it.each([
    ["blocks are words apart", "<h2>Giới thiệu</h2><p>Dòng một<br>dòng hai</p><ul><li>A</li><li>B</li></ul>", "Giới thiệu Dòng một dòng hai A B"],
    ["so are the cells of a table", "<table><tbody><tr><th>Điện áp</th><td>220 V</td></tr></tbody></table>", "Điện áp 220 V"],
    ["inline elements are not", "<p>10<sup>-3</sup>, H<sub>2</sub>O, <strong>đ</strong>ậm</p>", "10-3, H2O, đậm"],
    ["characters are written out, once", "<p>A&nbsp;&amp; B &lt; C &gt; D, &amp;lt;</p>", "A & B < C > D, &lt;"],
    ["white space is one space", "<p> A\n\n  B </p>\n", "A B"],
    ["an attribute is no text", '<p>A<img src="https://cdn.example/a.jpg" alt="x > y">B</p>', "A B"],
    ["nor is a processed picture", '<p>A<picture><source type="image/avif" srcset="https://p/1.avif 1w"><img src="https://p/1.jpg"></picture></p>', "A"],
    ["pictures alone have none", '<p><img src="https://cdn.example/a.jpg"></p>', ""],
  ])("%s", (_, html, text) => {
    expect(textOf(html)).toBe(text);
  });
});
