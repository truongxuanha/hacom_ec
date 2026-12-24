import { defineConfig } from "vitest/config";

/** Builds the application and starts it, against an API of the test: slower, and apart from the unit tests. */
export default defineConfig({
  test: {
    include: ["tests/production/**/*.test.ts"],
    // Every file builds in the same directory.
    fileParallelism: false,
    testTimeout: 30_000,
    hookTimeout: 180_000,
  },
});
