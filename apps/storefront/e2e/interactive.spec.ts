import type { Locator, Page } from "@playwright/test";
import type { FakeApi } from "../tests/production/fake-api";
import { BARE, COMPLETE, expect, id, openPage, prepare, processed, reactIsReady, test } from "./stub-api";

/** Pages stay cached for the whole run, so each test has a slug of its own. */
let slug: string;

test.beforeEach(({ api }, { testId }) => {
  slug = `i-${testId}`;
  api.products.clear();
  api.routes.clear();
  api.mode = "answering";
});

const SERVO = COMPLETE.name;
const RELAY = "Rơ le nhiệt";
const SENSOR = "Cảm biến tiệm cận";
const PICTURES = [
  { ...processed("servo", 800, 600), alt: "Động cơ nhìn từ bên trái" },
  { ...processed("servo-2", 600, 900), alt: "Trục động cơ" },
  // Not processed yet.
  { url: "https://cdn.example/servo-3.jpg", alt: null, width: null, height: null, variants: [], fallbackUrl: null },
];

/** The product at `slug`, and two more on cards below it. */
function addThree(api: FakeApi): void {
  api.add(slug, { ...COMPLETE, media: PICTURES });
  [RELAY, SENSOR].forEach((name, i) =>
    api.add(`${slug}-${i + 2}`, { id: id(50 + i), name, categoryId: COMPLETE.categoryId }),
  );
}

const main = (page: Page) => page.getByRole("main");
const header = (page: Page) => page.getByRole("banner");
const basketButton = (page: Page) => header(page).getByRole("button", { name: "Yêu cầu báo giá" });
const count = (page: Page) => basketButton(page).locator("span span");
const basket = (page: Page) => page.getByRole("dialog", { name: "Danh sách yêu cầu báo giá" });
const contact = (page: Page) => page.getByRole("dialog", { name: "Tư vấn kỹ thuật & tìm nguồn hàng" });
const line = (page: Page, name: string) => basket(page).getByRole("listitem").filter({ hasText: name });
const request = (page: Page) => main(page).getByRole("button", { name: "Yêu cầu báo giá" });
const add = (page: Page) => main(page).getByRole("button", { name: "Thêm vào danh sách" });
const addCard = (page: Page, name: string) => main(page).getByRole("button", { name: `Báo giá: thêm ${name}` });
const quantity = (page: Page) => main(page).getByRole("spinbutton", { name: "số lượng", exact: true });
/** A message on the page itself, or in the dialog that covers it. */
const toast = (within: Page | Locator) => within.getByRole("status").filter({ hasText: /\S/ }).last();
const isFocusIn = (dialog: Locator) => dialog.evaluate((element) => element.contains(document.activeElement));

const stored = (page: Page, key: string) =>
  page.evaluate((name) => (JSON.parse(localStorage.getItem(name) ?? '{"items":[]}') as { items: unknown[] }).items, key);

/** Fills a list of the browser before the page looks at it. */
async function fill(page: Page, key: "oks.basket" | "oks.saved", length: number): Promise<void> {
  const items = Array.from({ length }, (_, i) => ({
    productId: id(1000 + i),
    variantId: id(5000 + i),
    slug: `co-san-${i}`,
    name: `Có sẵn ${i}`,
    sku: null,
    image: null,
    quantity: 1,
  }));
  await page.addInitScript(
    ([name, text]) => {
      if (localStorage.getItem(name) === null) localStorage.setItem(name, text);
    },
    [key, JSON.stringify({ version: 2, items })] as const,
  );
}

