import type { Page } from "@playwright/test";
import { expect, id, openPage, test } from "./stub-api";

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
const address = (query: string) => new RegExp(`/${slug}${query.replace("?", "\\?")}$`);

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
    const categories = page.getByRole("navigation", { name: "Danh mục", exact: true });
    await expect(categories.locator('[aria-current="page"]')).toHaveText("Van công nghiệp");
    await way.getByRole("link", { name: "Nhóm" }).click();
    await expect(categories).toHaveText("Van công nghiệp (50)");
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
