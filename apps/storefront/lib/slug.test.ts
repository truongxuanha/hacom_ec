import { expect, it } from "vitest";
import { isSlug } from "./slug";

it.each(["a", "7", "passbox", "bang-tai-pvc", "ends-with-hyphen-", "a--b", "x".repeat(200)])("accepts %s", (slug) => {
  expect(isSlug(slug)).toBe(true);
});

it.each(["", "-a", "Abc", "a_b", "a b", "a.b", "a/b", "../a", "a%20b", "đá", "a\n", "x".repeat(201)])(
  "refuses %j",
  (slug) => {
    expect(isSlug(slug)).toBe(false);
  },
);

// The list of the backend: vn.oks.routing.domain.Slug and spec 5.2.
it.each([
  "about", "account", "admin", "api", "blogs", "cart", "catalogue", "collections", "internal", "news", "products",
  "saved", "search", "services", "supplier",
])("refuses the reserved name %s", (slug) => {
  expect(isSlug(slug)).toBe(false);
});

it("refuses a reserved name only as a whole", () => {
  expect(isSlug("products-new")).toBe(true);
  expect(isSlug("constructor")).toBe(true);
});
