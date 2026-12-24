// @vitest-environment jsdom
import { act } from "react";
import { createRoot, hydrateRoot, type Root } from "react-dom/client";
import { renderToString } from "react-dom/server";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import type { BasketLine } from "./basket";

const KEY = "oks.basket";
const variant = (width: number) => ({ url: `https://pictures.example/i/abc/${width}.avif`, width });
const PICTURE = {
  url: "https://cdn.example/a.jpg",
  variants: [variant(160), variant(320)],
  fallbackUrl: "https://pictures.example/i/abc/1200.jpg",
};
const id = (n: number) => `0197f3a0-0000-7abc-8def-${String(n).padStart(12, "0")}`;
const product = (n: number) => ({
  productId: id(n),
  variantId: id(100 + n),
  slug: `product-${n}`,
  name: `Product ${n}`,
  sku: n % 2 ? `SKU-${n}` : null,
  image: PICTURE,
});
const line = (n: number, quantity = 1): BasketLine => ({ ...product(n), quantity });
const stored = () => JSON.parse(localStorage.getItem(KEY)!) as { version: number; items: BasketLine[] };
const store = (items: unknown[], version: unknown = 2) =>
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
    expect(stored()).toEqual({ version: 2, items: expected });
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

/** Everything an image can have wrong. */
function brokenPictures(): [string, unknown][] {
  const long = "https://cdn.example/".padEnd(2001, "x");
  const wrongAddresses = [undefined, 1, "", "javascript:alert(1)", "http://cdn.example/a.jpg", "http://localhost.example/a", "http://localhost:x@other.example/a.jpg", "http://localhost:80@other.example/a.jpg", "http://localhost:8333", "//cdn.example/a", long];
  const pictures: [string, object][] = [
    ...wrongAddresses.map((url): [string, object] => [`the address ${String(url).slice(0, 30)}`, { url }]),
    ...[...wrongAddresses, "https://a/1.avif 1w, https://b/2.avif", "https://a/1.avif,"].map((url): [string, object] => [
      `a size at ${String(url).slice(0, 40)}`,
      { variants: [{ url, width: 160 }] },
    ]),
    ...wrongAddresses.map((url): [string, object] => [`the JPEG ${String(url).slice(0, 30)}`, { fallbackUrl: url }]),
    ...[undefined, "160", 0, -1, 1.5, 1e6].map((width): [string, object] => [
      `a size of the width ${JSON.stringify(width)}`,
      { variants: [{ ...variant(160), width }] },
    ]),
    ["sizes that are no list", { variants: { length: 0 } }],
    ["no sizes", { variants: undefined }],
    ["null for a size", { variants: [null] }],
    ["seven sizes", { variants: Array.from({ length: 7 }, (_, i) => variant(100 + i)) }],
  ];
  return pictures.map(([what, change]) => [`has an image with ${what}`, { ...line(1), image: { ...PICTURE, ...change } }]);
}

