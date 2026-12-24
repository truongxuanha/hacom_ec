// The JavaScript that a browser downloads for the product page may not exceed the limit (spec, section 10).
// Usage: pnpm check:bundle [limit in KB]
import { gzipSync } from "node:zlib";
import { judgeBundle } from "./limits.mjs";
import { withProductPage } from "./product-page.mjs";

const limit = Number(process.argv[2] ?? 165);

const files = await withProductPage(async (address, browser) => {
  const page = await browser.newPage();
  const scripts = new Map();
  page.on("response", (response) => {
    const isScript = response.request().resourceType() === "script" || /javascript/.test(response.headers()["content-type"]);
    if (isScript) scripts.set(response.url(), response);
  });
  await page.goto(address, { waitUntil: "networkidle" });
  // What comes near the screen may load more.
  await page.evaluate(() => window.scrollTo({ top: document.body.scrollHeight, behavior: "instant" }));
  await page.waitForTimeout(500);
  await page.waitForLoadState("networkidle");
  return Promise.all(
    [...scripts].map(async ([url, response]) => {
      if (!response.ok()) throw new Error(`${response.status()} for ${url}`);
      // Compressed here, so that the result does not depend on the server in front of the visitor.
      return { name: new URL(url).pathname, bytes: gzipSync(await response.body()).length };
    }),
  );
});

const { ok, text } = judgeBundle(files, limit);
console.log(text);
if (!ok) process.exitCode = 1;
