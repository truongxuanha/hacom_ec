import type { Page } from "@playwright/test";
import type { FakeApi } from "../tests/production/fake-api";
import { BARE, COMPLETE, expect, id, LONG, processed, test } from "./stub-api";

/** Pages stay cached for the whole run, so each test has a slug of its own. */
let slug: string;

test.beforeEach(({ api }, { testId }) => {
  slug = `p-${testId}`;
  api.products.clear();
  api.routes.clear();
  api.failingPaths.clear();
  api.mode = "answering";
  api.takeRequests();
});

const main = (page: Page) => page.getByRole("main");
const breadcrumb = (page: Page) => page.getByRole("navigation", { name: "Đường dẫn" });
const specifications = (page: Page) => page.locator("#thong-so");

const OTHER = "Sản phẩm khác";
const related = (page: Page) => page.locator("#san-pham-lien-quan").getByRole("link", { name: OTHER, exact: true });

/** A product with everything at `slug`, and another one that its page leads to. */
function addTwo(api: FakeApi): string {
  const other = `${slug}-2`;
  api.add(slug, COMPLETE);
  api.add(other, { id: id(50), name: OTHER, categoryId: COMPLETE.categoryId });
  return other;
}

async function expectPage(page: Page, address: string, name: string) {
  await expect(page).toHaveURL(new RegExp(`/${address}$`));
  await expect(page.getByRole("heading", { level: 1 })).toHaveText(name);
}

/** The number of times the browser has loaded a page from now on; moves inside the application do not count. */
function countLoads(page: Page): () => number {
  let loads = 0;
  page.on("load", () => loads++);
  return () => loads;
}

test.describe("without JavaScript", () => {
  test.use({ javaScriptEnabled: false });

  test("a product with everything can be read, and every link is one", async ({ page, api }) => {
    api.add(slug, COMPLETE);
    api.add("san-pham-khac", { id: id(50), name: "Sản phẩm khác", categoryId: COMPLETE.categoryId });
    await page.goto(`/${slug}`);

    await expect(page.getByRole("heading", { level: 1 })).toHaveText([COMPLETE.name]);
    await expect(breadcrumb(page).getByRole("link")).toHaveText([
      "Trang chủ",
      "Sản phẩm",
      ...COMPLETE.breadcrumb!.map(({ name }) => name),
    ]);
    await expect(breadcrumb(page).getByRole("link").last()).toHaveAttribute("href", `/${COMPLETE.breadcrumb![1]!.slug}`);
    await expect(breadcrumb(page).locator('[aria-current="page"]')).toHaveText(COMPLETE.name);

    await expect(main(page).getByText("Mã sản phẩm: MSK060C-0300")).toBeVisible();
    await expect(main(page).getByText("Dòng tóm tắt thứ nhất.")).toBeVisible();
    await expect(main(page).getByText("1.250.000 ₫")).toBeVisible();
    await expect(main(page).locator("strong", { hasText: "Liên hệ báo giá" })).toHaveCount(0);

    const description = page.locator("#mo-ta");
    await expect(description.getByRole("heading")).toHaveText(["Mô tả sản phẩm", "Giới thiệu", "Đặc điểm", "Ghi chú"]);
    await expect(description.locator("sup")).toHaveText("-3");
    await expect(description.getByRole("link", { name: "Liên kết ngoài" })).toHaveAttribute("href", "https://example.com/x");

    await expect(specifications(page).getByRole("term")).toHaveText([
      "Mã sản phẩm",
      "Thương hiệu",
      "Danh mục",
      "Điện áp",
      "Công suất",
    ]);
    await expect(specifications(page).getByRole("definition")).toHaveText([
      "MSK060C-0300",
      "Bosch Rexroth",
      COMPLETE.breadcrumb![1]!.name,
      "220 V",
      "750 W",
    ]);
    await expect(specifications(page).getByText("Thông số chi tiết sẽ được bổ sung")).toHaveCount(0);

    const document = page.locator("#tai-lieu").getByRole("link");
    await expect(document).toContainText("Hướng dẫn lắp đặt");
    await expect(document).toHaveAttribute("href", "https://example.com/huong-dan.pdf");

    const related = page.getByRole("region", { name: "Sản phẩm liên quan" });
    await expect(related.getByRole("link", { name: "Sản phẩm khác", exact: true })).toHaveAttribute("href", "/san-pham-khac");
    await expect(related.getByRole("link", { name: "Xem cùng danh mục" })).toHaveAttribute(
      "href",
      `/${COMPLETE.breadcrumb![1]!.slug}`,
    );
  });

  test("the category menu opens, and so does a group in it", async ({ page, api }) => {
    api.add(slug, BARE);
    await page.goto(`/${slug}`);
    const child = page.getByRole("link", { name: "Dụng cụ dùng Điện" });
    await expect(child).toBeHidden();
    await page.getByRole("button", { name: "Danh mục sản phẩm" }).click();
    await page.getByText("Dụng cụ Cơ & Điện (Tools)").locator("visible=true").first().click();
    await expect(child).toBeVisible();
    await expect(child).toHaveAttribute("href", "/dung-cu-dung-dien");
    await expect(page.getByRole("link", { name: "Xem tất cả Dụng cụ Cơ & Điện (Tools)" })).toHaveAttribute(
      "href",
      "/dung-cu-co-dien-tools",
    );
  });

  test("the search box is a form that leads to the search page", async ({ page, api, errors }) => {
    api.add(slug, BARE);
    await page.goto(`/${slug}`);
    await page.getByRole("searchbox", { name: "Tìm kiếm thiết bị" }).fill("vòng bi");
    await page.getByRole("button", { name: "Tìm kiếm" }).click();
    await expect(page).toHaveURL(/\/search\?q=v%C3%B2ng\+bi$/);
    // There is no such page yet, which the browser reports.
    expect(errors.splice(0)).toEqual([expect.stringContaining("404")]);
  });
});

