// The JavaScript that a browser downloads for the product page, and for a category, may not exceed the limit (spec, section 10).
// Usage: pnpm check:bundle [limit in KB]
import { downloadScripts } from "./downloads.mjs";
import { judgeBundle } from "./limits.mjs";
import { CATEGORY_PATH, withProductPage } from "./product-page.mjs";

const limit = Number(process.argv[2] ?? 165);

const pages = await withProductPage(async (product, browser) => {
  const measured = [];
  for (const address of [product, new URL(CATEGORY_PATH, product).href]) {
    // Each in a cache of its own, or the second page would get no files.
    const page = await (await browser.newContext()).newPage();
    measured.push({ address, files: await downloadScripts(page, address) });
  }
  return measured;
});

for (const { address, files } of pages) {
  const { ok, text } = judgeBundle(files, limit);
  console.log(`${new URL(address).pathname}\n${text}\n`);
  if (!ok) process.exitCode = 1;
}
