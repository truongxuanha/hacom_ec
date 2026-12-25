import { readFileSync } from "node:fs";
import { createServer } from "node:http";
import { join } from "node:path";
import { COMPLETE, id } from "../e2e/products.ts";
import { FakeApi } from "../tests/production/fake-api.ts";
import { build, start } from "../tests/production/storefront.ts";
import { openBrowser } from "./browser.mjs";

const SLUG = "san-pham";

/** The page of the category that the product is in, on the same site. */
export const CATEGORY_PATH = "/danh-muc";

/** The sizes of the one picture in scripts/pictures/, as our storage has them of a picture that is 480 px wide. */
const WIDTHS = [160, 320, 480];
const HEIGHT = 368;

/**
 * Builds the application, starts it with the API of the tests, and opens a browser. `work` gets the address of the page
 * of a product that has everything a page can show; it is in the cache, as it is for nearly every visitor. On the same site
 * is the page of its category, at `CATEGORY_PATH`, which is not in the cache yet.
 *
 * @template T
 * @param {(address: string, browser: import("@playwright/test").Browser, debuggingPort: number) => Promise<T>} work
 * @returns {Promise<T>}
 */
export async function withProductPage(work) {
  const pictures = await servePictures();
  const api = new FakeApi();
  let site;
  let opened;
  try {
    await build({ SITE_ENV: "staging" });
    addProducts(api, pictures.origin);
    site = await start({
      OKS_API_BASE_URL: await api.start(),
      OKS_INTERNAL_KEY: "internal-key-of-the-check-0123456789",
      OKS_REVALIDATE_KEY: "revalidate-key-of-the-check-0123456789",
      SITE_URL: "http://localhost:3000",
      SITE_ENV: "staging",
    });
    const address = `${site.origin}/${SLUG}`;
    await fetch(address);
    const { status, headers } = await fetch(address);
    if (status !== 200 || headers.get("x-nextjs-cache") !== "HIT") {
      throw new Error(`The page is not ready: ${status}\n${site.output()}`);
    }
    opened = await openBrowser();
    const result = await work(address, opened.browser, opened.port);
    // The numbers would be those of a page without its pictures.
    if (pictures.missing.size > 0) throw new Error(`Pictures that are not there: ${[...pictures.missing].join(", ")}`);
    return result;
  } finally {
    await opened?.browser.close();
    await site?.stop();
    api.stop();
    pictures.stop();
  }
}

/** The product, and enough others of its category to fill the block of related ones. */
function addProducts(api, pictureOrigin) {
  const media = (n) => [1, 2, 3].map((i) => processed(`${pictureOrigin}/i/${n}-${i}`));
  const { variants, fallbackUrl } = processed(`${pictureOrigin}/i/text`);
  const srcset = variants.map(({ url, width }) => `${url} ${width}w`).join(", ");
  // As the backend writes a picture that is ready. The one of COMPLETE is not.
  const descriptionHtml = COMPLETE.descriptionHtml
    .replace(/<img [^>]*>/, (image) => {
      const shown = image.replace(/src="[^"]*"/, `src="${fallbackUrl}"`);
      return `<picture><source type="image/avif" srcset="${srcset}">${shown}</picture>`;
    })
    .repeat(5);
  api.addCategory(CATEGORY_PATH.slice(1), { id: COMPLETE.categoryId, name: "Danh mục" });
  api.add(SLUG, { ...COMPLETE, descriptionHtml, media: media(0) });
  for (let n = 1; n <= 5; n++) {
    api.add(`${SLUG}-${n}`, { ...COMPLETE, id: id(100 + n), name: `${COMPLETE.name} ${n}`, media: media(n) });
  }
}

/** @param {string} address of its files, without their names */
function processed(address) {
  return {
    // Nobody may ask for the first address of a picture that is ready.
    url: `${address}/not-to-be-loaded`,
    alt: null,
    width: WIDTHS.at(-1),
    height: HEIGHT,
    variants: WIDTHS.map((width) => ({ width, url: `${address}/${width}.avif` })),
    fallbackUrl: `${address}/${WIDTHS.at(-1)}.jpg`,
  };
}

/**
 * Another origin than the site, like the real pictures. The files are drawn, not photographed, and made by imgproxy with the
 * options of the backend. A phone takes the widest one, of 20 KB, for the main picture. That is more than for any of the 64
 * products with a picture in tools/seed, measured on 25/12/2026: their median is 6 KB, and 9 in 10 have no more than 11 KB.
 */
async function servePictures() {
  const files = new Map(
    WIDTHS.map((width) => [`${width}.avif`, readFileSync(join(import.meta.dirname, "pictures", `${width}.avif`))]),
  );
  const missing = new Set();
  const server = createServer((request, response) => {
    const path = request.url ?? "";
    const file = files.get(path.slice(path.lastIndexOf("/") + 1));
    if (file === undefined) {
      missing.add(path);
      response.writeHead(404).end();
    } else {
      const headers = { "Content-Type": "image/avif", "Cache-Control": "public, max-age=31536000, immutable" };
      response.writeHead(200, headers).end(file);
    }
  });
  await new Promise((resolve) => server.listen(0, "127.0.0.1", resolve));
  return {
    origin: `http://127.0.0.1:${server.address().port}`,
    missing,
    stop() {
      server.close();
      server.closeAllConnections();
    },
  };
}
