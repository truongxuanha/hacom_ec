import { afterEach, beforeEach, expect, it, vi } from "vitest";
import { expireTags } from "@/lib/page-cache";
import { POST } from "./route";

vi.mock("@/lib/page-cache", () => ({ expireTags: vi.fn() }));

const KEY = "r".repeat(32);
const ID = "0197f3a0-1111-7abc-8def-0123456789ab";

beforeEach(() => {
  vi.mocked(expireTags).mockReset().mockResolvedValue(true);
  vi.stubEnv("OKS_API_BASE_URL", "http://api:8080");
  vi.stubEnv("OKS_INTERNAL_KEY", "i".repeat(32));
  vi.stubEnv("OKS_REVALIDATE_KEY", KEY);
  vi.stubEnv("SITE_URL", "http://localhost:3000");
  vi.stubEnv("SITE_ENV", "development");
});

afterEach(() => vi.unstubAllEnvs());

function post(body: BodyInit, key: string | null = KEY) {
  return POST(
    new Request("http://storefront/internal/revalidate", {
      method: "POST",
      headers: { "Content-Type": "application/json", ...(key === null ? {} : { "X-OKS-Revalidate-Key": key }) },
      body,
      duplex: "half",
    } as RequestInit),
  );
}

const tags = (count: number) => Array.from({ length: count }, (_, i) => `slug:page-${i}`);

it("expires every tag at once and answers 204", async () => {
  const wanted = [`product:${ID}`, `category:${ID}`, "slug:passbox", "products", "categories"];
  const response = await post(JSON.stringify({ tags: wanted }));

  expect(response.status).toBe(204);
  expect(response.headers.get("Cache-Control")).toBe("no-store");
  expect(expireTags).toHaveBeenCalledExactlyOnceWith(wanted);
});

it("answers 503, so that the tags are sent again, when an old page may still be shown", async () => {
  vi.mocked(expireTags).mockResolvedValue(false);
  const response = await post(JSON.stringify({ tags: ["slug:passbox"] }));
  expect([response.status, response.headers.get("Cache-Control")]).toEqual([503, "no-store"]);
});

it("takes 100 tags of the greatest length", async () => {
  const longest = Array.from({ length: 100 }, (_, i) => `slug:${String(i).padEnd(200, "x")}`);
  expect((await post(JSON.stringify({ tags: longest }))).status).toBe(204);
  expect(expireTags).toHaveBeenCalledExactlyOnceWith(longest);
});

it.each([
  ["no key", null],
  ["an empty key", ""],
  ["another key of the same length", "x".repeat(32)],
  ["a shorter key", "r".repeat(31)],
  ["a longer key", "r".repeat(33)],
  ["the internal key", "i".repeat(32)],
])("refuses %s with 401", async (_, key) => {
  expect((await post(JSON.stringify({ tags: ["slug:a"] }), key)).status).toBe(401);
  expect(expireTags).not.toHaveBeenCalled();
});

it.each([
  ["no JSON", "tags"],
  ["an empty body", ""],
  ["null", "null"],
  ["an array", '["slug:a"]'],
  ["no tags", "{}"],
  ["tags that are no list", '{"tags":"slug:a"}'],
  ["an empty list", '{"tags":[]}'],
  ["101 tags", JSON.stringify({ tags: tags(101) })],
  ["a tag that is no text", '{"tags":["slug:a",7]}'],
  ["one unknown tag among good ones", '{"tags":["slug:a","_N_T_/layout"]}'],
])("refuses %s with 400 and expires nothing", async (_, body) => {
  expect((await post(body)).status).toBe(400);
  expect(expireTags).not.toHaveBeenCalled();
});

it("stops reading a body that is too large", async () => {
  let sent = 0;
  const endless = new ReadableStream<Uint8Array>({
    pull(controller) {
      sent += 1024;
      controller.enqueue(new Uint8Array(1024).fill(32));
    },
  });

  expect((await post(endless)).status).toBe(413);
  expect(sent).toBeLessThan(64 * 1024);
  expect(expireTags).not.toHaveBeenCalled();
});

it("does not read the body of a caller without the key", async () => {
  const pull = vi.fn();
  const body = new ReadableStream({ pull }, { highWaterMark: 0 });
  expect((await post(body, "x".repeat(32))).status).toBe(401);
  expect(pull).not.toHaveBeenCalled();
});
