import { afterEach, describe, expect, it, vi } from "vitest";
import { readEnv } from "./env";

const VALID = {
  OKS_API_BASE_URL: "http://api:8080",
  OKS_INTERNAL_KEY: "i".repeat(32),
  OKS_REVALIDATE_KEY: "r".repeat(32),
  SITE_URL: "https://www.oks.com.vn",
  SITE_ENV: "production",
};

afterEach(() => vi.unstubAllEnvs());

it("reads valid settings", () => {
  expect(readEnv(VALID)).toEqual({
    apiBaseUrl: "http://api:8080",
    internalKey: "i".repeat(32),
    revalidateKey: "r".repeat(32),
    siteUrl: "https://www.oks.com.vn",
    siteEnv: "production",
  });
});

it.each(Object.keys(VALID))("names a missing %s", (name) => {
  expect(() => readEnv({ ...VALID, [name]: undefined })).toThrow(name);
  expect(() => readEnv({ ...VALID, [name]: "" })).toThrow(name);
});

it.each([
  ["OKS_API_BASE_URL", "api:8080"],
  ["OKS_API_BASE_URL", "http://api:8080/"],
  ["OKS_API_BASE_URL", "http://api:8080/api"],
  ["OKS_API_BASE_URL", "ftp://api"],
  ["OKS_INTERNAL_KEY", "k".repeat(31)],
  ["OKS_INTERNAL_KEY", `${"k".repeat(32)}\n`],
  ["OKS_REVALIDATE_KEY", `${"k".repeat(32)} k`],
  ["OKS_REVALIDATE_KEY", "đ".repeat(32)],
  ["SITE_URL", "www.oks.com.vn"],
  ["SITE_URL", "https://www.oks.com.vn/"],
  ["SITE_URL", "http://www.oks.com.vn"],
  ["SITE_ENV", "prod"],
])("refuses %s=%j", (name, value) => {
  expect(() => readEnv({ ...VALID, [name]: value })).toThrow(name);
});

it("allows http for the site outside production", () => {
  expect(readEnv({ ...VALID, SITE_ENV: "development", SITE_URL: "http://localhost:3000" }).siteUrl).toBe(
    "http://localhost:3000",
  );
});

it("refuses one key for both purposes", () => {
  expect(() => readEnv({ ...VALID, OKS_REVALIDATE_KEY: VALID.OKS_INTERNAL_KEY })).toThrow("OKS_REVALIDATE_KEY");
});

it("names every problem at once and shows no value", () => {
  const secret = "too-short-secret";
  let message = "";
  try {
    readEnv({ ...VALID, OKS_INTERNAL_KEY: secret, OKS_REVALIDATE_KEY: secret, OKS_API_BASE_URL: "http://u:pw@api/" });
  } catch (error) {
    message = String(error);
  }
  expect(message).toContain("OKS_INTERNAL_KEY");
  expect(message).toContain("OKS_REVALIDATE_KEY");
  expect(message).toContain("OKS_API_BASE_URL");
  expect(message).not.toContain(secret);
  expect(message).not.toContain("pw");
});

describe("a build for another environment", () => {
  // next build writes the noindex header into its output, so SITE_ENV has to be the same when the server starts.
  it.each([
    ["true", "production"],
    ["false", "staging"],
  ])("is refused (built with noindex=%s, started as %s)", (noindex, siteEnv) => {
    vi.stubEnv("BUILT_WITH_NOINDEX", noindex);
    expect(() => readEnv({ ...VALID, SITE_ENV: siteEnv })).toThrow("SITE_ENV");
  });

  it.each([
    ["false", "production"],
    ["true", "staging"],
  ])("is not what noindex=%s, started as %s, is", (noindex, siteEnv) => {
    vi.stubEnv("BUILT_WITH_NOINDEX", noindex);
    expect(readEnv({ ...VALID, SITE_ENV: siteEnv }).siteEnv).toBe(siteEnv);
  });
});
