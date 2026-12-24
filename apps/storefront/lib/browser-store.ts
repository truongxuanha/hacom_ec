import { useSyncExternalStore } from "react";

/** The most items of one list. */
export const MAX_ITEMS = 200;

export interface BrowserStore<T> {
  /** The items, and a new render when they change here or in another tab. Always empty on the server. */
  useItems(): readonly T[];
  /**
   * Replaces the items by what the function makes of the current ones. The same list back means no change, and so does
   * one of more than MAX_ITEMS.
   */
  update(change: (items: readonly T[]) => readonly T[]): void;
}

interface Options<T> {
  /** Name in localStorage. */
  key: string;
  /** To be raised when the fields of an item change: what older code stored is then dropped. */
  version: number;
  /** An item made of a stored value, or null when the value is broken. Anyone can edit localStorage. */
  parse(value: unknown): T | null;
  /** Tells items apart: a list never has two with one id. */
  idOf(item: T): string;
}

/**
 * A list kept in localStorage and shared by all components and tabs. Where the browser refuses to store it (blocked or
 * full), it lasts as long as the page.
 */
export function createBrowserStore<T>({ key, version, parse, idOf }: Options<T>): BrowserStore<T> {
  // One list for every render without items: useSyncExternalStore compares by identity.
  const empty: readonly T[] = [];
  let items = empty;
  /** The stored text that `items` was made of; undefined before the first look. */
  let text: string | null | undefined;
  const listeners = new Set<() => void>();

  /** Takes over what is stored, unless that is what we have seen last. */
  function refresh(): void {
    let stored: string | null;
    try {
      stored = localStorage.getItem(key);
    } catch {
      return;
    }
    if (stored === text) return;
    text = stored;
    items = stored === null ? empty : parseItems(stored);
  }

  function parseItems(stored: string): readonly T[] {
    let content: { version?: unknown; items?: unknown } | null;
    try {
      content = JSON.parse(stored) as typeof content;
    } catch {
      return empty;
    }
    if (content?.version !== version || !Array.isArray(content.items)) return empty;
    const byId = new Map<string, T>();
    for (const value of content.items) {
      if (byId.size === MAX_ITEMS) break;
      const item = parse(value);
      if (item !== null && !byId.has(idOf(item))) byId.set(idOf(item), item);
    }
    return [...byId.values()];
  }

  function notify(): void {
    listeners.forEach((listener) => listener());
  }

  function onStorage(event: StorageEvent): void {
    // The key is null when another tab cleared the whole storage.
    if (event.key !== key && event.key !== null) return;
    refresh();
    notify();
  }

  function onPageShow(event: PageTransitionEvent): void {
    // A page in the back/forward cache gets no storage events.
    if (!event.persisted) return;
    refresh();
    notify();
  }

  function subscribe(listener: () => void): () => void {
    if (listeners.size === 0) {
      window.addEventListener("storage", onStorage);
      window.addEventListener("pageshow", onPageShow);
      // Nobody listened until now. React compares the snapshot once more after subscribing.
      refresh();
    }
    listeners.add(listener);
    return () => {
      listeners.delete(listener);
      if (listeners.size > 0) return;
      window.removeEventListener("storage", onStorage);
      window.removeEventListener("pageshow", onPageShow);
    };
  }

  function getSnapshot(): readonly T[] {
    if (text === undefined) refresh();
    return items;
  }

  return {
    useItems: () => useSyncExternalStore(subscribe, getSnapshot, () => empty),
    update(change) {
      // Another tab may have written a moment ago, and its event is still on the way.
      refresh();
      const next = change(items);
      if (next === items || next.length > MAX_ITEMS) return;
      items = next;
      const newText = JSON.stringify({ version, items });
      try {
        localStorage.setItem(key, newText);
        text = newText;
      } catch {
        // `text` still names what is stored, so the next refresh keeps our items.
      }
      notify();
    },
  };
}