test.describe("what is missing leaves no trace", () => {
  test("a product that only has a name", async ({ page, api }) => {
    api.add(slug, BARE);
    await page.goto(`/${slug}`);

    await expect(breadcrumb(page)).toHaveText(`Trang chủSản phẩm${BARE.name}`);
    await expect(main(page).getByText("Mã sản phẩm")).toHaveCount(0);
    await expect(main(page).getByRole("button", { name: "Sao chép" })).toHaveCount(0);
    await expect(main(page).getByText("Thương hiệu")).toHaveCount(0);
    await expect(main(page).getByText("Danh mục")).toHaveCount(0);
    await expect(specifications(page).getByRole("term")).toHaveCount(0);
    await expect(specifications(page)).toContainText("Thông số chi tiết sẽ được bổ sung khi có dữ liệu đã xác minh.");
    await expect(page.locator("#mo-ta")).toContainText("Thông tin chi tiết đang được cập nhật.");
    await expect(main(page).locator("strong", { hasText: "Liên hệ báo giá" })).toBeVisible();

    const jump = page.getByRole("navigation", { name: "Nội dung chi tiết" });
    await expect(jump.getByRole("link")).toHaveText(["Mô tả sản phẩm", "Thông số kỹ thuật"]);
    await expect(page.locator("#tai-lieu, #san-pham-lien-quan")).toHaveCount(0);
    // Nothing to enlarge.
    await expect(main(page).getByRole("button", { name: "Xem ảnh lớn" })).toHaveCount(0);
    expect(await main(page).innerText()).not.toMatch(/null|undefined|NaN/);
  });

  const without = (key: string, change: Partial<typeof COMPLETE>, terms: string[]) =>
    test(`no ${key}`, async ({ page, api }) => {
      api.add(slug, { ...COMPLETE, ...change });
      await page.goto(`/${slug}`);
      await expect(specifications(page).getByRole("term")).toHaveText([...terms, "Điện áp", "Công suất"]);
      await expect(main(page).getByRole("button", { name: "Sao chép" })).toHaveCount(key === "SKU" ? 0 : 1);
      await expect(main(page).getByText("Bosch Rexroth", { exact: true })).toHaveCount(key === "brand" ? 0 : 2);
      await expect(breadcrumb(page).getByRole("link")).toHaveCount(key === "category" ? 2 : 4);
    });
  without("brand", { brand: null }, ["Mã sản phẩm", "Danh mục"]);
  without("SKU", { variants: [{ ...COMPLETE.variants![0]!, sku: null }] }, ["Thương hiệu", "Danh mục"]);
  without("category", { categoryId: null, breadcrumb: [] }, ["Mã sản phẩm", "Thương hiệu"]);

  test("the frame without a picture is as large as the one with a picture", async ({ page, api }) => {
    const frame = page.locator("[data-frame]").first();
    api.add(slug, { ...COMPLETE, media: COMPLETE.media!.slice(0, 1) });
    api.add(`${slug}-2`, { ...COMPLETE, media: [] });
    await page.goto(`/${slug}`);
    const box = await frame.boundingBox();
    await page.goto(`/${slug}-2`);
    expect(await frame.boundingBox()).toEqual(box);
    await expect(frame.getByRole("img")).toHaveAttribute("src", "/assets/logo.jpg");
  });
});

