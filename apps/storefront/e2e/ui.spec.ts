import type { Page } from "@playwright/test";
import { COMPLETE, expect, test } from "./stub-api";

/** e2e/pages/ui-page: only the build of these tests has it. */
const UI_PAGE = "/ui-page";

/** Opens a page and waits until React answers to its buttons: a key pressed before that does nothing. */
async function openPage(page: Page, address: string): Promise<void> {
  await page.goto(address);
  await page.waitForFunction(() =>
    [...document.querySelectorAll("main button")].every((button) =>
      Object.keys(button).some((key) => key.startsWith("__reactProps$")),
    ),
  );
}

const form = (page: Page) => page.getByRole("dialog", { name: "Yêu cầu tư vấn" });
const opener = (page: Page) => page.getByRole("button", { name: "Mở biểu mẫu" });
const closeButton = (page: Page) => page.getByRole("dialog").getByRole("button", { name: "Đóng" });
const scrollY = (page: Page) => page.evaluate(() => window.scrollY);

/** Turns the wheel over the edge of the page and says how far that moved it. */
async function scrolledByWheel(page: Page): Promise<number> {
  const before = await scrollY(page);
  await page.mouse.move(3, 300);
  await page.mouse.wheel(0, 200);
  await page.waitForTimeout(300);
  return (await scrollY(page)) - before;
}

test.describe("a dialog", () => {
  test.beforeEach(({ page }) => openPage(page, UI_PAGE));

  test("takes the focus, keeps it, and gives it back after Escape, each time", async ({ page }) => {
    await expect(form(page)).toBeHidden();
    for (let i = 0; i < 2; i++) {
      await opener(page).focus();
      await page.keyboard.press("Enter");
      await expect(form(page)).toBeVisible();
      await expect(closeButton(page)).toBeFocused();
      // After the last control the browser goes on to its own bar, never to the page behind.
      for (let tab = 0; tab < 40; tab++) {
        await page.keyboard.press("Tab");
        expect(await page.evaluate(() => document.activeElement!.closest("main > :not(dialog)"))).toBeNull();
      }
      await page.keyboard.press("Escape");
      await expect(form(page)).toBeHidden();
      await expect(opener(page)).toBeFocused();
    }
  });

  test("closes with its button and keeps what was typed", async ({ page }) => {
    await opener(page).click();
    await page.getByRole("textbox", { name: "Email" }).fill("a@b.vn");
    await closeButton(page).click();
    await expect(form(page)).toBeHidden();
    await expect(opener(page)).toBeFocused();
    await opener(page).click();
    await expect(page.getByRole("textbox", { name: "Email" })).toHaveValue("a@b.vn");
  });

  test("closes with a click on the backdrop, not with one that began inside", async ({ page }) => {
    await opener(page).click();
    const box = (await form(page).boundingBox())!;
    await page.mouse.click(box.x + 8, box.y + 8);
    await expect(form(page)).toBeVisible();

    // Someone who selects text often lets go of the button outside.
    await page.mouse.move(box.x + 60, box.y + 40);
    await page.mouse.down();
    await page.mouse.move(5, 5);
    await page.mouse.up();
    await expect(form(page)).toBeVisible();

    // Nor with one that ends inside.
    await page.mouse.move(5, 5);
    await page.mouse.down();
    await page.mouse.move(box.x + 60, box.y + 40);
    await page.mouse.up();
    await expect(form(page)).toBeVisible();

    await page.mouse.click(5, 5);
    await expect(form(page)).toBeHidden();
    await expect(opener(page)).toBeFocused();
  });

  test("holds the page until the last one is closed", async ({ page }) => {
    const open = (name: string) => page.getByRole("button", { name }).click();
    const dialog = (name: string) => page.getByRole("dialog", { name });
    // One on top of the other.
    await open("Mở hộp tạm");
    await open("Mở thêm");
    await expect(dialog("Hộp thứ hai")).toBeVisible();
    await page.keyboard.press("Escape");
    await expect(dialog("Hộp thứ hai")).toBeHidden();
    await expect(dialog("Hộp tạm")).toBeVisible();
    expect(await scrolledByWheel(page)).toBe(0);

    // One in place of the other, which leaves the page at the same moment.
    await open("Đổi sang ảnh");
    await expect(dialog("Động cơ Servo")).toBeVisible();
    await expect(dialog("Hộp tạm")).toHaveCount(0);
    expect(await scrolledByWheel(page)).toBe(0);
    await page.keyboard.press("Escape");
    await expect(dialog("Động cơ Servo")).toBeHidden();
    await expect(page.getByRole("button", { name: "Mở hộp tạm" })).toBeFocused();
    expect(await scrolledByWheel(page)).toBeGreaterThan(0);

    // One that is taken out of the page while open.
    await page.evaluate(() => scrollTo({ top: 0, behavior: "instant" }));
    await open("Mở hộp tạm");
    await open("Gỡ hộp");
    await expect(page.getByRole("dialog")).toHaveCount(0);
    expect(await scrolledByWheel(page)).toBeGreaterThan(0);
  });

  test("gives the focus back when it is taken out of the page while open", async ({ page }) => {
    const button = page.getByRole("button", { name: "Mở hộp tạm" });
    await button.click();
    await page.getByRole("button", { name: "Gỡ hộp" }).click();
    await expect(page.getByRole("dialog")).toHaveCount(0);
    await expect(button).toBeFocused();
  });

  for (const width of [390, 1440]) {
    test(`scrolls long content inside, and not the page behind, at ${width} px`, async ({ page }) => {
      await page.setViewportSize({ width, height: 700 });
      await page.evaluate(() => scrollTo({ top: 40, behavior: "instant" }));
      await opener(page).click();
      const box = (await form(page).boundingBox())!;
      expect(box.x).toBeGreaterThanOrEqual(0);
      expect(box.x + box.width).toBeLessThanOrEqual(width);
      expect(box.y).toBeGreaterThanOrEqual(0);
      expect(box.y + box.height).toBeLessThanOrEqual(700);

      const last = page.getByRole("button", { name: "Gửi yêu cầu" });
      await expect(last).not.toBeInViewport();
      await page.mouse.move(width / 2, 350);
      // More than the content has: the rest must not reach the page.
      for (let i = 0; i < 5; i++) await page.mouse.wheel(0, 1500);
      await expect(last).toBeInViewport({ ratio: 1 });
      await expect(closeButton(page)).toBeInViewport({ ratio: 1 });
      await page.mouse.move(3, 3);
      await page.mouse.wheel(0, 500);
      await page.waitForTimeout(300);
      expect(await scrollY(page)).toBe(40);
      expect(await form(page).evaluate((element) => element.scrollWidth - element.clientWidth)).toBe(0);

      await page.keyboard.press("Escape");
      await expect(form(page)).toBeHidden();
      expect(await scrollY(page)).toBe(40);
      await page.mouse.wheel(0, 300);
      await expect.poll(() => scrollY(page)).toBeGreaterThan(40);
    });
  }

  test("has more room for a picture", async ({ page }) => {
    await page.setViewportSize({ width: 1440, height: 900 });
    await opener(page).click();
    const { width } = (await form(page).boundingBox())!;
    await page.keyboard.press("Escape");
    await page.getByRole("button", { name: "Mở ảnh" }).click();
    const picture = page.getByRole("dialog", { name: "Động cơ Servo" });
    expect((await picture.boundingBox())!.width).toBeGreaterThan(width);
  });
});

