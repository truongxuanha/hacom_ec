// @vitest-environment jsdom
import { act } from "react";
import { createRoot } from "react-dom/client";
import { renderToString } from "react-dom/server";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import { notify, useToast } from "./toast";

const seen: ReturnType<typeof useToast>[] = [];
const latest = () => seen.at(-1);
function Probe() {
  const message = useToast();
  seen.push(message);
  return message?.text ?? "none";
}
const root = createRoot(document.createElement("div"));

beforeEach(() => {
  vi.stubGlobal("IS_REACT_ACT_ENVIRONMENT", true);
  vi.useFakeTimers();
  act(() => root.render(<Probe />));
});

afterEach(() => {
  act(() => vi.runAllTimers());
  vi.useRealTimers();
  vi.unstubAllGlobals();
});

const wait = (ms: number) => act(() => vi.advanceTimersByTime(ms));

it("shows a message long enough to read it, a long one for longer", () => {
  act(() => notify("Đã lưu"));
  wait(4000);
  expect(latest()?.text).toBe("Đã lưu");
  wait(2000);
  expect(latest()).toBeNull();

  act(() => notify("x".repeat(120)));
  wait(9000);
  expect(latest()).not.toBeNull();
  wait(2000);
  expect(latest()).toBeNull();
});

it("gives a new message its full time, and tells it from the same one before", () => {
  act(() => notify("Đã thêm"));
  const first = latest();
  wait(3500);
  act(() => notify("Đã thêm"));
  expect(latest()?.id).not.toBe(first?.id);
  wait(3500);
  expect(latest()?.text).toBe("Đã thêm");
});

it("is empty on the server", () => {
  act(() => notify("Đã lưu"));
  expect(renderToString(<Probe />)).toBe("none");
});
