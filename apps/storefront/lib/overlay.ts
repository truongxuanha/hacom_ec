import { createSharedValue } from "./shared-value";

/** The dialogs that open from many places. They are in the layout (components/overlay/Overlays.tsx). */
type Overlay =
  | { name: "basket" }
  /** `topic` is what the visitor was looking at. */
  | { name: "contact"; topic: string | undefined };

const current = createSharedValue<Overlay | null>(null);

export const useOverlay = current.useValue;

export function openOverlay(overlay: Overlay): void {
  current.set(overlay);
}

export function closeOverlay(): void {
  current.set(null);
}
