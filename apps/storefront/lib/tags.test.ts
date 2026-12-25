import { expect, it } from "vitest";
import { categoryTag, isCacheTag, productTag, slugTag } from "./tags";

const ID = "0197f3a0-1111-7abc-8def-0123456789ab";

it("builds the tags the backend sends", () => {
  expect([slugTag("passbox"), productTag(ID), categoryTag(ID)]).toEqual([
    "slug:passbox",
    `product:${ID}`,
    `category:${ID}`,
  ]);
});

it.each(["products", "categories", "slug:passbox", "slug:ends-", `product:${ID}`, `category:${ID}`])("accepts %s", (tag) => {
  expect(isCacheTag(tag)).toBe(true);
});

it.each([
  "", "passbox", "product", "products:", "categories:", " products", "categories\n", "Products", "slug:", "slug:Passbox", "slug:products", "slug:a:b", " slug:a", "slug:a\n", "Slug:a", "brand:a",
  "product:", "product:1", "product:passbox", `product:${ID.toUpperCase()}`, `product:${ID}x`, `x product:${ID}`,
  `category:${ID}\n`, `slugs:${ID}`, "_N_T_/layout", "constructor:a",
])("refuses %j", (tag) => {
  expect(isCacheTag(tag)).toBe(false);
});
