import { test as base, expect, type Page } from "@playwright/test";
import { FakeApi, type FakeProduct } from "../tests/production/fake-api";
import { start } from "../tests/production/storefront";

const REVALIDATE_KEY = "revalidate-key-of-the-test-0123456789";

export const id = (n: number) => `0197f3a0-0000-7abc-8def-${String(n).padStart(12, "0")}`;

const GROUP = { id: id(900), name: "Thiết bị Điện & Tự động hóa", slug: "thiet-bi-dien-tu-dong-hoa" };
const CATEGORY = {
  id: id(901),
  name: "Thiết bị bảo vệ, đóng cắt: MCCB, Contactor, Meter,...",
  slug: "thiet-bi-bao-ve-dong-cat-mccb-contactor-meter",
};

/** Has a value for everything the API can say. */
export const COMPLETE: FakeProduct = {
  id: id(1),
  name: "Động cơ Servo Bosch Rexroth MSK060C-0300",
  categoryId: CATEGORY.id,
  brand: { id: id(800), name: "Bosch Rexroth" },
  breadcrumb: [GROUP, CATEGORY],
  summary: "Dòng tóm tắt thứ nhất.\nDòng tóm tắt thứ hai.",
  descriptionHtml:
    "<h2>Giới thiệu</h2><p>Mô-men 10<sup>-3</sup> và H<sub>2</sub>O, <strong>đậm</strong>, <em>nghiêng</em>.</p>" +
    "<h3>Đặc điểm</h3><ul><li>Mục một</li></ul><ol><li>Bước một</li></ol><h4>Ghi chú</h4>" +
    '<p><a href="https://example.com/x" rel="noopener nofollow">Liên kết ngoài</a></p>' +
    '<p><img src="https://cdn.example/trong-mo-ta.jpg" alt="Ảnh trong mô tả" width="400" height="300"></p>',
  specifications: [
    { label: "Điện áp", value: "220 V" },
    { label: "Công suất", value: "750 W" },
  ],
  documents: [{ name: "Hướng dẫn lắp đặt", url: "https://example.com/huong-dan.pdf" }],
  media: [
    { url: "https://cdn.example/servo.jpg", alt: "Động cơ nhìn từ bên trái", width: 800, height: 600 },
    { url: "https://cdn.example/servo-2.jpg", alt: null, width: null, height: null },
  ],
  variants: [{ id: id(701), name: null, price: { amount: "1250000", currency: "VND" }, sku: "MSK060C-0300" }],
};

/** Has a name and nothing else. */
export const BARE: FakeProduct = { id: id(2), name: "Sản phẩm chỉ có tên", categoryId: null };

/** A description of real length, with a table that fits no screen. */
export const LONG: FakeProduct = {
  id: id(3),
  name: "Sản phẩm có mô tả rất dài",
  categoryId: id(902),
  breadcrumb: [{ id: id(902), name: "Phòng sạch - Cleanroom", slug: "phong-sach-cleanroom" }],
  descriptionHtml:
    `<table><thead><tr>${cells("th", "Cột số")}</tr></thead><tbody>` +
    `<tr>${cells("td", "Giá trị")}</tr>`.repeat(20) +
    `</tbody></table><p>https://example.com/${"rat-dai-khong-co-cho-ngat".repeat(20)}</p>` +
    "<p>Một đoạn văn dài. </p>".repeat(200),
};

function cells(tag: string, text: string): string {
  return Array.from({ length: 14 }, (_, i) => `<${tag}>${text} ${i + 1}</${tag}>`).join("");
}

/** The smallest picture there is: the tests reach no other server. */
const PICTURE = '<svg xmlns="http://www.w3.org/2000/svg" width="800" height="600"><rect width="800" height="600" fill="#789"/></svg>';

/** Writes down what the browser reports, and gives it pictures. For each page that a test opens besides its first. */
export async function prepare(page: Page, errors: string[]): Promise<void> {
  page.on("console", (message) => {
    if (message.type() === "error" || message.type() === "warning") errors.push(message.text());
  });
  page.on("pageerror", (error) => errors.push(String(error)));
  await page.route(/^https:/, (route) => route.fulfill({ contentType: "image/svg+xml", body: PICTURE }));
}

/** Opens a page and waits until React answers to its buttons: a key pressed before that does nothing. */
export async function openPage(page: Page, address: string): Promise<void> {
  await page.goto(address);
  await reactIsReady(page);
}

export async function reactIsReady(page: Page): Promise<void> {
  await page.waitForFunction(() =>
    [...document.querySelectorAll("button")].every((button) =>
      Object.keys(button).some((key) => key.startsWith("__reactProps$")),
    ),
  );
}

interface Fixtures {
  /** Fails the test when the browser reports an error. A test that expects one empties the list. */
  errors: string[];
}

interface WorkerFixtures {
  api: FakeApi;
  site: { origin: string; revalidate(...tags: string[]): Promise<number> };
}

/** Each worker has a storefront and an API of its own. */
export const test = base.extend<Fixtures, WorkerFixtures>({
  api: [
    async ({}, provide) => {
      const api = new FakeApi();
      await provide(api);
      api.stop();
    },
    { scope: "worker" },
  ],
  site: [
    async ({ api }, provide) => {
      const running = await start({
        OKS_API_BASE_URL: await api.start(),
        OKS_INTERNAL_KEY: "internal-key-of-the-test-0123456789",
        OKS_REVALIDATE_KEY: REVALIDATE_KEY,
        SITE_URL: "http://localhost:3000",
        SITE_ENV: "staging",
      });
      await provide({
        origin: running.origin,
        async revalidate(...tags) {
          const response = await fetch(`${running.origin}/internal/revalidate`, {
            method: "POST",
            headers: { "X-OKS-Revalidate-Key": REVALIDATE_KEY },
            body: JSON.stringify({ tags }),
          });
          return response.status;
        },
      });
      await running.stop();
    },
    { scope: "worker" },
  ],
  baseURL: async ({ site }, provide) => provide(site.origin),
  errors: [
    async ({ page }, provide) => {
      const errors: string[] = [];
      await prepare(page, errors);
      await provide(errors);
      expect(errors).toEqual([]);
    },
    { auto: true },
  ],
});

export { expect };
