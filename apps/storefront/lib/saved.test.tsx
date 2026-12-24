// @vitest-environment jsdom
import { act } from "react";
import { createRoot, type Root } from "react-dom/client";
import { renderToString } from "react-dom/server";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import type { SavedProduct } from "./saved";

const id = (n: number) => `0197f3a0-0000-7abc-8def-${String(n).padStart(12, "0")}`;
const product = (n: number): SavedProduct => ({
  productId: id(n),
  variantId: id(100 + n),
  slug: `product-${n}`,
  name: `Product ${n}`,
  sku: null,
  image: null,
});

let root: Root;
let latest: readonly SavedProduct[];

async function openPage() {
  vi.resetModules();
  const saved = await import("./saved");
  function Probe() {
    const products = saved.useSaved();
    latest = products;
    return products.length;
  }
  root = createRoot(document.createElement("div"));
  act(() => root.render(<Probe />));
  return { ...saved, Probe };
}

beforeEach(() => {
  vi.stubGlobal("IS_REACT_ACT_ENVIRONMENT", true);
  localStorage.clear();
});

afterEach(() => {
  act(() => root.unmount());
  vi.unstubAllGlobals();
});

it("saves a product, and forgets it the second time", async () => {
  const { toggleSaved } = await openPage();
  act(() => toggleSaved(product(1)));
  act(() => toggleSaved(product(2)));
  expect(latest).toEqual([product(1), product(2)]);
  act(() => toggleSaved({ ...product(1), variantId: id(500) }));
  expect(latest).toEqual([product(2)]);
});

it("keeps the products for the next visit, apart from the basket", async () => {
  const { toggleSaved } = await openPage();
  act(() => toggleSaved(product(1)));
  act(() => root.unmount());
  await openPage();
  expect(latest).toEqual([product(1)]);
  expect(localStorage.getItem("oks.basket")).toBeNull();
});

it("tells what it did, and that no more can be saved", async () => {
  const { toggleSaved } = await openPage();
  act(() => expect(toggleSaved(product(1))).toEqual({ outcome: "stored", isSaved: true }));
  act(() => expect(toggleSaved(product(1))).toEqual({ outcome: "stored", isSaved: false }));

  act(() => root.unmount());
  localStorage.setItem(
    "oks.saved",
    JSON.stringify({ version: 2, items: Array.from({ length: 200 }, (_, i) => product(100 + i)) }),
  );
  const full = await openPage();
  act(() => expect(full.toggleSaved(product(1))).toEqual({ outcome: "full", isSaved: false }));
  expect(latest).toHaveLength(200);
  act(() => expect(full.toggleSaved(product(100))).toEqual({ outcome: "stored", isSaved: false }));
});

it("drops what is broken", async () => {
  localStorage.setItem("oks.saved", JSON.stringify({ version: 2, items: [{ productId: id(1) }, product(2)] }));
  await openPage();
  expect(latest).toEqual([product(2)]);
});

it("reads what version 1 stored, and stores version 2 with the next change", async () => {
  const image = "https://cdn.example/a.jpg";
  localStorage.setItem(
    "oks.saved",
    JSON.stringify({ version: 1, items: [{ ...product(1), image }, { ...product(2), image: "x" }, product(3)] }),
  );
  const { toggleSaved } = await openPage();
  const first = { ...product(1), image: { url: image, variants: [], fallbackUrl: null } };
  expect(latest).toEqual([first, product(3)]);
  act(() => toggleSaved(product(3)));
  expect(JSON.parse(localStorage.getItem("oks.saved")!)).toEqual({ version: 2, items: [first] });
});

it("is empty on the server", async () => {
  localStorage.setItem("oks.saved", JSON.stringify({ version: 2, items: [product(2)] }));
  const { Probe } = await openPage();
  expect(renderToString(<Probe />)).toBe("0");
});
