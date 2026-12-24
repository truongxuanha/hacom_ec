import { defineConfig, globalIgnores } from "eslint/config";
import nextVitals from "eslint-config-next/core-web-vitals";
import nextTypeScript from "eslint-config-next/typescript";

export default defineConfig([
  ...nextVitals,
  ...nextTypeScript,
  globalIgnores([".next/**", ".production-test/**", ".playwright/**", "next-env.d.ts"]),
  // Pictures come straight from their source until OKS keeps them itself (spec, section 8.5).
  { rules: { "@next/next/no-img-element": "off" } },
]);
