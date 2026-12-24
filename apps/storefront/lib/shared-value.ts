import { useSyncExternalStore } from "react";

/**
 * A value that components anywhere on the page share, as long as the page lasts. The server always renders the initial
 * one.
 */
export function createSharedValue<T>(initial: T) {
  let value = initial;
  const listeners = new Set<() => void>();

  function subscribe(listener: () => void): () => void {
    listeners.add(listener);
    return () => listeners.delete(listener);
  }

  return {
    useValue: (): T => useSyncExternalStore(subscribe, () => value, () => initial),
    set(next: T): void {
      value = next;
      listeners.forEach((listener) => listener());
    },
  };
}
