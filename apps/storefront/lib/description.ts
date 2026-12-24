/**
 * Makes the pictures in the HTML of a description load when they come near the screen. No quotes: a text in an
 * attribute may look like a tag, and a quote put into it would end the attribute.
 */
export function withLazyPictures(html: string): string {
  return html.replaceAll("<img ", "<img loading=lazy ");
}
