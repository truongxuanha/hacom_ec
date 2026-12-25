import type { CacheHandler, CacheHandlerContext, CacheHandlerValue } from "next/dist/server/lib/incremental-cache";

/*
 * Where Next.js keeps pages and answers of the backend (`cacheHandler` in next.config.ts), in memory. Its own store
 * goes by the time an entry was finished. An entry made of data that was read before a change, but finished after its
 * tag expired, then counts as new for an hour. This one goes by the time the work on the entry began.
 *
 * Next.js loads this file itself, outside the bundle and without the path aliases: it may import types only, and what
 * it remembers is on `globalThis`, because the bundle has a copy of this module of its own.
 */

type Get = CacheHandler["get"];
type Set_ = CacheHandler["set"];

interface Entry extends CacheHandlerValue {
  /** When the work on it began; tags that expired since make it unusable. */
  began: number;
  tags: readonly string[];
  size: number;
}

/** Work on an entry that is not stored yet. */
interface Work {
  began: number;
  /** Tags of the old page that visitors get until the new one is there. None when they wait for it. */
  replaces: readonly string[];
  /**
   * Whether it has asked for data. An old page that nothing asks data for was sent as a prefetch: Next.js does not
   * refresh it then, and does not tell us.
   */
  isRunning: boolean;
  /** Address of the answer; none for a page. */
  url: string | undefined;
  /** Requests for the answer that go by this record. */
  readers: number;
  ended: Promise<void>;
  end(): void;
}

interface State {
  /** The least recently used first. */
  entries: Map<string, Entry>;
  size: number;
  work: Map<string, Work>;
  /** Tag → when it expired last. As many as there are slugs, products and categories that changed. */
  expired: Map<string, number>;
  listeners: Set<{ tags: readonly string[]; onExpire: () => void }>;
}

/** No page takes that long: it makes a few requests of 5 seconds at most, one after another. */
const LONGEST_WORK_MS = 60_000;
/** A refresh asks for data long before that. */
const LONGEST_START_MS = 250;
/** The backend waits 10 seconds for the answer to its tags. */
const LONGEST_WAIT_MS = 8_000;

const holder = globalThis as { [key: symbol]: State | undefined };
const state = (holder[Symbol.for("oks.page-cache")] ??= {
  entries: new Map(),
  size: 0,
  work: new Map(),
  expired: new Map(),
  listeners: new Set(),
});

/** The clock of Next.js, which computes the age of an entry with it. */
const now = () => performance.timeOrigin + performance.now();

/**
 * Makes everything with one of the tags unusable, at once. Then waits for pages that are being refreshed: until that
 * has ended, Next.js answers with the old page whatever happened to its tags.
 *
 * One case is left: a request that joins a rendering that visitors wait for (of a page that is not cached, or no longer
 * since an earlier expiry) gets what that has read so far, perhaps from before the change. It is not used for the
 * request after that.
 *
 * @returns false when a refresh takes too long, and the old page may still be shown
 */
export async function expireTags(tags: readonly string[]): Promise<boolean> {
  const time = now();
  for (const tag of tags) state.expired.set(tag, time);
  const isMeant = (others: readonly string[]) => others.some((tag) => tags.includes(tag));

  for (const listener of [...state.listeners]) {
    if (isMeant(listener.tags)) listener.onExpire();
  }

  const affected = [...state.work.values()].filter(
    (work) => isMeant(work.replaces) && time - work.began < LONGEST_WORK_MS,
  );
  if (affected.some((work) => !work.isRunning && time - work.began < LONGEST_START_MS)) {
    await new Promise((resolve) => setTimeout(resolve, LONGEST_START_MS));
  }
  const refreshes = affected.filter((work) => work.isRunning);
  if (refreshes.length === 0) return true;
  let timer: NodeJS.Timeout | undefined;
  const isDone = await Promise.race([
    Promise.all(refreshes.map((work) => work.ended)).then(() => true),
    new Promise<false>((resolve) => (timer = setTimeout(resolve, LONGEST_WAIT_MS, false))),
  ]);
  clearTimeout(timer);
  // Next.js forgets the refresh a few steps after it stored the page.
  await new Promise((resolve) => setImmediate(resolve));
  return isDone;
}

/** Calls the function each time one of the tags expires, until the returned function is called. */
export function onExpire(tags: readonly string[], callback: () => void): () => void {
  const listener = { tags, onExpire: callback };
  state.listeners.add(listener);
  return () => void state.listeners.delete(listener);
}

/**
 * For a request whose answer Next.js does not store, which it does not tell us: without this, the record of each
 * unknown slug would stay. Another page that reads the address at the same time keeps the start they share. The page
 * of the slug has a record of its own, so one that was begun before the slug became a product stays unusable.
 */
export function endAnswer(url: string): void {
  for (const [key, work] of state.work) {
    if (work.url === url && --work.readers === 0) state.work.delete(key);
  }
}

function isExpired(tags: readonly string[], began: number): boolean {
  return tags.some((tag) => (state.expired.get(tag) ?? -Infinity) >= began);
}

