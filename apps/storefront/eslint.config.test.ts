import { ESLint } from "eslint";
import { expect, it } from "vitest";

const eslint = new ESLint({ cwd: import.meta.dirname });

async function rulesBrokenBy(code: string, filePath: string) {
  const [result] = await eslint.lintText(code, { filePath });
  return result!.messages.map(({ ruleId }) => ruleId);
}

it.each(["button", "input", "select", "textarea", "dialog"])(
  "<%s> is only allowed in components/ui",
  async (element) => {
    const code = `export const example = <${element} />;\n`;
    expect(await rulesBrokenBy(code, "components/product/Example.tsx")).toEqual(["react/forbid-elements"]);
    expect(await rulesBrokenBy(code, "app/example/page.tsx")).toEqual(["react/forbid-elements"]);
    expect(await rulesBrokenBy(code, "components/product/Example.jsx")).toEqual(["react/forbid-elements"]);
    const call = `import { createElement } from "react";\nexport const example = createElement("${element}");\n`;
    expect(await rulesBrokenBy(call, "lib/example.ts")).toEqual(["react/forbid-elements"]);
    expect(await rulesBrokenBy(code, "components/ui/Example.tsx")).toEqual([]);
  },
  30_000,
);