test.describe("the list of products to be quoted", () => {
  test("counts the pieces, survives a reload and is the same in another tab", async ({ page, context, api, errors }) => {
    addThree(api);
    await openPage(page, `/${slug}`);
    const other = await context.newPage();
    await prepare(other, errors);
    await openPage(other, `/${slug}`);
    await expect(count(page)).toHaveText("0");

    await quantity(page).fill("3");
    await add(page).click();
    await expect(toast(page)).toHaveText("Đã thêm vào danh sách báo giá");
    await expect(add(page)).toBeFocused();
    await addCard(page, RELAY).click();
    await addCard(page, SENSOR).click();
    await expect(count(page)).toHaveText("5");
    await expect(count(other)).toHaveText("5");
    await page.reload();
    await expect(count(page)).toHaveText("5");

    await basketButton(other).click();
    await expect(basket(other).getByRole("listitem")).toHaveCount(3);
    await line(other, RELAY).getByRole("button", { name: "Bỏ sản phẩm" }).click();
    await expect(count(page)).toHaveText("4");
  });

  test("opens with the product that was asked for, and can be changed", async ({ page, api }) => {
    addThree(api);
    await openPage(page, `/${slug}`);
    await quantity(page).fill("2");
    await request(page).click();
    await expect(basket(page)).toContainText("Bạn có 2 thiết bị trong danh sách.");
    const servo = line(page, SERVO);
    await expect(servo.getByRole("link", { name: SERVO })).toHaveAttribute("href", `/${slug}`);
    await expect(servo).toContainText("MSK060C-0300");
    await expect(servo.locator("img")).toHaveJSProperty("currentSrc", PICTURES[0]!.variants[0]!.url);
    await expect(basket(page).getByRole("link", { name: "0912 371 688" })).toHaveAttribute("href", "tel:0912371688");
    await expect(basket(page).getByRole("link", { name: "hvhung@oks.com.vn" })).toHaveAttribute(
      "href",
      "mailto:hvhung@oks.com.vn",
    );

    const field = servo.getByRole("spinbutton");
    await field.press("ControlOrMeta+a");
    await field.press("Delete");
    await field.pressSequentially("25");
    await expect(basket(page)).toContainText("Bạn có 25 thiết bị");
    await field.fill("");
    await field.blur();
    await expect(field).toHaveValue("1");

    await servo.getByRole("button", { name: `Bỏ sản phẩm ${SERVO}` }).press("Enter");
    await expect(basket(page)).toContainText("Chưa có sản phẩm trong danh sách.");
    // Not lost with the button.
    expect(await isFocusIn(basket(page))).toBe(true);
    await expect(basket(page).getByRole("link", { name: "0912 371 688" })).toBeVisible();
    await page.keyboard.press("Escape");
    await expect(basket(page)).toBeHidden();
    await expect(request(page)).toBeFocused();
    await expect(count(page)).toHaveText("0");
  });

  test("has the lines and pictures that version 1 stored, next to new ones", async ({ page, api }) => {
    addThree(api);
    const old = { productId: id(1000), variantId: id(5000), slug: "cu", name: "Hàng cũ", sku: null, quantity: 3 };
    await page.addInitScript(
      (text) => {
        if (localStorage.getItem("oks.basket") === null) localStorage.setItem("oks.basket", text);
      },
      JSON.stringify({ version: 1, items: [{ ...old, image: "https://cdn.example/cu.jpg" }] }),
    );
    await openPage(page, `/${slug}`);
    await expect(count(page)).toHaveText("3");
    await request(page).click();
    const image = (name: string) => line(page, name).locator("img");
    await expect(image("Hàng cũ")).toHaveJSProperty("currentSrc", "https://cdn.example/cu.jpg");
    await expect.poll(() => image("Hàng cũ").evaluate((it: HTMLImageElement) => it.naturalWidth)).toBeGreaterThan(0);
    await expect(image(SERVO)).toHaveJSProperty("currentSrc", "https://pictures.example/i/servo/160.avif");

    // The two are not the same elements, but have the same place in their lines.
    const placesOf = (name: string) =>
      line(page, name).evaluate((element) =>
        ["img", "a", "input"].map((selector) => Math.round(element.querySelector(selector)!.getBoundingClientRect().x)),
      );
    expect(await placesOf(SERVO)).toEqual(await placesOf("Hàng cũ"));
    expect(await page.evaluate(() => JSON.parse(localStorage.getItem("oks.basket")!))).toMatchObject({
      version: 2,
      items: [{ ...old, image: { url: "https://cdn.example/cu.jpg", variants: [], fallbackUrl: null } }, { slug }],
    });
  });

  test("leads to a product and closes, and so does the Back button", async ({ page, api }) => {
    addThree(api);
    await openPage(page, `/${slug}`);
    await addCard(page, RELAY).click();
    await basketButton(page).click();
    await line(page, RELAY).getByRole("link", { name: RELAY }).click();
    await expect(page.getByRole("heading", { level: 1 })).toHaveText(RELAY);
    await expect(basket(page)).toBeHidden();

    // The page that is shown already.
    await basketButton(page).click();
    await line(page, RELAY).getByRole("link", { name: RELAY }).click();
    await expect(basket(page)).toBeHidden();

    await basketButton(page).click();
    await expect(basket(page)).toBeVisible();
    await page.goBack();
    await expect(page.getByRole("heading", { level: 1 })).toHaveText(SERVO);
    await expect(basket(page)).toBeHidden();
  });

  test("opens from the foot of the page, too, and works with the keyboard alone", async ({ page, api }) => {
    addThree(api);
    await openPage(page, `/${slug}`);
    await add(page).focus();
    await page.keyboard.press("Enter");
    await expect(count(page)).toHaveText("1");
    const opener = page.getByRole("contentinfo").getByRole("button", { name: "Yêu cầu báo giá" });
    await opener.focus();
    await page.keyboard.press("Enter");
    await expect(basket(page).getByRole("button", { name: "Đóng" })).toBeFocused();
    for (let i = 0; i < 15; i++) {
      await page.keyboard.press("Tab");
      expect(await page.evaluate(() => document.activeElement!.closest("body > :not(dialog)"))).toBeNull();
    }
    await basket(page).getByRole("button", { name: "Tăng số lượng" }).focus();
    await page.keyboard.press("Enter");
    await expect(count(page)).toHaveText("2");
    await page.keyboard.press("Escape");
    await expect(basket(page)).toBeHidden();
    await expect(opener).toBeFocused();
  });

  test("takes no more than 200 products, and says so", async ({ page, api }) => {
    addThree(api);
    await fill(page, "oks.basket", 200);
    await openPage(page, `/${slug}`);
    await expect(count(page)).toHaveText("200");
    await add(page).click();
    await expect(toast(page)).toContainText("đã đủ 200 sản phẩm");
    await expect(count(page)).toHaveText("200");

    // The list opens all the same: this is where to make room.
    await request(page).click();
    await expect(toast(basket(page))).toContainText("đã đủ 200 sản phẩm");
    await expect(basket(page).getByRole("listitem")).toHaveCount(200);
    await line(page, "Có sẵn 7").first().getByRole("button", { name: /^Bỏ sản phẩm/ }).click();
    await page.keyboard.press("Escape");
    await add(page).click();
    await expect(toast(page)).toHaveText("Đã thêm vào danh sách báo giá");
    expect(await stored(page, "oks.basket")).toHaveLength(200);
  });

  test("keeps the place and the focus when a line is removed, here or in another tab", async ({
    page,
    context,
    api,
    errors,
  }) => {
    api.add(slug, BARE);
    await fill(page, "oks.basket", 100);
    await openPage(page, `/${slug}`);
    await basketButton(page).click();
    const removal = (on: Page, n: number) => basket(on).getByRole("button", { name: `Bỏ sản phẩm Có sẵn ${n}`, exact: true });
    const scrollTop = () => basket(page).getByRole("list").evaluate((list) => list.parentElement!.scrollTop);

    await removal(page, 80).focus();
    const before = await scrollTop();
    expect(before).toBeGreaterThan(1000);
    await page.keyboard.press("Enter");
    await expect(removal(page, 80)).toHaveCount(0);
    await expect(removal(page, 81)).toBeFocused();
    expect(Math.abs((await scrollTop()) - before)).toBeLessThan(100);

    // The last one has only a line before it.
    await removal(page, 99).focus();
    await page.keyboard.press("Enter");
    await expect(removal(page, 98)).toBeFocused();
    await expect(removal(page, 98)).toBeInViewport();

    const other = await context.newPage();
    await prepare(other, errors);
    await openPage(other, `/${slug}`);
    await basketButton(other).click();
    await removal(page, 50).focus();
    const place = await scrollTop();
    await removal(other, 60).click();
    await expect(basket(page).getByRole("listitem")).toHaveCount(97);
    await expect(removal(page, 50)).toBeFocused();
    expect(await scrollTop()).toBe(place);
  });

  for (const key of ["Enter", "Space"]) {
    test(`a held ${key} removes one line only, and one more each time it is pressed`, async ({ page, api }) => {
      api.add(slug, BARE);
      await fill(page, "oks.basket", 6);
      await openPage(page, `/${slug}`);
      await basketButton(page).click();
      const lines = basket(page).getByRole("listitem");
      await basket(page).getByRole("button", { name: "Bỏ sản phẩm Có sẵn 0" }).focus();

      for (let i = 0; i < 4; i++) await page.keyboard.down(key);
      await page.keyboard.up(key);
      await expect(basket(page).getByRole("button", { name: "Bỏ sản phẩm Có sẵn 1" })).toBeFocused();
      await expect(lines).toHaveCount(5);

      await page.keyboard.press(key);
      await expect(lines).toHaveCount(4);
      await page.keyboard.press(key);
      await expect(lines).toHaveCount(3);
    });
  }

  test.describe("a quantity being typed is kept as it would be on leaving the field:", () => {
    const servo = (page: Page) => line(page, SERVO).getByRole("spinbutton");
    async function type(page: Page, text: string): Promise<void> {
      await servo(page).press("ControlOrMeta+a");
      await servo(page).press("Delete");
      await servo(page).pressSequentially(text);
    }
    const kept = async (page: Page) => (await stored(page, "oks.basket")) as { quantity: number }[];
    const waysOut: Record<string, (page: Page) => Promise<unknown>> = {
      Escape: (page) => page.keyboard.press("Escape"),
      "the close button": (page) => basket(page).getByRole("button", { name: "Đóng" }).click(),
      "the backdrop": (page) => page.mouse.click(5, 5),
      "the Back button": (page) => page.goBack(),
    };

    for (const [way, leave] of Object.entries(waysOut)) {
      test(`too many, then ${way}`, async ({ page, api }) => {
        addThree(api);
        await openPage(page, `/${slug}-2`);
        await main(page).getByRole("link", { name: SERVO, exact: true }).click();
        await expect(page.getByRole("heading", { level: 1 })).toHaveText(SERVO);
        await add(page).click();
        await basketButton(page).click();
        await expect(toast(page)).toHaveCount(0, { timeout: 9000 });
        await type(page, "12345");
        await leave(page);
        await expect(basket(page)).toBeHidden();
        await expect(toast(page)).toContainText("tối đa là 9.999");
        expect(await kept(page)).toMatchObject([{ quantity: 9999 }]);
        await expect(count(page)).toHaveText("999+");
      });
    }

    for (const [text, settled] of [["", 1], ["0", 1], ["2.5", 2]] as const) {
      test(`"${text}", then Escape`, async ({ page, api }) => {
        addThree(api);
        await openPage(page, `/${slug}`);
        await quantity(page).fill("7");
        await add(page).click();
        await basketButton(page).click();
        await type(page, text);
        await page.keyboard.press("Escape");
        await expect(count(page)).toHaveText(String(settled));
        expect(await kept(page)).toMatchObject([{ quantity: settled }]);
      });
    }

    test("too many, corrected without leaving the field", async ({ page, api }) => {
      addThree(api);
      await openPage(page, `/${slug}`);
      await request(page).click();
      await type(page, "12345");
      await expect(servo(page)).toHaveValue("12345");
      await expect(toast(basket(page))).toContainText("tối đa là 9.999");
      expect(await kept(page)).toMatchObject([{ quantity: 9999 }]);
      await page.keyboard.press("Backspace");
      await page.keyboard.press("Backspace");
      await expect(servo(page)).toHaveValue("123");
      await page.keyboard.press("Escape");
      expect(await kept(page)).toMatchObject([{ quantity: 123 }]);
    });
  });

  test("says when a quantity stops at 9,999", async ({ page, api }) => {
    addThree(api);
    await openPage(page, `/${slug}`);
    await quantity(page).fill("99999");
    await quantity(page).blur();
    await expect(quantity(page)).toHaveValue("9999");
    await expect(toast(page)).toContainText("tối đa là 9.999");

    await quantity(page).fill("6000");
    await add(page).click();
    await expect(toast(page)).toHaveText("Đã thêm vào danh sách báo giá");
    await add(page).click();
    await expect(toast(page)).toContainText("Số lượng trong danh sách là 9.999, mức tối đa");
    // As far to the right as a count of one digit: the text begins there.
    await expect(count(page)).toHaveText("999+");
    const [badge, icon] = [(await count(page).boundingBox())!, (await basketButton(page).locator("svg").boundingBox())!];
    expect(badge.x + badge.width).toBeCloseTo(icon.x + icon.width + 7, 0);
    await basketButton(page).click();
    await expect(line(page, SERVO).getByRole("spinbutton")).toHaveValue("9999");
    await line(page, SERVO).getByRole("spinbutton").fill("123456");
    await page.keyboard.press("Tab");
    await expect(toast(basket(page))).toContainText("tối đa là 9.999");
  });
});

