import type { Page } from "@playwright/test";
import { expect, id, openPage, processed, test, widthsOf } from "./stub-api";

/** Pages stay cached for the whole run, so each test has a category of its own. */
let slug: string;

test.beforeEach(async ({ api, site }, { testId }) => {
  slug = `c-${testId}`;
  api.products.clear();
  api.categories.clear();
  api.routes.clear();
  api.failingPaths.clear();
  api.mode = "answering";
  api.addCategory("nhom", { id: id(9000), name: "Nhóm" });
  api.addCategory(slug, { id: id(9001), name: "Van công nghiệp", parent: "nhom" });
  for (let n = 1; n <= 50; n++) api.add(`${slug}-${n}`, { id: id(100 + n), name: nameOf(n), categoryId: id(9001) });
  await site.revalidate("products", "categories");
});

const nameOf = (n: number) => `Hàng ${String(n).padStart(2, "0")}`;
const products = (page: Page) => page.getByRole("main").getByRole("article").getByRole("link", { name: /^Hàng/ });
const pages = (page: Page) => page.getByRole("navigation", { name: "Phân trang" });
const sort = (page: Page) => page.getByRole("combobox", { name: "Sắp xếp" });
/** Links to pages lead to the list, below the name of the category. */
const address = (query: string) => new RegExp(`/${slug}${query.replace("?", "\\?")}(#danh-sach)?$`);
const categories = (page: Page) => page.getByRole("navigation", { name: "Danh mục", exact: true });

/** The list is at the top of the window, a little below its edge. */
async function expectTopOfList(page: Page) {
  await expect.poll(() => page.locator("#danh-sach").evaluate((it) => Math.round(it.getBoundingClientRect().top))).toBe(16);
}

async function expectPage(page: Page, query: string, first: number, size: number) {
  await expect(page).toHaveURL(address(query));
  await expect(products(page)).toHaveCount(size);
  await expect(products(page).first()).toHaveText(nameOf(first));
}

test.describe("without JavaScript", () => {
  test.use({ javaScriptEnabled: false });

  for (const [where, path] of [["a category", () => `/${slug}`], ["all products", () => "/collections/all"]] as const) {
    test(`the links of ${where} lead through every product once`, async ({ page }) => {
      await page.goto(path());
      const seen: string[] = [];
      for (let n = 1; n <= 3; n++) {
        await expect(pages(page).locator('[aria-current="page"]')).toHaveText(String(n));
        seen.push(...(await products(page).allTextContents()));
        if (n < 3) await pages(page).getByRole("link", { name: "Trang sau" }).click();
      }
      expect(seen).toEqual(Array.from({ length: 50 }, (_, i) => nameOf(50 - i)));
      await expect(pages(page).getByRole("link", { name: "Trang sau" })).toHaveCount(0);
    });
  }

  test("the page has one heading, the way to it and the categories around it", async ({ page }) => {
    await page.goto(`/${slug}`);
    await expect(page.getByRole("heading", { level: 1 })).toHaveText(["Van công nghiệp"]);
    const way = page.getByRole("navigation", { name: "Đường dẫn" });
    await expect(way.getByRole("link")).toHaveText(["Trang chủ", "Sản phẩm", "Nhóm"]);
    await expect(categories(page).locator('[aria-current="page"]')).toHaveText("Van công nghiệp");
    await way.getByRole("link", { name: "Nhóm" }).click();
    await expect(page.getByRole("heading", { level: 1 })).toHaveText(["Nhóm"]);
    await expect(categories(page).getByRole("link")).toHaveAccessibleName("Van công nghiệp 50 sản phẩm");
  });

  test("an order is chosen with a button, and starts at page 1", async ({ page }) => {
    await page.goto(`/${slug}?page=2`);
    await sort(page).selectOption({ label: "Tên A – Z" });
    await page.getByRole("button", { name: "Sắp xếp" }).click();
    await expectPage(page, "?sort=name-asc", 1, 24);
    await expect(sort(page)).toHaveValue("name-asc");
    await expectTopOfList(page);
    await pages(page).getByRole("link", { name: "Trang sau" }).click();
    await expectPage(page, "?sort=name-asc&page=2", 25, 24);
    await expectTopOfList(page);
  });

  test("on a phone the categories open and close", async ({ page }) => {
    await page.setViewportSize({ width: 390, height: 844 });
    await page.goto(`/${slug}`);
    await expect(categories(page).getByRole("link")).toHaveCount(0);
    await categories(page).locator("summary").click();
    await expect(categories(page).getByRole("link", { name: "Van công nghiệp" })).toBeVisible();
    await categories(page).locator("summary").click();
    await expect(categories(page).getByRole("link")).toHaveCount(0);
  });
});