function remove(key: string): void {
  state.size -= state.entries.get(key)?.size ?? 0;
  state.entries.delete(key);
}

function begin(key: string, replaces: readonly string[], url?: string): void {
  const time = now();
  if (state.work.size >= 1000) {
    // Work that failed is never stored and would stay here.
    for (const [other, { began }] of state.work) if (time - began > LONGEST_WORK_MS) state.work.delete(other);
  }
  let end = () => {};
  const ended = new Promise<void>((resolve) => (end = resolve));
  state.work.set(key, { began: time, replaces, isRunning: false, url, readers: 1, ended, end });
}

/**
 * Finds the refresh that a request for data belongs to. The tags of the data do not tell: pages share them. But Next.js
 * gives each page tags of its own, one of them with its path, and names them with every request made while it renders
 * the page. The old page has them all only when it is the same one.
 */
function markRunning(tagsOfPage: readonly string[]): void {
  if (tagsOfPage.length === 0) return;
  for (const work of state.work.values()) {
    if (work.replaces.length > 0 && !work.isRunning) {
      work.isRunning = tagsOfPage.every((tag) => work.replaces.includes(tag));
    }
  }
}

export default class PageCache implements CacheHandler {
  private readonly maxSize: number;

  constructor(context: CacheHandlerContext) {
    this.maxSize = context.maxMemoryCacheSize ?? 0;
  }

  async get(key: Parameters<Get>[0], context: Parameters<Get>[1]): ReturnType<Get> {
    const isAnswer = context.kind === "FETCH";
    let entry = state.entries.get(key);
    if (entry && isExpired(isAnswer ? (context.tags ?? []) : entry.tags, entry.began)) {
      remove(key);
      entry = undefined;
    }
    if (entry) {
      state.entries.delete(key);
      state.entries.set(key, entry);
    }

    const lifetime = entry?.value?.kind === "FETCH" ? entry.value.revalidate : entry?.cacheControl?.revalidate;
    const isOld = entry !== undefined && typeof lifetime === "number" && entry.lastModified + lifetime * 1000 < now();
    if (isAnswer) {
      markRunning(context.softTags ?? []);
      // Two pages may read one address at a time. The earlier start is the safe one for both.
      const present = state.work.get(key);
      if (!entry || isOld) {
        if (present && now() - present.began < LONGEST_WORK_MS) present.readers++;
        else begin(key, [], context.fetchUrl);
      }
    } else if (!entry) {
      begin(key, []);
    } else if (isOld) {
      begin(key, entry.tags);
    }
    return entry ?? null;
  }

  async set(key: Parameters<Set_>[0], value: Parameters<Set_>[1], context: Parameters<Set_>[2]): Promise<void> {
    const work = state.work.get(key);
    state.work.delete(key);
    remove(key);
    const entry: Entry = {
      value,
      lastModified: now(),
      cacheControl: "cacheControl" in context ? context.cacheControl : undefined,
      // Without a known start, any tag that ever expired counts.
      began: work?.began ?? 0,
      tags: tagsOf(value),
      size: 2 * key.length + sizeOf(value),
    };
    if (entry.size <= this.maxSize && !isCopyOfProduct(key, entry.tags)) {
      state.entries.set(key, entry);
      state.size += entry.size;
      for (const oldest of state.entries.keys()) {
        if (state.size <= this.maxSize) break;
        remove(oldest);
      }
    }
    work?.end();
  }

  /** For `revalidateTag` of Next.js, which this application does not use: it does not wait for refreshes. */
  async revalidateTag(tags: string | string[]): Promise<void> {
    await expireTags([tags].flat());
  }

  resetRequestCache(): void {}
}

/**
 * A product with a page number in its address looks as it does without. Kept, there could be thousands of copies of
 * each, which would push out other pages. They are made anew each time, from the answers that are kept.
 *
 * What has no product is kept once for each page number and order that somebody asks for: lists, but also the redirect
 * of a former slug, and "not found" for an unknown slug or beyond the last page. These would ask the backend each time.
 */
function isCopyOfProduct(key: string, tags: readonly string[]): boolean {
  return key.includes("/view/") && tags.some((tag) => tag.startsWith("product:"));
}

function tagsOf(value: Entry["value"]): readonly string[] {
  if (value?.kind === "FETCH") return value.tags ?? [];
  const header = value && "headers" in value ? value.headers?.["x-next-cache-tags"] : undefined;
  return typeof header === "string" ? header.split(",") : [];
}

/** Bytes in memory, roughly: a text with Vietnamese letters takes two for each character. */
function sizeOf(value: unknown): number {
  if (typeof value === "string") return 2 * value.length;
  if (ArrayBuffer.isView(value)) return value.byteLength;
  if (typeof value !== "object" || value === null) return 8;
  const parts = value instanceof Map ? [...value].flat() : Object.entries(value).flat();
  return parts.reduce<number>((sum, part) => sum + sizeOf(part), 64);
}