test.describe("a browser that stores nothing", () => {
  const ways = {
    blocked: () =>
      Object.defineProperty(window, "localStorage", {
        get() {
          throw new DOMException("denied", "SecurityError");
        },
      }),
    full: () => {
      Storage.prototype.setItem = () => {
        throw new DOMException("full", "QuotaExceededError");
      };
    },
  };
  for (const [way, script] of Object.entries(ways)) {
    test(`still has the lists while the page lasts, and says so (${way})`, async ({ page, api }) => {
      addThree(api);
      await page.addInitScript(script);
      await openPage(page, `/${slug}`);
      await add(page).click();
      await expect(toast(page)).toContainText("Đã thêm vào danh sách báo giá");
      await expect(toast(page)).toContainText("sẽ mất khi bạn tải lại hoặc đóng trang");
      await expect(count(page)).toHaveText("1");
      await basketButton(page).click();
      await expect(line(page, SERVO)).toBeVisible();
      await expect(basket(page).getByText("sẽ mất khi bạn tải lại hoặc đóng trang").first()).toBeVisible();
      await page.keyboard.press("Escape");

      const heart = main(page).getByRole("button", { name: `Lưu sản phẩm ${SERVO}` });
      await heart.click();
      await expect(heart).toHaveAttribute("aria-pressed", "true");
      await expect(toast(page)).toContainText("Đã lưu sản phẩm");
      await expect(toast(page)).toContainText("sẽ mất khi bạn tải lại hoặc đóng trang");
    });
  }
});

