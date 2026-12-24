import { describe, expect, it } from "vitest";
import { judgeBundle, judgeLighthouse, median } from "./limits.mjs";

describe("the JavaScript of a page", () => {
  const files = [
    { name: "small.js", bytes: 1_000 },
    { name: "large.js", bytes: 163_999 },
  ];

  it("may reach the limit and is listed, the largest file first", () => {
    const { ok, text } = judgeBundle([...files, { name: "last.js", bytes: 1 }], 165);
    expect(ok).toBe(true);
    expect(text.indexOf("large.js")).toBeLessThan(text.indexOf("small.js"));
    expect(text).toContain("165.0 KB");
  });

  it("may not exceed it by a byte", () => {
    expect(judgeBundle([...files, { name: "last.js", bytes: 2 }], 165).ok).toBe(false);
  });

  it("is not within the limit when nothing was measured", () => {
    expect(judgeBundle([], 165).ok).toBe(false);
  });
});

it("the median is the value in the middle, not in the order of the runs", () => {
  expect(median([1900, 100, 2100])).toBe(1900);
  expect(median([10, 9, 100, 1, 2])).toBe(9);
  expect(median([1, 3])).toBe(2);
});

describe("Lighthouse", () => {
  const LIMITS = { lcp: 2, cls: 0.05 };
  const judge = (...runs) => judgeLighthouse(runs.map(([lcp, cls]) => ({ lcp, cls })), LIMITS).ok;

  it("is content with the median at the limit, whatever a single run says", () => {
    expect(judge([2, 0.05], [9, 1], [1, 0])).toBe(true);
  });

  it("fails for each number on its own", () => {
    expect(judge([2.01, 0], [2.01, 0], [1, 0])).toBe(false);
    expect(judge([1, 0.051], [1, 0.051], [1, 0])).toBe(false);
  });

  it("fails when a run gave no number, or there was none", () => {
    expect(judge([undefined, 0], [1, 0], [1, 0])).toBe(false);
    expect(judge([1, 0], [1, NaN], [1, 0])).toBe(false);
    expect(judge()).toBe(false);
  });
});
