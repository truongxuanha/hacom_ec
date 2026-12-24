/** A whole tag. A text in one of its attributes may contain "<" and ">". */
const TAG = /<(\/?)([a-z][a-z0-9]*)(?:"[^"]*"|'[^']*'|[^'">])*>/g;

/**
 * The HTML of a description, as the backend has cleaned it, with what the browser needs on top: pictures load when they
 * come near the screen, and each table is in a box that scrolls. The box has a name and takes the focus, because Safari
 * scrolls nothing with the keyboard otherwise. A table inside a table scrolls with the outer one.
 */
export function prepareDescription(html: string): string {
  let tables = 0;
  let depth = 0;
  return html.replace(TAG, (tag: string, slash: string, name: string) => {
    if (name === "img") return `<img loading="lazy"${tag.slice("<img".length)}`;
    if (name !== "table") return tag;
    if (slash === "") {
      return depth++ === 0 ? `<div role="group" aria-label="Bảng ${++tables}" tabindex="0">${tag}` : tag;
    }
    // One without a beginning ends nothing.
    return depth > 0 && --depth === 0 ? `${tag}</div>` : tag;
  });
}