test("says when another tab replaces what this one could not store", async ({ page, context, api, errors }) => {
  addThree(api);
  await openPage(page, `/${slug}`);
  await add(page).click();
  const other = await context.newPage();
  await prepare(other, errors);
  await openPage(other, `/${slug}`);
  await page.evaluate(() => {
    Storage.prototype.setItem = () => {
      throw new DOMException("full", "QuotaExceededError");
    };
  });
  await addCard(page, RELAY).click();
  await expect(count(page)).toHaveText("2");
  await add(other).click();
  await expect(toast(page)).toContainText("Danh sách báo giá vừa đổi ở một tab khác");
});

test.describe("a message", () => {
  test("shows above an open dialog, at the foot of the window, and takes no focus", async ({ page, api }) => {
    addThree(api);
    await openPage(page, `/${slug}`);
    await request(page).click();
    const message = toast(basket(page));
    await expect(message).toHaveText("Đã thêm vào danh sách báo giá");
    await expect(basket(page).getByRole("button", { name: "Đóng" })).toBeFocused();
    const box = async () => (await message.locator("span").boundingBox())!;
    const window = page.viewportSize()!;
    // It comes up from below.
    await expect.poll(async () => Math.round((await box()).y + (await box()).height)).toBe(window.height - 28);
    expect((await box()).x + (await box()).width / 2).toBeCloseTo(window.width / 2, 0);
    // It goes on when the dialog is gone, and ends by itself.
    await page.keyboard.press("Escape");
    await expect(toast(page)).toHaveText("Đã thêm vào danh sách báo giá");
    await expect(page.getByRole("status").filter({ hasText: /\S/ })).toHaveCount(0, { timeout: 9000 });
  });
});

