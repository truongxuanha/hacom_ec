import { expect, it } from "vitest";
import { normalizeQuantity } from "./quantity";

it.each([
  [1, 1], [9_999, 9_999], [10_000, 9_999], [Infinity, 9_999], [0, 1], [-5, 1], [2.9, 2], [NaN, 1],
])("normalizes the quantity %d to %d", (value, expected) => {
  expect(normalizeQuantity(value)).toBe(expected);
});
