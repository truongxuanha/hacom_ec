// @vitest-environment jsdom
import { renderToStaticMarkup } from "react-dom/server";
import { expect, it } from "vitest";
import { Field } from "./Field";
import { Input } from "./Input";

function render(props: Partial<Parameters<typeof Field>[0]>) {
  document.body.innerHTML = renderToStaticMarkup(
    <Field label="Email" {...props}>
      {(control) => <Input {...control} name="email" />}
    </Field>,
  );
  const input = document.querySelector("input")!;
  const described = input.getAttribute("aria-describedby")?.split(" ") ?? [];
  return { input, descriptions: described.map((id) => document.getElementById(id)?.textContent) };
}

it("ties the label to the control and claims nothing else", () => {
  const { input, descriptions } = render({});
  expect(input.labels).toHaveLength(1);
  expect(input.labels![0]!.textContent).toBe("Email");
  expect(input.getAttributeNames()).not.toContain("aria-invalid");
  expect(input.required).toBe(false);
  expect(descriptions).toEqual([]);
});

it("marks a control that must be filled in", () => {
  const { input } = render({ required: true });
  expect(input.required).toBe(true);
  expect(input.labels![0]!.textContent).toBe("Email *");
});

it("describes the control with the hint and the error", () => {
  expect(render({ hint: "Gợi ý" }).descriptions).toEqual(["Gợi ý"]);
  const { input, descriptions } = render({ hint: "Gợi ý", error: "Sai" });
  expect(descriptions).toEqual(["Gợi ý", "Sai"]);
  expect(input.getAttribute("aria-invalid")).toBe("true");
});