test.describe("saved products", () => {
  test("have a heart that stays, on the page and on cards, in every tab", async ({ page, context, api, errors }) => {
    addThree(api);
    await openPage(page, `/${slug}`);
    const heart = (on: Page, name: string) => main(on).getByRole("button", { name: `Lưu sản phẩm ${name}` });
    for (const name of [SERVO, RELAY]) {
      const outline = await heart(page, name).locator("svg").evaluate((icon) => getComputedStyle(icon).fill);
      await expect(heart(page, name)).toHaveAttribute("aria-pressed", "false");
      await heart(page, name).click();
      await expect(heart(page, name)).toHaveAttribute("aria-pressed", "true");
      await expect(toast(page)).toHaveText("Đã lưu sản phẩm");
      // Filled, not only of another colour.
      expect(outline).toBe("none");
      await expect(heart(page, name).locator("svg")).not.toHaveCSS("fill", "none");
    }
    await page.reload();
    await expect(heart(page, SERVO)).toHaveAttribute("aria-pressed", "true");
    await reactIsReady(page);

    const other = await context.newPage();
    await prepare(other, errors);
    // Its own page shows the heart that the card got.
    await openPage(other, `/${slug}-2`);
    await expect(heart(other, RELAY)).toHaveAttribute("aria-pressed", "true");
    await heart(other, RELAY).click();
    await expect(toast(other)).toHaveText("Đã bỏ lưu sản phẩm");
    await expect(heart(page, RELAY)).toHaveAttribute("aria-pressed", "false");
    await expect(header(page).getByRole("link", { name: "Đã lưu" })).toHaveAttribute("href", "/saved");
  });

  test("are 200 at most, which is said", async ({ page, api }) => {
    api.add(slug, BARE);
    await fill(page, "oks.saved", 200);
    await openPage(page, `/${slug}`);
    const heart = main(page).getByRole("button", { name: `Lưu sản phẩm ${BARE.name}` });
    await heart.click();
    await expect(toast(page)).toContainText("đã đủ 200 sản phẩm");
    await expect(heart).toHaveAttribute("aria-pressed", "false");
  });
});