test("a document has the height and the icon position of the prototype", async ({ page, api }) => {
  api.add(slug, COMPLETE);
  await page.goto(`/${slug}`);
  const row = main(page).getByRole("link", { name: "Hướng dẫn lắp đặt" });
  const box = (await row.boundingBox())!;
  const icon = (await row.locator("svg").first().boundingBox())!;
  expect(box.height).toBeCloseTo(52.4, 0);
  expect(icon.y - box.y).toBeCloseTo(13, 0);
});

test("one h1, no heading level left out, landmarks and a way past the header", async ({ page, api }) => {
  api.add(slug, COMPLETE);
  api.add("san-pham-khac", { id: id(50), name: "Sản phẩm khác", categoryId: COMPLETE.categoryId });
  await page.goto(`/${slug}`);
  const levels = await page.getByRole("heading").evaluateAll((all) => all.map(({ tagName }) => Number(tagName[1])));
  expect(levels.filter((level) => level === 1)).toHaveLength(1);
  expect(levels[0]).toBe(1);
  for (const [i, level] of levels.entries()) if (i > 0) expect(level - levels[i - 1]!).toBeLessThanOrEqual(1);
  for (const landmark of ["banner", "main", "contentinfo", "search"] as const) {
    await expect(page.getByRole(landmark)).toHaveCount(1);
  }

  await page.keyboard.press("Tab");
  const skip = page.getByRole("link", { name: "Đến nội dung chính" });
  await expect(skip).toBeFocused();
  await expect(skip).toBeInViewport();
  await page.keyboard.press("Enter");
  await page.keyboard.press("Tab");
  await expect(breadcrumb(page).getByRole("link").first()).toBeFocused();
});

test("the category menu works with the keyboard", async ({ page, api }) => {
  api.add(slug, BARE);
  await page.goto(`/${slug}`);
  const button = page.getByRole("button", { name: "Danh mục sản phẩm" });
  await button.focus();
  await page.keyboard.press("Enter");
  await page.keyboard.press("Tab");
  await expect(page.locator("summary").first()).toBeFocused();
  await page.keyboard.press("Enter");
  await page.keyboard.press("Tab");
  await expect(page.getByRole("link", { name: "Xem tất cả Thiết bị Điện & Tự động hóa" })).toBeFocused();
  await page.keyboard.press("Escape");
  await expect(page.locator("summary").first()).toBeHidden();
  await expect(button).toBeFocused();
});