test("a move to another page, Back, Forward and a reload show the page of the address", async ({ page }) => {
  await openPage(page, `/${slug}?sort=name-asc`);
  await expectPage(page, "?sort=name-asc", 1, 24);
  await pages(page).getByRole("link", { name: "Trang sau" }).click();
  await expectPage(page, "?sort=name-asc&page=2", 25, 24);
  await pages(page).getByRole("link", { name: "3", exact: true }).click();
  await expectPage(page, "?sort=name-asc&page=3", 49, 2);
  await page.goBack();
  await expectPage(page, "?sort=name-asc&page=2", 25, 24);
  await page.goBack();
  await expectPage(page, "?sort=name-asc", 1, 24);
  await page.goForward();
  await expectPage(page, "?sort=name-asc&page=2", 25, 24);
  await page.reload();
  await expectPage(page, "?sort=name-asc&page=2", 25, 24);
});

test("a product and back again", async ({ page }) => {
  await openPage(page, `/${slug}?page=2`);
  await products(page).first().click();
  await expect(page.getByRole("heading", { level: 1 })).toHaveText(nameOf(26));
  await page.goBack();
  await expectPage(page, "?page=2", 26, 24);
});

test("an open dialog closes when the visitor goes back to another page of the list", async ({ page }) => {
  await openPage(page, `/${slug}`);
  await pages(page).getByRole("link", { name: "Trang sau" }).click();
  await expectPage(page, "?page=2", 26, 24);
  await page.getByRole("banner").getByRole("button", { name: /báo giá/i }).first().click();
  await expect(page.getByRole("dialog")).toBeVisible();
  await page.goBack();
  await expectPage(page, "", 50, 24);
  await expect(page.getByRole("dialog")).toBeHidden();
});

test("the order is chosen with the keyboard, which stays where it is", async ({ page }) => {
  await openPage(page, `/${slug}?page=2`);
  await expect(sort(page).getByRole("option")).toHaveText(["Mới nhất", "Tên A – Z", "Tên Z – A"]);
  await sort(page).focus();
  const { y } = (await sort(page).boundingBox())!;
  await page.keyboard.press("ArrowDown");
  await expectPage(page, "?sort=name-asc", 1, 24);
  await expect(sort(page)).toBeFocused();
  await page.keyboard.press("ArrowDown");
  await expectPage(page, "?sort=name-desc", 50, 24);
  await expect(sort(page)).toBeFocused();
  await expect(sort(page)).toHaveValue("name-desc");
  expect((await sort(page).boundingBox())!.y).toBe(y);
  await page.goBack();
  await expectPage(page, "?sort=name-asc", 1, 24);
  await expect(sort(page)).toHaveValue("name-asc");
});

test("a link to a page leads to the top of the list, Back to where the visitor was", async ({ page }) => {
  await openPage(page, `/${slug}`);
  const next = pages(page).getByRole("link", { name: "Trang sau" });
  await next.scrollIntoViewIfNeeded();
  const before = await page.evaluate(() => scrollY);
  await next.click();
  await expectPage(page, "?page=2", 26, 24);
  await expectTopOfList(page);
  await expect(page.getByText("Hiển thị 25–48 / 50 sản phẩm")).toBeVisible();
  await page.goBack();
  await expectPage(page, "", 50, 24);
  await expect.poll(() => page.evaluate(() => scrollY)).toBe(before);
});