test.describe("pictures", () => {
  const frame = (page: Page) => page.locator("[data-frame]");
  const strip = (page: Page) => main(page).getByRole("list", { name: "Các ảnh của sản phẩm" });
  const small = (page: Page, name: string) => strip(page).getByRole("button", { name });
  /** On the page, however far that is scrolled. */
  const place = (element: Locator) =>
    element.evaluate((it) => {
      const { x, y, width, height } = it.getBoundingClientRect();
      return { x, y: y + scrollY, width, height };
    });
  const large = (page: Page) => page.getByRole("dialog", { name: SERVO });

  test("a small one takes the place of the main one, and the large one follows", async ({ page, api }) => {
    addThree(api);
    await openPage(page, `/${slug}`);
    await expect(strip(page).getByRole("button")).toHaveCount(3);
    await expect(small(page, "Ảnh 1: Động cơ nhìn từ bên trái")).toHaveAttribute("aria-current", "true");
    // The data has no text for the third one.
    await expect(small(page, `Ảnh 3: ${SERVO}`)).not.toHaveAttribute("aria-current");
    for (const picture of await strip(page).locator("img").all()) await expect(picture).toHaveAttribute("loading", "lazy");

    const before = await place(frame(page));
    await small(page, "Ảnh 2: Trục động cơ").focus();
    await page.keyboard.press("Enter");
    await expect(frame(page).getByRole("img", { name: "Trục động cơ" })).toHaveJSProperty(
      "currentSrc",
      "https://pictures.example/i/servo-2/320.avif",
    );
    await expect(frame(page)).toHaveAccessibleName("Xem ảnh lớn: Trục động cơ");
    await expect(small(page, "Ảnh 2: Trục động cơ")).toHaveAttribute("aria-current", "true");
    await expect(small(page, "Ảnh 1")).not.toHaveAttribute("aria-current");
    expect(await place(frame(page))).toEqual(before);

    await expect(page.locator("dialog img")).toHaveCount(0);
    await frame(page).focus();
    await page.keyboard.press("Enter");
    await expect(large(page).getByRole("img", { name: "Trục động cơ" })).toBeVisible();
    await expect(large(page)).toContainText("Ảnh 2 / 3");
    await expect(large(page).getByRole("img")).toHaveJSProperty("currentSrc", "https://pictures.example/i/servo-2/320.avif");
    // It has come to its place.
    await large(page).evaluate((dialog) => Promise.all(dialog.getAnimations().map(({ finished }) => finished)));
    const next = large(page).getByRole("button", { name: "Ảnh sau" });
    const box = await place(next);
    await next.click();
    await expect(large(page)).toContainText("Ảnh 3 / 3");
    expect(await place(next)).toEqual(box);
    await expect(large(page).getByRole("img", { name: SERVO })).toHaveJSProperty("currentSrc", PICTURES[2]!.url);
    await next.click();
    const first = large(page).getByRole("img", { name: "Động cơ nhìn từ bên trái" });
    await expect(first).toBeVisible();
    await expect(first).toHaveJSProperty("currentSrc", "https://pictures.example/i/servo/640.avif");
    await large(page).getByRole("button", { name: "Ảnh trước" }).click();
    await page.keyboard.press("Escape");
    await expect(large(page)).toBeHidden();
    await expect(frame(page)).toBeFocused();
    await expect(small(page, "Ảnh 3")).toHaveAttribute("aria-current", "true");
  });

  test("the first one is shown when the chosen one is gone", async ({ page, api, site }) => {
    addThree(api);
    await openPage(page, `/${slug}`);
    await add(page).click();
    await small(page, "Ảnh 3").click();
    api.add(slug, { ...COMPLETE, media: PICTURES.slice(0, 2) });
    expect(await site.revalidate(`product:${COMPLETE.id}`)).toBe(204);
    await basketButton(page).click();
    await line(page, SERVO).getByRole("link", { name: SERVO }).click();
    await expect(strip(page).getByRole("button")).toHaveCount(2);
    await expect(frame(page).getByRole("img", { name: "Động cơ nhìn từ bên trái" })).toBeVisible();
  });

  test("a single one has no strip and nothing to go on to", async ({ page, api }) => {
    api.add(slug, { ...COMPLETE, media: PICTURES.slice(0, 1) });
    await openPage(page, `/${slug}`);
    await expect(strip(page)).toHaveCount(0);
    await frame(page).click();
    await expect(large(page).getByRole("img")).toBeVisible();
    await expect(large(page).getByRole("button")).toHaveCount(1);
  });

  for (const width of [320, 390, 768, 1440]) {
    test(`a long strip scrolls by itself at ${width} px`, async ({ page, api }) => {
      await page.setViewportSize({ width, height: 900 });
      const media = Array.from({ length: 12 }, (_, i) => ({ ...PICTURES[0]!, alt: `Góc chụp ${i + 1}` }));
      api.add(slug, { ...COMPLETE, media });
      await openPage(page, `/${slug}`);
      const last = small(page, "Ảnh 12");
      await expect(last).not.toBeInViewport();
      await last.focus();
      await expect(last).toBeInViewport({ ratio: 0.99 });
      expect(await strip(page).evaluate((element) => element.scrollLeft)).toBeGreaterThan(0);
      expect(
        await page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth),
      ).toBe(0);
    });
  }

  test.describe("without JavaScript", () => {
    test.use({ javaScriptEnabled: false });
    test("the first one is there", async ({ page, api }) => {
      addThree(api);
      await page.goto(`/${slug}`);
      const first = frame(page).getByRole("img", { name: "Động cơ nhìn từ bên trái" });
      await expect(first).toBeVisible();
      await expect(first).toHaveAttribute("fetchpriority", "high");
    });
  });
});

