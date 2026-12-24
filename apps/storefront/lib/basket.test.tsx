// @vitest-environment jsdom
import { act } from "react";
import { createRoot, hydrateRoot, type Root } from "react-dom/client";
import { renderToString } from "react-dom/server";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import type { BasketLine } from "./basket";

const KEY = "oks.basket";
const id = (n: number) => `0197f3a0-0000-7abc-8def-${String(n).padStart(12, "0")}`;
const product = (n: number) => ({
  productId: id(n),
  variantId: id(100 + n),
  slug: `product-${n}`,
  name: `Product ${n}`,
  sku: n % 2 ? `SKU-${n}` : null,
  image: "https://cdn.example/a.jpg",
});
const line = (n: number, quantity = 1): BasketLine => ({ ...product(n), quantity });
const stored = () => JSON.parse(localStorage.getItem(KEY)!) as { version: number; items: BasketLine[] };
const store = (items: unknown[], version: unknown = 1) =>
  localStorage.setItem(KEY, JSON.stringify({ version, items }));

/** A fresh copy of the module: what a newly loaded page, or another tab, has. */
async function openPage() {
  vi.resetModules();
  return import("./basket");
}

const roots: Root[] = [];
/** Mounts a component that shows the basket; read() gives what the last render saw. */
function show(basket: Pick<typeof import("./basket"), "useBasket">) {
  const renders: (readonly BasketLine[])[] = [];
  function Probe() {
    renders.push(basket.useBasket());
    return null;
  }
  const root = createRoot(document.createElement("div"));
  roots.push(root);
  act(() => root.render(<Probe />));
  return { read: () => renders.at(-1)!, count: () => renders.length };
}

beforeEach(() => {
  vi.stubGlobal("IS_REACT_ACT_ENVIRONMENT", true);
  localStorage.clear();
});

