// @vitest-environment jsdom
import { expect, it } from "vitest";
import { prepareDescription } from "./description";

const parse = (html: string) => new DOMParser().parseFromString(html, "text/html");
const table = (text: string) => `<table><tbody><tr><td colspan="2">${text}</td></tr></tbody></table>`;

it("loads the pictures of a description when they are needed", () => {
  expect(prepareDescription('<p>a<img src="https://a/1.jpg"></p><img src="https://a/2.jpg" alt="">')).toBe(
    '<p>a<img loading="lazy" src="https://a/1.jpg"></p><img loading="lazy" src="https://a/2.jpg" alt="">',
  );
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