test.describe("the ways to reach OKS", () => {
  test("open from each place, with the product where there is one", async ({ page, api }) => {
    addThree(api);
    await page.setViewportSize({ width: 1440, height: 900 });
    await openPage(page, `/${slug}`);
    const openers = [
      { button: header(page).getByRole("button", { name: "Hỗ trợ kỹ thuật" }), sku: false },
      { button: page.getByRole("contentinfo").getByRole("button", { name: "Hỗ trợ kỹ thuật" }), sku: false },
      { button: page.getByRole("button", { name: "Hỗ trợ trực tuyến" }), sku: false },
      { button: main(page).getByRole("button", { name: "Tư vấn" }), sku: true },
    ];
    for (const { button, sku } of openers) {
      await button.focus();
      await page.keyboard.press("Enter");
      await expect(contact(page).getByRole("link", { name: "0912 371 688" })).toHaveAttribute("href", "tel:0912371688");
      await expect(contact(page).getByRole("link", { name: "hvhung@oks.com.vn" })).toBeVisible();
      await expect(contact(page).getByText("MSK060C-0300")).toHaveCount(sku ? 1 : 0);
      await page.keyboard.press("Escape");
      await expect(contact(page)).toBeHidden();
      await expect(button).toBeFocused();
    }
  });
});

test.describe("copying the product code", () => {
  const copy = (page: Page) => main(page).getByRole("button", { name: "Sao chép" });

  test("puts it on the clipboard", async ({ page, context, api }) => {
    await context.grantPermissions(["clipboard-read", "clipboard-write"]);
    addThree(api);
    await openPage(page, `/${slug}`);
    await copy(page).click();
    await expect(toast(page)).toHaveText("Đã sao chép mã MSK060C-0300");
    expect(await page.evaluate(() => navigator.clipboard.readText())).toBe("MSK060C-0300");
  });

  test("says so where the browser does not allow it, as without https", async ({ page, api }) => {
    await page.addInitScript(() => Object.defineProperty(navigator, "clipboard", { value: undefined }));
    addThree(api);
    await openPage(page, `/${slug}`);
    await copy(page).click();
    await expect(toast(page)).toContainText("không cho sao chép");
    await expect(toast(page)).toContainText("MSK060C-0300");
  });
});