test.describe("in a browser without popover, the category menu", () => {
  /** Takes from the page what such a browser does not understand. Its styles then ask for a feature that is missing. */
  test.beforeEach(async ({ page, api }) => {
    await page.route(/^http:/, async (route) => {
      const type = route.request().resourceType();
      if (type !== "document" && type !== "stylesheet") return route.fallback();
      const response = await route.fetch();
      const text = await response.text();
      const body = text.replaceAll(/ popover(target)?="/gi, ' data-unknown$1="').replaceAll(":popover-open", ":unknown");
      expect(body).not.toBe(text);
      await route.fulfill({ response, body });
    });
    api.add(slug, BARE);
  });

  const open = (page: Page) => page.getByRole("link", { name: "Danh mục sản phẩm" });
  const close = (page: Page) => page.getByRole("link", { name: "Đóng danh mục" });
  const group = (page: Page) => page.locator("summary").first();

  for (const width of [390, 768, 1440]) {
    test(`is closed, opens below the bar and closes again at ${width} px`, async ({ page }) => {
      await page.setViewportSize({ width, height: 800 });
      await page.goto(`/${slug}`);
      await expect(group(page)).toBeHidden();
      await expect(page.getByRole("button", { name: "Danh mục sản phẩm" })).toBeHidden();

      await open(page).click();
      await expect(group(page)).toBeInViewport();
      const button = (await open(page).boundingBox())!;
      const menu = (await page.locator("#danh-muc-san-pham").boundingBox())!;
      expect(menu.x).toBeCloseTo(button.x, 0);
      expect(menu.y).toBeCloseTo(button.y + button.height + 2, 0);
      await group(page).click();
      await expect(page.getByRole("link", { name: "Xem tất cả Thiết bị Điện & Tự động hóa" })).toBeVisible();

      await close(page).click();
      await expect(group(page)).toBeHidden();
      await expect(open(page)).toBeInViewport();
    });
  }

  test("works with the keyboard", async ({ page }) => {
    await page.goto(`/${slug}`);
    await open(page).focus();
    await page.keyboard.press("Enter");
    await page.keyboard.press("Tab");
    await expect(close(page)).toBeFocused();
    await page.keyboard.press("Tab");
    await expect(group(page)).toBeFocused();
    await page.keyboard.press("Shift+Tab");
    await page.keyboard.press("Enter");
    await expect(group(page)).toBeHidden();
    // Back where it was opened.
    await page.keyboard.press("Tab");
    await expect(page.getByRole("banner").getByRole("link", { name: "Trang chủ", exact: true })).toBeFocused();
  });

  test("is closed on the next page, and going back shows the page of the address", async ({ page, api }) => {
    const other = addTwo(api);
    await page.goto(`/${slug}`);
    await open(page).click();
    await expect(group(page)).toBeVisible();
    await related(page).focus();
    await page.keyboard.press("Enter");
    await expectPage(page, other, OTHER);
    await expect(group(page)).toBeHidden();

    await page.goBack();
    await expectPage(page, `${slug}#danh-muc-san-pham`, COMPLETE.name);
    await expect(group(page)).toBeVisible();
    await close(page).click();
    await expect(group(page)).toBeHidden();

    await related(page).click();
    await expectPage(page, other, OTHER);
    await page.goBack();
    await expectPage(page, `${slug}#mo-danh-muc`, COMPLETE.name);
    await page.goForward();
    await expectPage(page, other, OTHER);
  });
});

test.describe("going back and forward", () => {
  test("past a link to a section shows the page of the address, loaded once", async ({ page, api }) => {
    const other = addTwo(api);
    await page.goto(`/${slug}`);
    await page.getByRole("link", { name: "Thông số kỹ thuật" }).click();
    await related(page).click();
    await expectPage(page, other, OTHER);

    const loads = countLoads(page);
    await page.goBack();
    await expectPage(page, `${slug}#thong-so`, COMPLETE.name);
    await page.goForward();
    await expectPage(page, other, OTHER);
    await page.goBack();
    await expectPage(page, `${slug}#thong-so`, COMPLETE.name);
    // A reload that leads to the next one would not have ended by now.
    await page.waitForTimeout(500);
    expect(loads()).toBe(1);
  });

  test("an encoded link to the category menu loads the page once", async ({ page, api }) => {
    addTwo(api);
    const loads = countLoads(page);
    // The browser finds the menu by the decoded name, while location.hash stays as it was written.
    await page.goto(`/${slug}#danh%2Dmuc-san-pham`);
    await expect(page.locator(".category-menu:target")).toHaveCount(1);
    await page.waitForTimeout(1000);
    expect(loads()).toBe(1);

    await related(page).click();
    await expectPage(page, `${slug}-2`, OTHER);
  });

  test("tells pages apart that differ in the query only", async ({ page, api }) => {
    addTwo(api);
    await page.goto(`/${slug}?a=1`);
    await page.getByRole("link", { name: "Thông số kỹ thuật" }).click();
    await page.evaluate(() => history.pushState(null, "", "?a=2"));
    const loads = countLoads(page);
    await page.goBack();
    await expect(page).toHaveURL(/\?a=1#thong-so$/);
    await expect.poll(loads).toBe(1);
  });

  test("loads nothing between pages or sections", async ({ page, api }) => {
    const other = addTwo(api);
    await page.goto(`/${slug}`);
    const loads = countLoads(page);
    await related(page).click();
    await expectPage(page, other, OTHER);
    await page.goBack();
    await expectPage(page, slug, COMPLETE.name);
    await page.getByRole("link", { name: "Thông số kỹ thuật" }).click();
    await page.getByRole("link", { name: "Mô tả sản phẩm" }).click();
    await page.goBack();
    await expectPage(page, `${slug}#thong-so`, COMPLETE.name);
    await page.goBack();
    await expectPage(page, slug, COMPLETE.name);
    await page.goForward();
    await expectPage(page, `${slug}#thong-so`, COMPLETE.name);
    await page.waitForTimeout(500);
    expect(loads()).toBe(0);
  });
});

test("pictures: the main one first, the rest when they are needed, all with a text", async ({ page, api }) => {
  api.add(slug, COMPLETE);
  api.add("san-pham-khac", {
    id: id(50),
    name: "Sản phẩm khác",
    categoryId: COMPLETE.categoryId,
    media: [{ url: "https://cdn.example/khac.jpg", alt: null, width: null, height: null, variants: [], fallbackUrl: null }],
  });
  await page.goto(`/${slug}`);
  const picture = main(page).getByRole("img", { name: "Động cơ nhìn từ bên trái" });
  await expect(picture).toHaveAttribute("src", "https://cdn.example/servo.jpg");
  await expect(picture).toHaveAttribute("fetchpriority", "high");
  // The name has to contain what is written on the button, for those who speak to the browser.
  await expect(page.getByRole("button", { name: "Xem ảnh lớn" })).toBeVisible();
  await expect(picture).not.toHaveAttribute("loading", "lazy");
  await expect(picture).toHaveAttribute("width", "800");
  await expect(main(page).getByRole("img", { name: "Sản phẩm khác" })).toHaveAttribute("loading", "lazy");
  await expect(main(page).getByRole("img", { name: "Ảnh trong mô tả" })).toHaveAttribute("loading", "lazy");
});

test.describe("processed pictures", () => {
  const SQUARE = processed("vuong", 1000, 1000);
  const WIDE = processed("ngang", 1280, 500);
  const TALL = processed("doc", 600, 900);
  const TEXT = processed("mo-ta", 800, 600);
  /** As the backend writes it. */
  const inText = ({ variants, fallbackUrl, width, height }: ReturnType<typeof processed>) =>
    `<p><picture><source type="image/avif" srcset="${variants.map((it) => `${it.url} ${it.width}w`).join(", ")}">` +
    `<img src="${fallbackUrl}" alt="Ảnh trong mô tả" width="${width}" height="${height}"></picture></p>`;

  /** A product with a card for each of the pictures below it. */
  function addPictures(api: FakeApi, text = TEXT): void {
    api.add(slug, { ...COMPLETE, media: [SQUARE, WIDE, TALL], descriptionHtml: inText(text) });
    [SQUARE, WIDE, TALL].forEach((picture, i) =>
      api.add(`${slug}-${i}`, { id: id(50 + i), name: `Thẻ ${i}`, categoryId: COMPLETE.categoryId, media: [picture] }),
    );
  }

  for (const [width, main, text] of [[390, 320, 480], [768, 320, 800], [1440, 480, 800]] as const) {
    test(`at ${width} px the browser asks for the size it needs, once, and never for the old address`, async ({ page, api }) => {
      await page.setViewportSize({ width, height: 900 });
      addPictures(api);
      const asked: string[] = [];
      page.on("request", (request) => {
        if (request.url().startsWith("https:")) asked.push(request.url());
      });
      await page.goto(`/${slug}`);
      for (const picture of await page.locator("main img").all()) {
        await picture.scrollIntoViewIfNeeded();
        await expect.poll(() => picture.evaluate((it: HTMLImageElement) => it.complete && it.naturalWidth > 0)).toBe(true);
      }
      const file = (name: string, size: number) => `https://pictures.example/i/${name}/${size}.avif`;
      expect(asked.toSorted()).toEqual(
        [
          file("vuong", main),
          // The small ones, and those of the cards.
          ...["vuong", "ngang", "doc"].map((name) => file(name, 160)),
          file("ngang", 320),
          file("mo-ta", text),
        ].toSorted(),
      );
    });
  }

  test("are drawn as wide as the page says", async ({ page, api }) => {
    // The one in the description is wider than its column.
    addPictures(api, processed("rong", 1280, 960));
    await page.goto(`/${slug}`);
    const strip = main(page).getByRole("list", { name: "Các ảnh của sản phẩm" }).getByRole("button");
    /** What `sizes` comes to in this window, and the width of what is seen: the box may be wider than the picture. */
    const widthsOf = (selector: string) =>
      page.locator(selector).evaluateAll((all) =>
        Promise.all(
          all.map(async (element) => {
            const image = element as HTMLImageElement;
            // A picture that is said to be 1,000 px wide has the width of `sizes`.
            const probe = new Image();
            probe.sizes = image.parentElement!.querySelector("source")!.sizes;
            probe.srcset = `data:image/svg+xml,${encodeURIComponent('<svg xmlns="http://www.w3.org/2000/svg" width="1000" height="1000"/>')} 1000w`;
            await probe.decode();
            const proportions = Number(image.getAttribute("width")) / Number(image.getAttribute("height"));
            const [boxWidth, boxHeight] = [image.clientWidth, image.clientHeight];
            return { said: probe.naturalWidth, drawn: Math.min(boxWidth, boxHeight * proportions) };
          }),
        ),
      );
    for (const width of [320, 390, 640, 641, 768, 900, 901, 1000, 1001, 1011, 1012, 1150, 1151, 1250, 1251, 1423, 1424, 1920]) {
      await page.setViewportSize({ width, height: 900 });
      for (let i = 0; i < 3; i++) {
        await strip.nth(i).evaluate((button: HTMLButtonElement) => button.click());
        await expect(strip.nth(i)).toHaveAttribute("aria-current", "true");
        const [{ said, drawn }] = (await widthsOf("[data-frame] picture img")) as [{ said: number; drawn: number }];
        const where = `picture ${i} at ${width} px`;
        expect(said, where).toBeGreaterThan(drawn - 2);
        expect(said, where).toBeLessThan(drawn + 16);
      }
      const [{ said, drawn }] = (await widthsOf("#mo-ta picture img")) as [{ said: number; drawn: number }];
      expect(said, `the description at ${width} px`).toBeGreaterThan(drawn - 2);
      expect(said, `the description at ${width} px`).toBeLessThan(drawn + 16);
      for (const { said, drawn } of await widthsOf("#san-pham-lien-quan picture img")) {
        // One number stands for all windows, though the width of a card changes with the columns (lib/picture.ts).
        expect(said, `a card at ${width} px`).toBeGreaterThan(Math.min(drawn, 200) - 2);
      }
    }
  });

  test("move nothing when they arrive late", async ({ page, api }) => {
    addPictures(api);
    await page.setViewportSize({ width: 390, height: 900 });
    await page.route(/^https:/, async (route) => {
      await new Promise((resolve) => setTimeout(resolve, 500));
      await route.fallback();
    });
    await page.addInitScript(() => {
      const shifts: number[] = [];
      Object.assign(window, { shifts });
      new PerformanceObserver((list) => {
        for (const entry of list.getEntries()) shifts.push((entry as unknown as { value: number }).value);
      }).observe({ type: "layout-shift", buffered: true });
    });
    await page.goto(`/${slug}`);
    await page.locator("#mo-ta img").scrollIntoViewIfNeeded();
    await page.waitForLoadState("networkidle");
    await page.waitForTimeout(700);
    const shifts = await page.evaluate(() => (window as unknown as { shifts: number[] }).shifts);
    expect(shifts.reduce((sum, value) => sum + value, 0)).toBeLessThan(0.005);
  });
});

for (const width of [320, 390, 768, 1440]) {
  test(`nothing is wider than a screen of ${width} px, and a wide table scrolls by itself`, async ({ page, api }) => {
    await page.setViewportSize({ width, height: 800 });
    api.add(slug, LONG);
    api.add(`${slug}-2`, COMPLETE);
    await page.goto(`/${slug}`);
    const overflow = () => page.evaluate(() => document.documentElement.scrollWidth - document.documentElement.clientWidth);
    expect(await overflow()).toBe(0);
    const box = page.getByRole("group", { name: "Bảng 1" });
    await expect(box.getByRole("table")).toHaveCSS("display", "table");
    const isInside = await box.evaluate(
      (element) => element.getBoundingClientRect().right <= element.parentElement!.getBoundingClientRect().right + 1,
    );
    expect(isInside).toBe(true);
    if (width < 1000) {
      await box.focus();
      await page.keyboard.press("ArrowRight");
      await expect.poll(() => box.evaluate((element) => element.scrollLeft)).toBeGreaterThan(0);
    }
    await page.goto(`/${slug}-2`);
    expect(await overflow()).toBe(0);
  });
}

test("HTML in a description that got past the backend's checks stays inside a text", async ({ page, api }) => {
  api.add(slug, {
    ...BARE,
    // jsoup leaves "<" in attributes as it is.
    descriptionHtml: '<p><img src="https://cdn.example/a.jpg" alt="<img src=x onerror=document.title=1>"></p>',
  });
  await page.goto(`/${slug}`);
  await expect(page.locator("#mo-ta img")).toHaveCount(1);
  await expect(page.locator("#mo-ta img")).not.toHaveAttribute("onerror");
});

test("an unknown slug is 404, a former one leads to the current one in a single step", async ({ page, api, errors }) => {
  const missing = await page.goto(`/${slug}`);
  expect(missing?.status()).toBe(404);
  await expect(page.getByRole("heading", { level: 1 })).toHaveText("Không tìm thấy trang");
  await expect(page.getByRole("banner")).toBeVisible();
  // The browser reports the status itself.
  expect(errors.splice(0)).toEqual([expect.stringContaining("404")]);

  api.add(`${slug}-new`, COMPLETE);
  api.routes.set(`${slug}-old`, { type: "PRODUCT", id: COMPLETE.id, slug: `${slug}-new`, moved: true });
  const page2 = await page.goto(`/${slug}-old`);
  expect(page2?.status()).toBe(200);
  const first = page2?.request().redirectedFrom();
  expect((await first?.response())?.status()).toBe(308);
  expect(first?.redirectedFrom()).toBeNull();
  await expect(page).toHaveURL(new RegExp(`/${slug}-new$`));
});

test("a failing backend gives 500 with a phone number, and the page once it is back", async ({ page, api, errors }) => {
  api.add(slug, COMPLETE);
  api.mode = "failing";
  const failed = await page.goto(`/${slug}`);
  expect(failed?.status()).toBe(500);
  expect(failed?.headers()["cache-control"]).toContain("no-store");
  await expect(main(page).getByRole("link", { name: "0912 371 688" })).toBeVisible();
  expect(errors.splice(0).length).toBeGreaterThan(0);

  api.mode = "answering";
  await page.getByRole("button", { name: "Thử lại" }).click();
  await expect(page.getByRole("heading", { level: 1 })).toHaveText(COMPLETE.name);
});

test("a second visit comes from the cache, a change is there with the next one", async ({ page, api, site }) => {
  const missing = await fetch(`${site.origin}/${slug}`);
  expect(missing.status).toBe(404);

  // Created after someone had asked for it.
  api.add(slug, COMPLETE);
  expect(await site.revalidate(`slug:${slug}`)).toBe(204);
  expect((await page.goto(`/${slug}`))?.status()).toBe(200);
  api.takeRequests();
  expect((await page.goto(`/${slug}`))?.headers()["x-nextjs-cache"]).toBe("HIT");
  expect(api.takeRequests()).toEqual([]);

  api.add(slug, { ...COMPLETE, name: "Tên đã sửa" });
  expect(await site.revalidate(`product:${COMPLETE.id}`)).toBe(204);
  await page.goto(`/${slug}`);
  await expect(page.getByRole("heading", { level: 1 })).toHaveText("Tên đã sửa");
});

test("related products that fail take only their block with them", async ({ page, api }) => {
  api.add(slug, COMPLETE);
  api.add("san-pham-khac", { id: id(50), name: "Sản phẩm khác", categoryId: COMPLETE.categoryId });
  api.failingPaths.add(`/api/v1/products/${slug}/related`);
  expect((await page.goto(`/${slug}`))?.status()).toBe(200);
  expect(api.takeRequests().map(({ path }) => path)).toContain(`/api/v1/products/${slug}/related`);
  await expect(page.locator("#mo-ta")).toBeVisible();
  await expect(page.locator("#san-pham-lien-quan")).toHaveCount(0);
  await expect(page.getByRole("link", { name: "Sản phẩm liên quan" })).toHaveCount(0);
});
