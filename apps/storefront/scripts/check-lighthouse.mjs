// Lighthouse, as a phone, on the product page (spec, section 11): the median of five runs has to be within the limits.
// Usage: pnpm check:lighthouse [--lcp seconds] [--cls score]
import { mkdirSync, rmSync, writeFileSync } from "node:fs";
import { join } from "node:path";
import { parseArgs } from "node:util";
import lighthouse from "lighthouse";
import { judgeLighthouse } from "./limits.mjs";
import { withProductPage } from "./product-page.mjs";

const RUNS = 5;
const REPORTS = join(import.meta.dirname, "../.lighthouse");

const { values } = parseArgs({
  options: { lcp: { type: "string", default: "2.0" }, cls: { type: "string", default: "0.05" } },
});

rmSync(REPORTS, { recursive: true, force: true });
mkdirSync(REPORTS);

const runs = await withProductPage(async (address, _browser, port) => {
  const results = [];
  for (let run = 1; run <= RUNS; run++) {
    // Only this category: the build is for staging, whose noindex header would lower the one for search engines.
    const { lhr, report } = await lighthouse(address, {
      port,
      output: "html",
      logLevel: "error",
      onlyCategories: ["performance"],
    });
    writeFileSync(join(REPORTS, `run-${run}.html`), report);
    if (lhr.runtimeError) throw new Error(`Lighthouse: ${lhr.runtimeError.message}`);
    const { "largest-contentful-paint": lcp, "cumulative-layout-shift": cls } = lhr.audits;
    results.push({ lcp: lcp.numericValue / 1000, cls: cls.numericValue });
  }
  return results;
});

const { ok, text } = judgeLighthouse(runs, { lcp: Number(values.lcp), cls: Number(values.cls) });
console.log(text);
if (!ok) process.exitCode = 1;
