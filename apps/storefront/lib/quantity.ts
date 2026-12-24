/** The most of one product in a request. Not in lib/basket.ts, which a server component cannot import. */
export const MAX_QUANTITY = 9_999;

/** The nearest quantity that can be ordered; 1 for what is no number. */
export function normalizeQuantity(value: number): number {
  return Math.min(MAX_QUANTITY, Math.max(1, Math.trunc(value) || 1));
}

export function formatQuantity(quantity: number): string {
  return quantity.toLocaleString("vi-VN");
}
