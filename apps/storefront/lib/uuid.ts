const FORMAT = /^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$/;

/** Whether the text is an id as the backend writes it, in lower case. */
export function isUuid(text: string): boolean {
  return FORMAT.test(text);
}