test("a dialog holds the page in a browser without :has(), too", async ({ page }) => {
  await page.route(/\.css(\?|$)/, async (route) => {
    const response = await route.fetch();
    await route.fulfill({ response, body: (await response.text()).replaceAll(":has(", ":unknown(") });
  });
  await openPage(page, UI_PAGE);
  await opener(page).click();
  await expect(form(page)).toBeVisible();
  expect(await scrolledByWheel(page)).toBe(0);
});

test("a field that is wrong says so, together with its hint", async ({ page }) => {
  await openPage(page, UI_PAGE);
  await opener(page).click();
  const email = page.getByRole("textbox", { name: "Email" });
  await expect(email).toHaveAccessibleDescription("OKS chỉ dùng để trả lời.");
  await page.getByRole("button", { name: "Gửi yêu cầu" }).click();
  await expect(email).toHaveAccessibleDescription("OKS chỉ dùng để trả lời. Nhập email để OKS trả lời.");
  await expect(email).toHaveAttribute("aria-invalid", "true");
  await page.getByText("Lĩnh vực").click();
  await expect(page.getByRole("combobox", { name: "Lĩnh vực" })).toBeFocused();
});

test.describe("a quantity", () => {
  const less = (page: Page) => page.getByRole("button", { name: "Giảm số lượng" });
  const more = (page: Page) => page.getByRole("button", { name: "Tăng số lượng" });

  test("of the product page counts up and down and stays in its limits", async ({ page, api }, { testId }) => {
    api.add(`p-${testId}`, COMPLETE);
    await openPage(page, `/p-${testId}`);
    const field = page.getByRole("spinbutton", { name: "Số lượng" });
    await expect(field).toHaveValue("1");
    await expect(less(page)).toBeDisabled();
    // Whoever clicks it once too often must not end up with selected text.
    const box = (await less(page).boundingBox())!;
    await page.mouse.dblclick(box.x + box.width / 2, box.y + box.height / 2);
    expect(await page.evaluate(() => String(getSelection()))).toBe("");
    await more(page).click();
    await more(page).click();
    await expect(field).toHaveValue("3");
    await less(page).click();
    await expect(field).toHaveValue("2");

    await field.fill("9998");
    await more(page).click();
    await expect(field).toHaveValue("9999");
    await expect(more(page)).toBeDisabled();
    await expect(less(page)).toBeEnabled();
  });

  test("may be typed; what is no quantity becomes one when the field is left", async ({ page }) => {
    await openPage(page, UI_PAGE);
    const field = page.getByRole("spinbutton", { name: "số lượng của Servo" });
    const received = page.getByRole("status");
    await field.press("ControlOrMeta+a");
    await field.press("Delete");
    await expect(field).toHaveValue("");
    // Nobody is told of a quantity that is none.
    await expect(received).toHaveText("Đã nhận: 5");
    await field.pressSequentially("25");
    await expect(field).toHaveValue("25");
    await expect(received).toHaveText("Đã nhận: 25");

    for (const [typed, settled] of [["", 1], ["99999", 9999], ["0", 1], ["-5", 1], ["2.9", 2], ["1e", 1], ["007", 7]]) {
      await field.press("ControlOrMeta+a");
      await field.press("Delete");
      await field.pressSequentially(String(typed));
      await field.blur();
      await expect(field).toHaveValue(String(settled));
      await expect(received).toHaveText(`Đã nhận: ${settled}`);
    }
  });

  /** Lets the scripts of the page wait until the returned function is called. */
  async function holdScripts(page: Page): Promise<() => void> {
    let release = () => {};
    const released = new Promise<void>((resolve) => (release = resolve));
    await page.route(/\.js(\?|$)/, async (route) => {
      await released;
      await route.continue();
    });
    return release;
  }

  test("typed before the scripts have loaded counts", async ({ page }) => {
    const release = await holdScripts(page);
    await page.goto(UI_PAGE, { waitUntil: "commit" });
    const field = page.getByRole("spinbutton");
    await field.fill("7");
    release();
    await expect(page.getByRole("status")).toHaveText("Đã nhận: 7");
    await expect(field).toHaveValue("7");
    await page.getByRole("button", { name: "Tăng số lượng" }).click();
    await expect(field).toHaveValue("8");
  });

  for (const [typed, settled] of [["99999", "9999"], ["", "1"]] as const) {
    test(`"${typed}", typed and left before the scripts have loaded, becomes ${settled}`, async ({ page }) => {
      const release = await holdScripts(page);
      await page.goto(UI_PAGE, { waitUntil: "commit" });
      const field = page.getByRole("spinbutton");
      await field.fill(typed);
      await field.blur();
      release();
      await expect(page.getByRole("status")).toHaveText(`Đã nhận: ${settled}`);
      await expect(field).toHaveValue(settled);
    });
  }

  test("does not change with the wheel, which scrolls the page; the arrow keys change it", async ({ page }) => {
    await openPage(page, UI_PAGE);
    const field = page.getByRole("spinbutton");
    await field.click();
    await field.press("ArrowUp");
    await expect(field).toHaveValue("6");
    await field.hover();
    await page.mouse.wheel(0, 200);
    await expect.poll(() => scrollY(page)).toBeGreaterThan(0);
    await expect(field).toHaveValue("6");
    await expect(page.getByRole("status")).toHaveText("Đã nhận: 6");
  });

  test("being typed gives way to a button and to a change from outside", async ({ page }) => {
    await openPage(page, UI_PAGE);
    const field = page.getByRole("spinbutton");
    const received = page.getByRole("status");
    // Not a real click: a tap leaves the focus in the field on some phones.
    const press = (name: string) =>
      page.getByRole("button", { name }).evaluate((button) => (button as HTMLButtonElement).click());
    await field.fill("25");
    await press("Tăng số lượng");
    await expect(field).toHaveValue("26");
    await expect(received).toHaveText("Đã nhận: 26");

    await field.fill("");
    await press("Tăng số lượng");
    await expect(field).toHaveValue("2");

    await field.fill("");
    await press("Đặt lại 8");
    await expect(field).toBeFocused();
    await expect(field).toHaveValue("8");
    await field.blur();
    await expect(field).toHaveValue("8");
    await expect(received).toHaveText("Đã nhận: 8");
  });
});
