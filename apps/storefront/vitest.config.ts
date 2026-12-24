import { fileURLToPath } from "node:url";
import { defineConfig } from "vitest/config";

export default defineConfig({
  resolve: {
    tsconfigPaths: true,
    // The package throws wherever the bundler does not say that this is server code.
    alias: { "server-only": fileURLToPath(new URL("node_modules/server-only/empty.js", import.meta.url)) },
  },
  test: { include: ["{app,components,lib}/**/*.test.{ts,tsx}", "scripts/**/*.test.mjs", "eslint.config.test.ts"] },
});
