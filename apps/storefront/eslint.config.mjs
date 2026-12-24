import { defineConfig, globalIgnores } from "eslint/config";
import nextVitals from "eslint-config-next/core-web-vitals";
import nextTypeScript from "eslint-config-next/typescript";

const SHARED = {
  button: "Button or IconButton",
  input: "Input or QuantityInput",
  select: "Select",
  textarea: "Textarea",
  dialog: "Dialog",
};

export default defineConfig([
  ...nextVitals,
  ...nextTypeScript,
  globalIgnores([".next/**", ".production-test/**", ".playwright/**", "next-env.d.ts"]),
  // The backend makes the sizes of the pictures; components/ui/Picture.tsx offers them to the browser.
  { rules: { "@next/next/no-img-element": "off" } },
  // Buttons, form controls and dialogs look and behave the same everywhere.
  {
    files: ["**/*.{ts,tsx,jsx}"],
    ignores: ["components/ui/**"],
    rules: {
      "react/forbid-elements": [
        "error",
        {
          forbid: Object.entries(SHARED).map(([element, component]) => ({
            element,
            message: `use ${component} of components/ui`,
          })),
        },
      ],
    },
  },
]);
