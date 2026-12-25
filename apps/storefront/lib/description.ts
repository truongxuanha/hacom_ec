/** A whole tag. A text in one of its attributes may contain "<" and ">". */
const TAG = /<(\/?)([a-z][a-z0-9]*)(?:"[^"]*"|'[^']*'|[^'">])*>/g;

/**
 * The width of the column of the text (components/product/ProductView.tsx), measured in a browser. No picture is drawn
 * wider. One whose file is narrower than the column has no wider one to take. One that an editor has made narrower than its
 * file is fetched for the whole column all the same, and so in a larger size than it is drawn in.
 */
const PICTURE_SIZES =
  "(max-width: 640px) calc(100vw - 60px), (max-width: 900px) calc(100vw - 98px), " +
  "(max-width: 1011px) calc(100vw - 418px), (max-width: 1423px) calc(68.2vw - 96px), 864px";

/**
 * The HTML of a description, as the backend has cleaned it, with what the browser needs on top: pictures load when they
 * come near the screen, in the size that fits, and each table is in a box that scrolls. The box has a name and takes the
 * focus, because Safari scrolls nothing with the keyboard otherwise. A table inside a table scrolls with the outer one.
 */
export function prepareDescription(html: string): string {
  let tables = 0;
  let depth = 0;
  return html.replace(TAG, (tag: string, slash: string, name: string) => {
    if (name === "img") return `<img loading="lazy"${tag.slice("<img".length)}`;
    if (name === "source") return `<source sizes="${PICTURE_SIZES}"${tag.slice("<source".length)}`;
    if (name !== "table") return tag;
    if (slash === "") {
      return depth++ === 0 ? `<div role="group" aria-label="Bảng ${++tables}" tabindex="0">${tag}` : tag;
    }
    // One without a beginning ends nothing.
    return depth > 0 && --depth === 0 ? `${tag}</div>` : tag;
  });
}

/** Do not end a word. Every other element does: a paragraph, a cell, a line break. */
const INSIDE_WORDS = new Set(["a", "em", "strong", "sub", "sup"]);

/** All that the backend writes instead of a character in a text. */
const CHARACTERS: Record<string, string> = { "&nbsp;": " ", "&lt;": "<", "&gt;": ">", "&quot;": '"', "&amp;": "&" };

/** The words of a description, on one line. */
export function textOf(html: string): string {
  return html
    .replace(TAG, (_tag, _slash, name: string) => (INSIDE_WORDS.has(name) ? "" : " "))
    .replace(/&(?:nbsp|lt|gt|quot|amp);/g, (entity) => CHARACTERS[entity] ?? entity)
    .replace(/\s+/g, " ")
    .trim();
}
