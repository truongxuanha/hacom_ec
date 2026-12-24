import { defineConfig } from "@playwright/test";

/** What a visitor sees: the production build in a browser, against an API of the tests. */
export default defineConfig({
  testDir: "e2e",
  globalSetup: "./e2e/build.ts",
  outputDir: ".playwright",
  fullyParallel: true,
  workers: 2,
  forbidOnly: !!process.env.CI,
  reporter: "list",
  use: { locale: "vi-VN", trace: "retain-on-failure" },
});
