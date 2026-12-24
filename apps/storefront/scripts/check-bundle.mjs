// The JavaScript that a browser downloads for the product page may not exceed the limit (spec, section 10).
// Usage: pnpm check:bundle [limit in KB]
import { downloadScripts } from "./downloads.mjs";
import { judgeBundle } from "./limits.mjs";
import { withProductPage } from "./product-page.mjs";

const limit = Number(process.argv[2] ?? 165);

const files = await withProductPage(async (address, browser) => downloadScripts(await browser.newPage(), address));

const { ok, text } = judgeBundle(files, limit);
console.log(text);
if (!ok) process.exitCode = 1;
