/** A whole tag. A text in one of its attributes may contain "<" and ">". */
const TAG = /<(\/?)([a-z][a-z0-9]*)(?:"[^"]*"|'[^']*'|[^'">])*>/g;

/** How wide a processed picture is drawn, unless it is smaller itself: about as wide as the column of the text. */
const PICTURE_SIZES = "(max-width: 767px) 92vw, 620px";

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
