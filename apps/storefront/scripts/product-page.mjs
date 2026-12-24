import { randomBytes } from "node:crypto";
import { createServer } from "node:http";
import { crc32, deflateSync } from "node:zlib";
import { COMPLETE, id } from "../e2e/products.ts";
import { FakeApi } from "../tests/production/fake-api.ts";
import { build, start } from "../tests/production/storefront.ts";
import { openBrowser } from "./browser.mjs";

const SLUG = "san-pham";

/**
 * Builds the application, starts it with the API of the tests, and opens a browser. The product has everything that a
 * page can show, and the page is in the cache, as it is for nearly every visitor.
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
    return await work(address, opened.browser, opened.port);
  } finally {
    await opened?.browser.close();
    await site?.stop();
    api.stop();
    pictures.stop();
  }
}

/** The product, and enough others of its category to fill the block of related ones. */
function addProducts(api, pictureOrigin) {
  const media = (n) =>
    [1, 2, 3].map((i) => ({
      url: `${pictureOrigin}/${n}-${i}.png`,
      alt: null,
      width: null,
      height: null,
      variants: [],
      fallbackUrl: null,
    }));
  const descriptionHtml = COMPLETE.descriptionHtml.replace("https://cdn.example", pictureOrigin).repeat(5);
  api.add(SLUG, { ...COMPLETE, descriptionHtml, media: media(0) });
  for (let n = 1; n <= 5; n++) {
    api.add(`${SLUG}-${n}`, { ...COMPLETE, id: id(100 + n), name: `${COMPLETE.name} ${n}`, media: media(n) });
  }
}

/**
 * Another origin than the site, like the real pictures. Those have no known dimensions either, and 9 in 10 of the main
 * ones are no larger: 32 of them, asked for on 24/12/2026, had a median of 14 KB.
 */
async function servePictures() {
  const picture = pictureOf35Kb();
  const server = createServer((_request, response) => {
    response.writeHead(200, { "Content-Type": "image/png", "Cache-Control": "max-age=3600" }).end(picture);
  });
  await new Promise((resolve) => server.listen(0, "127.0.0.1", resolve));
  return {
    origin: `http://127.0.0.1:${server.address().port}`,
    stop() {
      server.close();
      server.closeAllConnections();
    },
  };
}

/** A PNG in black and white at random, which cannot be compressed. */
function pictureOf35Kb() {
  const WIDTH = 600;
  const HEIGHT = 460;
  const chunk = (type, data) => {
    const content = Buffer.concat([Buffer.from(type), data]);
    const frame = Buffer.alloc(8);
    frame.writeUInt32BE(data.length, 0);
    frame.writeUInt32BE(crc32(content), 4);
    return Buffer.concat([frame.subarray(0, 4), content, frame.subarray(4)]);
  };
  const header = Buffer.alloc(13);
  header.writeUInt32BE(WIDTH, 0);
  header.writeUInt32BE(HEIGHT, 4);
  // One bit for each pixel; the other settings are 0.
  header[8] = 1;
  const rows = Array.from({ length: HEIGHT }, () => Buffer.concat([Buffer.alloc(1), randomBytes(WIDTH / 8)]));
  return Buffer.concat([
    Buffer.from("\x89PNG\r\n\x1a\n", "latin1"),
    chunk("IHDR", header),
    chunk("IDAT", deflateSync(Buffer.concat(rows))),
    chunk("IEND", Buffer.alloc(0)),
  ]);
}