test("a category without products says so, and leads to others", async ({ page, api, site }) => {
  api.addCategory("trong", { id: id(9002), name: "Đang trống", parent: "nhom" });
  await site.revalidate("categories");
  // A phone, where the categories are closed otherwise.
  await page.setViewportSize({ width: 390, height: 844 });
  await openPage(page, "/trong");
  const main = page.getByRole("main");
  await expect(main.getByRole("heading", { name: "Danh mục chưa có sản phẩm" })).toBeVisible();
  await expect(sort(page)).toHaveCount(0);
  await expect(categories(page).getByRole("link", { name: "Van công nghiệp" })).toBeVisible();
  await expect(main.getByRole("link", { name: "Xem tất cả sản phẩm" })).toHaveAttribute("href", "/collections/all");
  await main.getByRole("button", { name: "Liên hệ OKS" }).click();
  await expect(page.getByRole("dialog")).toBeVisible();
});

test("an empty category leads to those next to it, not to the empty ones below", async ({ page, api, site }) => {
  api.addCategory("cha", { id: id(9003), name: "Cha trống", parent: "nhom" });
  api.addCategory("con", { id: id(9004), name: "Con trống", parent: "cha" });
  await site.revalidate("categories");
  await openPage(page, "/cha");
  await expect(categories(page).getByRole("heading", { level: 3 })).toHaveText("Danh mục cùng cấp");
  await expect(categories(page).getByRole("link")).toHaveText(["Van công nghiệp", "Cha trống"]);
  await expect(categories(page).locator('[aria-current="page"]')).toHaveText("Cha trống");
});

test("a change of the page or the order is announced, once", async ({ page }) => {
  await openPage(page, `/${slug}`);
  const status = page.locator("[data-list-status]");
  /** What Next.js says: the heading when it is another one, or the title when that is there in time. */
  const route = () => page.evaluate(() => document.querySelector("next-route-announcer")?.shadowRoot?.textContent);
  await expect(status).toHaveAttribute("role", "status");
  await expect(status).toBeEmpty();
  // The same element all the time: a new one is not announced.
  await status.evaluate((it) => it.setAttribute("data-first", ""));
  await pages(page).getByRole("link", { name: "Trang sau" }).click();
  await expect(status).toHaveText("Trang 2, sắp xếp: Mới nhất");
  await sort(page).selectOption({ label: "Tên A – Z" });
  await expect(status).toHaveText("Trang 1, sắp xếp: Tên A – Z");
  expect(await route()).toBe("");
  // Next.js names the page, and only the order is left to say.
  await page.goBack();
  await expect.poll(route).toBe("Van công nghiệp - Trang 2");
  await expect(status).toHaveText("sắp xếp: Mới nhất");
  await page.goBack();
  await expect.poll(route).toBe("Van công nghiệp");
  await expect(status).toHaveText("Trang 1, sắp xếp: Mới nhất");
  await expect(status).toHaveAttribute("data-first", "");
});

test("another list is announced by its name only", async ({ page }) => {
  await openPage(page, `/${slug}`);
  const status = page.locator("[data-list-status]");
  const route = () => page.evaluate(() => document.querySelector("next-route-announcer")?.shadowRoot?.textContent);
  await pages(page).getByRole("link", { name: "Trang sau" }).click();
  await expect(status).not.toBeEmpty();
  await page.getByRole("navigation", { name: "Đường dẫn" }).getByRole("link", { name: "Sản phẩm" }).click();
  await expect.poll(route).toBe("Tất cả sản phẩm");
  await expect(status).toBeEmpty();
  await pages(page).getByRole("link", { name: "Trang sau" }).click();
  await expect(status).toHaveText("Trang 2, sắp xếp: Mới nhất");
  await products(page).first().click();
  await expect.poll(route).toBe(nameOf(26));
  await expect(status).toBeEmpty();
  await page.goBack();
  await expect.poll(route).toBe("Tất cả sản phẩm - Trang 2");
  await expect(status).toBeEmpty();
});