afterEach(() => {
  act(() => roots.splice(0).forEach((root) => root.unmount()));
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

describe("changes", () => {
  it("adds products, sums up the same variant and survives a reload", async () => {
    const basket = await openPage();
    const { read } = show(basket);

    act(() => basket.addToBasket(product(1), 2));
    act(() => basket.addToBasket(product(2), 1));
    act(() => basket.addToBasket({ ...product(1), name: "New name" }, 3));

    const expected = [{ ...line(1, 5), name: "New name" }, line(2, 1)];
    expect(read()).toEqual(expected);
    expect(stored()).toEqual({ version: 1, items: expected });
    expect(show(await openPage()).read()).toEqual(expected);
  });

  it("keeps two variants of one product apart", async () => {
    const basket = await openPage();
    const { read } = show(basket);
    act(() => basket.addToBasket(product(1), 1));
    act(() => basket.addToBasket({ ...product(1), variantId: id(500) }, 1));
    expect(read()).toHaveLength(2);
  });

  it("stops at 9,999", async () => {
    const basket = await openPage();
    const { read } = show(basket);
    act(() => basket.addToBasket(product(1), 9_000));
    act(() => basket.addToBasket(product(1), 9_000));
    act(() => basket.addToBasket(product(2), 1_000_000));
    expect(read().map((it) => it.quantity)).toEqual([9_999, 9_999]);
  });

  it("takes no line beyond 200, but still more of one that is there", async () => {
    store(Array.from({ length: 200 }, (_, i) => ({ ...line(1), variantId: id(1000 + i) })));
    const basket = await openPage();
    const { read } = show(basket);
    act(() => basket.addToBasket(product(1), 1));
    act(() => basket.addToBasket({ ...product(1), variantId: id(1000) }, 1));
    expect(read()).toHaveLength(200);
    expect(read()[0]!.quantity).toBe(2);
    expect(stored().items).toEqual(read());
  });

  it("sets a quantity and removes lines, down to none", async () => {
    const basket = await openPage();
    const { read } = show(basket);
    act(() => [1, 2, 3].forEach((n) => basket.addToBasket(product(n), 1)));

    act(() => basket.setQuantity(product(2).variantId, 25));
    expect(read().map((it) => it.quantity)).toEqual([1, 25, 1]);
    act(() => basket.removeFromBasket(product(1).variantId));
    expect(read().map((it) => it.slug)).toEqual(["product-2", "product-3"]);
    act(() => [2, 3].forEach((n) => basket.removeFromBasket(product(n).variantId)));
    expect(read()).toEqual([]);
    expect(stored().items).toEqual([]);
  });

  it("stores the fields of a line and nothing else", async () => {
    const basket = await openPage();
    const { read } = show(basket);
    act(() => basket.addToBasket({ ...product(1), price: "1" } as ReturnType<typeof product>, 1));
    expect(read()).toEqual([line(1)]);
  });
});

describe("what is stored is not trusted", () => {
  it.each([
    ["no JSON", "{"],
    ["null", "null"],
    ["a list", "[]"],
    ["no items", '{"version":1}'],
    ["items that are no list", '{"version":1,"items":{}}'],
  ])("%s is an empty basket", async (_, text) => {
    localStorage.setItem(KEY, text);
    expect(show(await openPage()).read()).toEqual([]);
  });

  it.each([0, 2, "1", null])("version %j is an empty basket", async (version) => {
    store([line(1)], version);
    expect(show(await openPage()).read()).toEqual([]);
  });

  it.each([
    ["is null", null],
    ["is a text", "x"],
    ["has no productId", { ...line(1), productId: undefined }],
    ["has a variantId that is no UUID", { ...line(1), variantId: "1" }],
    ["has a slug that leads to another site", { ...line(1), slug: "/evil.example" }],
    ["has an empty name", { ...line(1), name: "" }],
    ["has a name of 301 characters", { ...line(1), name: "x".repeat(301) }],
    ["has a sku of 101 characters", { ...line(1), sku: "x".repeat(101) }],
    ["has an image address of 2,001 characters", { ...line(1), image: "https://cdn.example/".padEnd(2001, "x") }],
    ["has no sku field", { ...line(1), sku: undefined }],
    ["has a script for an image", { ...line(1), image: "javascript:alert(1)" }],
    ["has no quantity", { ...line(1), quantity: undefined }],
    ["has the quantity 0", { ...line(1), quantity: 0 }],
    ["has the quantity 10,000", { ...line(1), quantity: 10_000 }],
    ["has a fractional quantity", { ...line(1), quantity: 1.5 }],
    ["has a quantity in a text", { ...line(1), quantity: "2" }],
  ])("drops a line that %s and keeps the others", async (_, broken) => {
    store([line(2), broken, line(3)]);
    expect(show(await openPage()).read()).toEqual([line(2), line(3)]);
  });

  it("keeps texts of the greatest length the backend allows", async () => {
    const longest = {
      ...line(1),
      name: "x".repeat(300),
      sku: "x".repeat(100),
      image: "https://cdn.example/".padEnd(2000, "x"),
    };
    store([longest]);
    expect(show(await openPage()).read()).toEqual([longest]);
  });

  it("takes the first 200 lines", async () => {
    store(Array.from({ length: 1000 }, (_, i) => ({ ...line(1), variantId: id(1000 + i) })));
    const lines = show(await openPage()).read();
    expect(lines).toHaveLength(200);
    expect(lines.at(-1)!.variantId).toBe(id(1199));
  });

  it("keeps the first of two lines with one variant", async () => {
    store([line(1, 2), line(1, 7)]);
    expect(show(await openPage()).read()).toEqual([line(1, 2)]);
  });
});

describe("other tabs", () => {
  const storageEvent = (key: string | null) => act(() => window.dispatchEvent(new StorageEvent("storage", { key })));

  it("shows what another tab stored", async () => {
    const { read } = show(await openPage());
    store([line(7)]);
    storageEvent(KEY);
    expect(read()).toEqual([line(7)]);
  });

  it("is empty after another tab cleared the storage", async () => {
    store([line(7)]);
    const { read } = show(await openPage());
    localStorage.clear();
    storageEvent(null);
    expect(read()).toEqual([]);
  });

  const pageShow = (persisted: boolean) =>
    act(() => window.dispatchEvent(Object.assign(new Event("pageshow"), { persisted })));

  it("shows what changed while the page was in the back/forward cache", async () => {
    const { read } = show(await openPage());
    store([line(7)]);
    pageShow(true);
    expect(read()).toEqual([line(7)]);
  });

  it("does not look again when a page is loaded the usual way", async () => {
    const { count } = show(await openPage());
    const before = count();
    const getItem = vi.spyOn(Storage.prototype, "getItem");
    pageShow(false);
    expect([count(), getItem.mock.calls.length]).toEqual([before, 0]);
  });

  it("stops listening when nothing shows the basket any more", async () => {
    const added = vi.spyOn(window, "addEventListener");
    const removed = vi.spyOn(window, "removeEventListener");
    const ours = (spy: typeof added | typeof removed) =>
      spy.mock.calls.filter(([type]) => type === "storage" || type === "pageshow").map(([type]) => type).sort();
    const basket = await openPage();
    const root = createRoot(document.createElement("div"));
    act(() => root.render(<Show basket={basket} />));
    act(() => root.unmount());
    expect(ours(added)).toEqual(["pageshow", "storage"]);
    expect(ours(removed)).toEqual(["pageshow", "storage"]);
  });

  it("does not render again for the key of something else", async () => {
    const { count } = show(await openPage());
    const before = count();
    store([line(7)]);
    storageEvent("other");
    expect(count()).toBe(before);
  });

  it("does not overwrite what another tab added a moment ago", async () => {
    const basket = await openPage();
    const { read } = show(basket);
    store([line(7)]);
    act(() => basket.addToBasket(product(1), 1));
    expect(read()).toEqual([line(7), line(1)]);
    expect(stored().items).toEqual([line(7), line(1)]);
  });

  it("notices a change made while nothing showed the basket", async () => {
    const basket = await openPage();
    const root = createRoot(document.createElement("div"));
    act(() => root.render(<Show basket={basket} />));
    act(() => root.unmount());
    store([line(7)]);
    expect(show(basket).read()).toEqual([line(7)]);
  });
  function Show({ basket }: { basket: Pick<typeof import("./basket"), "useBasket"> }) {
    return basket.useBasket().length;
  }
});

describe("without storage", () => {
  it("works for the session when localStorage is blocked", async () => {
    vi.spyOn(window, "localStorage", "get").mockImplementation(() => {
      throw new DOMException("denied", "SecurityError");
    });
    const basket = await openPage();
    const { read } = show(basket);
    act(() => basket.addToBasket(product(1), 1));
    act(() => basket.addToBasket(product(1), 1));
    expect(read()).toEqual([line(1, 2)]);
  });

  it("works for the session when the storage is full", async () => {
    store([line(7)]);
    const basket = await openPage();
    const { read } = show(basket);
    vi.spyOn(Storage.prototype, "setItem").mockImplementation(() => {
      throw new DOMException("full", "QuotaExceededError");
    });
    act(() => basket.addToBasket(product(1), 1));
    act(() => basket.addToBasket(product(2), 1));
    expect(read()).toEqual([line(7), line(1), line(2)]);
  });
});

describe("what a change says about itself", () => {
  function refuseToStore() {
    return vi.spyOn(Storage.prototype, "setItem").mockImplementation(() => {
      throw new DOMException("full", "QuotaExceededError");
    });
  }

  it("names the quantity that is in the basket now", async () => {
    const basket = await openPage();
    expect(basket.addToBasket(product(1), 9_000)).toEqual({ outcome: "stored", quantity: 9_000 });
    expect(basket.addToBasket(product(1), 9_000)).toEqual({ outcome: "stored", quantity: 9_999 });
    expect(basket.addToBasket(product(1), 1)).toEqual({ outcome: "stored", quantity: 9_999 });
  });

  it("tells that the basket is full, but not for a product that is there", async () => {
    store(Array.from({ length: 200 }, (_, i) => ({ ...line(1), variantId: id(1000 + i) })));
    const basket = await openPage();
    expect(basket.addToBasket(product(1), 1).outcome).toBe("full");
    expect(basket.addToBasket({ ...product(1), variantId: id(1000) }, 1)).toEqual({ outcome: "stored", quantity: 2 });
  });

  it("tells that the browser does not keep it, until it does again", async () => {
    const basket = await openPage();
    const seen: boolean[] = [];
    function Probe() {
      seen.push(basket.useIsBasketStored());
      return null;
    }
    const root = createRoot(document.createElement("div"));
    roots.push(root);
    act(() => root.render(<Probe />));
    expect(seen.at(-1)).toBe(true);

    const setItem = refuseToStore();
    act(() => expect(basket.addToBasket(product(1), 1).outcome).toBe("temporary"));
    expect(seen.at(-1)).toBe(false);

    setItem.mockRestore();
    act(() => basket.setQuantity(product(1).variantId, 3));
    expect(seen.at(-1)).toBe(true);
    expect(stored().items).toEqual([line(1, 3)]);
  });

  it("is about what is stored again after another tab has written", async () => {
    const basket = await openPage();
    refuseToStore();
    expect(basket.addToBasket(product(1), 1).outcome).toBe("temporary");
    vi.restoreAllMocks();
    store([line(7)]);
    expect(basket.addToBasket(product(7), 1)).toEqual({ outcome: "stored", quantity: 2 });
  });
});

describe("another tab replaces what this one could not store", () => {
  async function addUnstored() {
    store([line(7)]);
    const basket = await openPage();
    const { useToast } = await import("./toast");
    const texts: (string | undefined)[] = [];
    function Probe() {
      basket.useBasket();
      texts.push(useToast()?.text);
      return null;
    }
    const root = createRoot(document.createElement("div"));
    roots.push(root);
    act(() => root.render(<Probe />));
    const setItem = vi.spyOn(Storage.prototype, "setItem").mockImplementation(() => {
      throw new DOMException("full", "QuotaExceededError");
    });
    act(() => basket.addToBasket(product(1), 1));
    setItem.mockRestore();
    return texts;
  }
  const storageEvent = () => act(() => window.dispatchEvent(new StorageEvent("storage", { key: KEY })));

  it("says that it is lost", async () => {
    const texts = await addUnstored();
    store([line(7), line(8)]);
    storageEvent();
    expect(texts.at(-1)).toContain("vừa đổi ở một tab khác");
  });

  it("says nothing when nothing is lost", async () => {
    const texts = await addUnstored();
    store([line(7), line(1)]);
    storageEvent();
    expect(texts.at(-1)).toBeUndefined();
  });
});

describe("rendering", () => {
  it("hydrates from the empty basket of the server, then shows the stored one", async () => {
    store([line(1), line(2)]);
    const { useBasket } = await openPage();
    const seen: number[] = [];
    function Count() {
      const { length } = useBasket();
      seen.push(length);
      return <b>{length}</b>;
    }
    const page = document.createElement("div");
    page.innerHTML = renderToString(<Count />);
    expect(page.textContent).toBe("0");

    seen.length = 0;
    const onRecoverableError = vi.fn();
    const consoleError = vi.spyOn(console, "error").mockImplementation(() => {});
    await act(async () => {
      roots.push(hydrateRoot(page, <Count />, { onRecoverableError }));
    });

    expect(seen[0]).toBe(0);
    expect(page.textContent).toBe("2");
    expect(onRecoverableError).not.toHaveBeenCalled();
    expect(consoleError).not.toHaveBeenCalled();
  });

  it("does not render again when nothing changed", async () => {
    const basket = await openPage();
    const { count } = show(basket);
    act(() => basket.addToBasket(product(1), 1));
    const before = count();
    act(() => basket.removeFromBasket(id(999)));
    act(() => basket.setQuantity(product(1).variantId, 1));
    expect(count()).toBe(before);
  });
});
