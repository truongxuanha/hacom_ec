// A Chromium that Lighthouse can reach as well: it needs a debugging port, which the server of Playwright refuses to open.
// Run by itself, it starts one and prints its address: scripts/playwright-docker.sh does so in the image of Playwright.
import { chromium } from "@playwright/test";
import { freePort } from "../tests/production/storefront.ts";

async function launch() {
  const port = await freePort();
  // The port is open to this machine only.
  const browser = await chromium.launch({ args: [`--remote-debugging-port=${port}`] });
  return { browser, port };
}

/** The browser that playwright-docker.sh has started, or one of this machine. */
export async function openBrowser() {
  const endpoint = process.env.CHROMIUM_ENDPOINT;
  if (!endpoint) return launch();
  return { browser: await chromium.connectOverCDP(endpoint), port: Number(new URL(endpoint).port) };
}

if (import.meta.main) console.log(`http://127.0.0.1:${(await launch()).port}`);
