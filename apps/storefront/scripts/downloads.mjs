import { gzipSync } from "node:zlib";

/**
 * The scripts that the browser downloads for the page, down to its end. Throws when one of them, or the page, does not
 * arrive: the sum would be too small, and look like an improvement.
 *
 * @param {import("@playwright/test").Page} page
 * @param {string} address
 * @returns {Promise<{ name: string, bytes: number }[]>} `bytes` after gzip
 */
export async function downloadScripts(page, address) {
  const scripts = new Map();
  const failed = [];
  page.on("response", (response) => {
    const isScript = response.request().resourceType() === "script" || /javascript/.test(response.headers()["content-type"]);
    if (!isScript) return;
    if (response.ok()) scripts.set(response.url(), response);
    else failed.push(`${response.status()} for ${response.url()}`);
  });
  // There is no response at all when the connection breaks.
  page.on("requestfailed", (request) => {
    if (request.resourceType() === "script") failed.push(`${request.failure()?.errorText} for ${request.url()}`);
  });

  const answer = await page.goto(address, { waitUntil: "networkidle" });
  if (!answer?.ok()) throw new Error(`The page answered ${answer?.status()}`);
  // What comes near the screen may load more.
  await page.evaluate(() => window.scrollTo({ top: document.body.scrollHeight, behavior: "instant" }));
  await page.waitForTimeout(500);
  await page.waitForLoadState("networkidle");

  const files = await Promise.all(
    [...scripts].map(async ([url, response]) => ({
      name: new URL(url).pathname,
      // Compressed here, so that the result does not depend on the server in front of the visitor.
      bytes: gzipSync(await response.body()).length,
    })),
  );
  if (failed.length > 0) throw new Error(`Scripts that did not load:\n${failed.join("\n")}`);
  return files;
}
