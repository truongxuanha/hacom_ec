import type { components } from "@oks/api-client";

type Money = components["schemas"]["Money"];

export function formatPrice({ amount, currency }: Money): string {
  // The amount stays a text: as a number it could lose digits.
  return new Intl.NumberFormat("vi-VN", { style: "currency", currency }).format(amount as `${number}`);
}
