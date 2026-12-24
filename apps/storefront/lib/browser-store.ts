import { useSyncExternalStore } from "react";

/** The most items of one list. */
export const MAX_ITEMS = 200;

/**
 * What came of a change. `temporary`: the browser refused to store the list, which is lost with the page. `full`: nothing
 * changed, because the list would have more than MAX_ITEMS.
 */
export type Outcome = "stored" | "temporary" | "full";

export interface BrowserStore<T> {
  /** The items, and a new render when they change here or in another tab. Always empty on the server. */
  useItems(): readonly T[];
  /** Whether the items will be there on the next visit. */
  useIsStored(): boolean;
  /** Replaces the items by what the function makes of the current ones. The same list back means no change. */
  update(change: (items: readonly T[]) => readonly T[]): Outcome;
}

interface Options<T> {
  /** Name in localStorage. */
  key: string;
  /** To be raised when the fields of an item change. What older code stored is then dropped, unless there is `upgrade`. */
  version: number;
  /** Makes an item that older code stored, in `version`, into one for `parse`, which checks it afterwards. */
  upgrade?(value: unknown, version: number): unknown;
  /** An item made of a stored value, or null when the value is broken. Anyone can edit localStorage. */
  parse(value: unknown): T | null;
  /** Tells items apart: a list never has two with one id. */
  idOf(item: T): string;
  /** Another tab has stored a list in place of changes that the browser refused to store here. */
  onLost(): void;
}

/**
 * A list kept in localStorage and shared by all components and tabs. Where the browser refuses to store it (blocked or
 * full), it lasts as long as the page.
 */
export function createBrowserStore<T>({ key, version, upgrade, parse, idOf, onLost }: Options<T>): BrowserStore<T> {
  // One list for every render without items: useSyncExternalStore compares by identity.
  const empty: readonly T[] = [];
  let items = empty;
  /** The stored text that `items` was made of; undefined before the first look. */
  let text: string | null | undefined;
  /** Whether code of this version wrote `text`. Tabs with older code read an empty list there. */
  let isOurs = false;
  let isStored = true;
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
    const before = items;
    const mayHaveBeenUnseen = isOurs || !isStored;
    const content = stored === null ? null : parseContent(stored);
    isOurs = content?.version === version;
    items = content?.items ?? empty;
    if (content !== null && !isOurs && mayHaveBeenUnseen && before.length > 0) {
      // A tab with older code has begun a new list, because it could not read this one. When this tab could not store its
      // list, the other one may have read what is stored, and something removed there comes back: the safer error.
      write(unique([...before, ...items]));
      return;
    }
    if (!isStored && JSON.stringify(items) !== JSON.stringify(before)) onLost();
    isStored = true;
  }

  /** Null when there is nothing that this code can read. */
  function parseContent(stored: string): { version: number; items: readonly T[] } | null {
    let content: { version?: unknown; items?: unknown } | null;
    try {
      content = JSON.parse(stored) as typeof content;
    } catch {
      return null;
    }
    const from = content?.version;
    if (typeof from !== "number" || !Array.isArray(content?.items)) return null;
    const values: unknown[] = content.items;
    if (from === version) return { version, items: unique(values.map(parse)) };
    if (upgrade === undefined || !Number.isInteger(from) || from < 1 || from > version) return null;
    return { version: from, items: unique(values.map((value) => parse(upgrade(value, from)))) };
  }

  /** The first MAX_ITEMS of those that are there, and of two with one id the first. */
  function unique(candidates: readonly (T | null)[]): readonly T[] {
    const byId = new Map<string, T>();
    for (const item of candidates) {
      if (byId.size === MAX_ITEMS) break;
      if (item !== null && !byId.has(idOf(item))) byId.set(idOf(item), item);
    }
    return [...byId.values()];
  }

  /** Takes over the items, and stores them if the browser lets it. */
  function write(next: readonly T[]): void {
    items = next;
    const newText = JSON.stringify({ version, items });
    try {
      localStorage.setItem(key, newText);
      text = newText;
      isOurs = true;
      isStored = true;
    } catch {
      // `text` still names what is stored, so the next refresh keeps our items.
      isStored = false;
    }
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

  function outcome(): Outcome {
    return isStored ? "stored" : "temporary";
  }

  return {
    useItems: () => useSyncExternalStore(subscribe, getSnapshot, () => empty),
    useIsStored: () => useSyncExternalStore(subscribe, () => isStored, () => true),
    update(change) {
      // Another tab may have written a moment ago, and its event is still on the way.
      refresh();
      const next = change(items);
      if (next.length > MAX_ITEMS) return "full";
      if (next === items) return outcome();
      write(next);
      notify();
      return outcome();
    },
  };
}
