import { expect, it } from "vitest";
import { formatPrice } from "./price";

it.each([
  [{ amount: "1250000", currency: "VND" }, "1.250.000 ₫"],
  [{ amount: "1250000.00", currency: "VND" }, "1.250.000 ₫"],
  [{ amount: "1234.5", currency: "USD" }, "1.234,50 US$"],
  // More digits than a number of JavaScript has.
  [{ amount: "90071992547409931", currency: "VND" }, "90.071.992.547.409.931 ₫"],
])("writes %o the Vietnamese way", (price, text) => {
  expect(formatPrice(price).replaceAll("\u00a0", " ")).toBe(text);
});
