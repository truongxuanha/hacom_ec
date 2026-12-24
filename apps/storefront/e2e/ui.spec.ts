import type { Page } from "@playwright/test";
import { COMPLETE, expect, test } from "./stub-api";

/** e2e/pages/ui-page: only the build of these tests has it. */
const UI_PAGE = "/ui-page";

const form = (page: Page) => page.getByRole("dialog", { name: "Yêu cầu tư vấn" });
const opener = (page: Page) => page.getByRole("button", { name: "Mở biểu mẫu" });
const closeButton = (page: Page) => page.getByRole("dialog").getByRole("button", { name: "Đóng" });
const scrollY = (page: Page) => page.evaluate(() => window.scrollY);

test.describe("a dialog", () => {
  test.beforeEach(({ page }) => page.goto(UI_PAGE));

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

    await page.mouse.click(5, 5);
    await expect(form(page)).toBeHidden();
    await expect(opener(page)).toBeFocused();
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

test("a field that is wrong says so, together with its hint", async ({ page }) => {
  await page.goto(UI_PAGE);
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
    await page.goto(`/p-${testId}`);
    const field = page.getByRole("spinbutton", { name: "Số lượng" });
    await expect(field).toHaveValue("1");
    await expect(less(page)).toBeDisabled();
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
    await page.goto(UI_PAGE);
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
});
