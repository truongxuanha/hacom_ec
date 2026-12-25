import { test as base, expect, type Page } from "@playwright/test";
import { FakeApi } from "../tests/production/fake-api";
import { start } from "../tests/production/storefront";

const REVALIDATE_KEY = "revalidate-key-of-the-test-0123456789";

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

/** What `sizes` of each picture comes to in this window, and the width of what is seen: the box may be wider. */
export function widthsOf(page: Page, selector: string): Promise<{ said: number; drawn: number }[]> {
  return page.locator(selector).evaluateAll((all) =>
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
export * from "./products";