test("an order that never came does not take the focus on a later page", async ({ page }) => {
  await openPage(page, `/${slug}`);
  await page.route(/sort=name-asc/, () => {});
  await sort(page).selectOption({ label: "Tên A – Z" });
  await products(page).first().click();
  await expect(page.getByRole("heading", { level: 1 })).toHaveText(nameOf(50));
  await page.getByRole("banner").getByRole("link", { name: "Sản phẩm", exact: true }).click();
  await expect(page.getByRole("heading", { level: 1 })).toHaveText("Tất cả sản phẩm");
  await expect(sort(page)).toBeVisible();
  await page.waitForTimeout(300);
  await expect(sort(page)).not.toBeFocused();
});

for (const width of [320, 390, 768, 1440]) {
  test(`nothing is wider than a screen of ${width} px, in the middle of a long list`, async ({ page, api, site }) => {
    // Without a space to break at, as in a list of types.
    const long = "Biến-tần-ABB/Siemens/Schneider/Mitsubishi/Yaskawa/Danfoss-ACS880-01-246A-3-và-phụ-kiện";
    api.addCategory("nhom", { id: id(9000), name: `Nhóm ${long}` });
    api.addCategory(slug, { id: id(9001), name: long, parent: "nhom" });
    api.addCategory(`${slug}-canh`, { id: id(9005), name: `${long} khác`, parent: "nhom" });
    for (let n = 1; n <= 250; n++) {
      api.add(`${slug}-${n}`, { id: id(100 + n), name: `Hàng ${long} ${n}`, categoryId: id(9001) });
    }
    await site.revalidate("products", "categories");
    await page.setViewportSize({ width, height: 800 });
    await page.goto(`/${slug}?page=5`);
    await expect(pages(page).getByRole("link")).toHaveText(["Trước", "1", "4", "5", "6", "11", "Sau"]);
    const overflow = () => page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth);
    expect(await overflow()).toBe(0);
    if (width <= 640) await categories(page).locator("summary").click();
    await expect(categories(page).getByRole("link", { name: `${long} khác` })).toBeVisible();
    expect(await overflow()).toBe(0);
  });
}

test("the pictures of the first row load at once, the others when they are near", async ({ page, api, site }) => {
  for (let n = 1; n <= 50; n++) {
    api.add(`${slug}-${n}`, { id: id(100 + n), name: nameOf(n), categoryId: id(9001), media: [processed(`h${n}`, 800, 600)] });
  }
  await site.revalidate("products", "categories");
  await page.goto(`/${slug}`);
  const loading = await page.getByRole("article").locator("picture img").evaluateAll((all) => all.map((it) => it.getAttribute("loading")));
  expect(loading).toEqual([...Array(3).fill("eager"), ...Array(21).fill("lazy")]);
});

test("the pictures are drawn as wide as the page says", async ({ page, api, site }) => {
  const shapes = [[1000, 1000], [1280, 500], [600, 900], [800, 600]] as const;
  for (let n = 1; n <= 50; n++) {
    const [width, height] = shapes[n % 4]!;
    api.add(`${slug}-${n}`, { id: id(100 + n), name: nameOf(n), categoryId: id(9001), media: [processed(`k${n}`, width, height)] });
  }
  await site.revalidate("products", "categories");
  await page.goto(`/${slug}`);
  for (const width of [320, 390, 640, 641, 768, 1000, 1001, 1250, 1251, 1423, 1424, 1920]) {
    await page.setViewportSize({ width, height: 900 });
    for (const [i, { said, drawn }] of (await widthsOf(page, "article picture img")).slice(0, 4).entries()) {
      const where = `card ${i} at ${width} px`;
      expect(said, where).toBeGreaterThan(drawn - 2);
      expect(said, where).toBeLessThan(drawn + 16);
    }
  }
});