describe("what is stored is not trusted", () => {
  it.each([
    ["no JSON", "{"],
    ["null", "null"],
    ["a list", "[]"],
    ["no items", '{"version":2}'],
    ["items that are no list", '{"version":2,"items":{}}'],
  ])("%s is an empty basket", async (_, text) => {
    localStorage.setItem(KEY, text);
    expect(show(await openPage()).read()).toEqual([]);
  });

  it.each([0, 1.5, 3, "1", "2", null])("version %j is an empty basket", async (version) => {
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
    ["has no sku field", { ...line(1), sku: undefined }],
    ["has an address for an image, as in version 1", { ...line(1), image: PICTURE.url }],
    ["has a list for an image", { ...line(1), image: [] }],
    ["has no image field", { ...line(1), image: undefined }],
    ...brokenPictures(),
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
      image: {
        url: "https://cdn.example/".padEnd(2000, "x"),
        variants: Array.from({ length: 6 }, (_, i) => ({ url: `https://cdn.example/${i}`.padEnd(2000, "x"), width: 160 + i })),
        fallbackUrl: "https://cdn.example/".padEnd(2000, "y"),
      },
    };
    store([longest]);
    expect(show(await openPage()).read()).toEqual([longest]);
  });

  it("keeps a line without an image, and pictures of the storage on a developer's machine", async () => {
    const local = "http://localhost:8333/i/abc/160.avif";
    const lines = [
      { ...line(1), image: null },
      { ...line(2), image: { url: local, variants: [{ url: local, width: 160 }], fallbackUrl: null } },
    ];
    store(lines);
    expect(show(await openPage()).read()).toEqual(lines);
  });

  it("takes only what it knows of an image", async () => {
    const image = { ...PICTURE, alt: "x", variants: PICTURE.variants.map((it) => ({ ...it, type: "x" })) };
    store([{ ...line(1), image }]);
    expect(show(await openPage()).read()).toEqual([line(1)]);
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

describe("a basket of version 1, whose images were addresses", () => {
  const old = (n: number, quantity = 1, image: unknown = "https://cdn.example/old.jpg") => ({ ...line(n, quantity), image });
  const upgraded = (n: number, quantity = 1): BasketLine => ({
    ...line(n, quantity),
    image: { url: "https://cdn.example/old.jpg", variants: [], fallbackUrl: null },
  });

  it("is read with all lines and quantities, and stored as version 2 with the next change", async () => {
    store([old(1, 3), old(2, 9_999), old(3, 1, null)], 1);
    const before = localStorage.getItem(KEY);
    const basket = await openPage();
    const { read } = show(basket);
    const expected = [upgraded(1, 3), upgraded(2, 9_999), { ...line(3), image: null }];
    expect(read()).toEqual(expected);
    // Reading alone changes nothing: a tab with older code may still use it.
    expect(localStorage.getItem(KEY)).toBe(before);

    act(() => basket.setQuantity(product(3).variantId, 2));
    expect(stored()).toEqual({ version: 2, items: [...expected.slice(0, 2), { ...line(3, 2), image: null }] });
    expect(show(await openPage()).read()).toEqual(stored().items);
  });

  it("loses a broken line and no other", async () => {
    store([old(1), null, "x", old(2, 0), old(3, 1, "javascript:alert(1)"), old(4, 1, 7), old(5, 2)], 1);
    expect(show(await openPage()).read()).toEqual([upgraded(1), upgraded(5, 2)]);
  });

  it("gets the new picture when the product is added again", async () => {
    store([old(1, 3)], 1);
    const basket = await openPage();
    const { read } = show(basket);
    act(() => basket.addToBasket(product(1), 1));
    expect(read()).toEqual([line(1, 4)]);
  });

  describe("written by a tab with older code, which reads version 2 as an empty basket", () => {
    const storageEvent = () => act(() => window.dispatchEvent(new StorageEvent("storage", { key: KEY })));

    it("does not take away what this tab has, and both are stored", async () => {
      store([line(1, 5), line(2)]);
      const { read } = show(await openPage());
      store([old(3), old(1)], 1);
      storageEvent();
      expect(read()).toEqual([line(1, 5), line(2), upgraded(3)]);
      expect(stored()).toEqual({ version: 2, items: read() });
    });

    it("nor just before a change made here", async () => {
      store([line(1)]);
      const basket = await openPage();
      const { read } = show(basket);
      store([old(3)], 1);
      act(() => basket.addToBasket(product(2), 1));
      expect(read()).toEqual([line(1), upgraded(3), line(2)]);
      expect(stored()).toEqual({ version: 2, items: read() });
    });

    it("nor what this tab could not store", async () => {
      const basket = await openPage();
      const { read } = show(basket);
      const setItem = vi.spyOn(Storage.prototype, "setItem").mockImplementation(() => {
        throw new DOMException("full", "QuotaExceededError");
      });
      act(() => basket.addToBasket(product(1), 1));
      setItem.mockRestore();
      store([old(3)], 1);
      storageEvent();
      expect(read()).toEqual([line(1), upgraded(3)]);
    });

    it("is taken as it is when that tab could read what was there", async () => {
      store([old(1), old(2)], 1);
      const { read } = show(await openPage());
      store([old(2)], 1);
      storageEvent();
      expect(read()).toEqual([upgraded(2)]);
    });

    it("has 200 lines at most together", async () => {
      store(Array.from({ length: 199 }, (_, i) => ({ ...line(1), variantId: id(1000 + i) })));
      const { read } = show(await openPage());
      store([old(2), old(3)], 1);
      storageEvent();
      expect(read()).toHaveLength(200);
      expect(read().at(-1)).toEqual(upgraded(2));
    });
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
