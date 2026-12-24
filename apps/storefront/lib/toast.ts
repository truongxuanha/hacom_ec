import { createSharedValue } from "./shared-value";

interface Message {
  /** Tells a message from the same one before it. */
  id: number;
  text: string;
}

const current = createSharedValue<Message | null>(null);
let lastId = 0;
let timer: ReturnType<typeof setTimeout> | undefined;

export const useToast = current.useValue;

/** Tells the visitor what came of a click. The message takes the place of the one before, and goes by itself. */
export function notify(text: string): void {
  clearTimeout(timer);
  current.set({ id: ++lastId, text });
  timer = setTimeout(() => current.set(null), 4000 + 50 * text.length);
}
