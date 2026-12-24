import { createServer, type RequestListener, type Server } from "node:http";
import type { AddressInfo } from "node:net";
import { afterEach, beforeEach, expect, it, vi } from "vitest";
import { limitBackendTime, type BackendRequestInit } from "./backend-fetch";
import PageCache, { expireTags } from "./page-cache";

let server: Server;
let origin: string;
let answer: RequestListener;
let requests: number;

beforeEach(async () => {
  requests = 0;
  server = createServer((request, response) => {
    requests++;
    answer(request, response);
  });
  await new Promise<void>((resolve) => server.listen(0, "127.0.0.1", resolve));
  origin = `http://127.0.0.1:${(server.address() as AddressInfo).port}`;
});

afterEach(() => {
  vi.restoreAllMocks();
  server.close();
  server.closeAllConnections();
});

/** Makes the 5 seconds as short as the test wants; the limit asked for is still checked. */
function shorten(ms: number) {
  const { timeout } = AbortSignal;
  return vi.spyOn(AbortSignal, "timeout").mockImplementation(() => timeout.call(AbortSignal, ms));
}

function ask(cacheTags: string[]) {
  const init: BackendRequestInit = { cacheTags };
  return limitBackendTime(fetch, origin)(`${origin}/path`, init);
}

const silent: RequestListener = () => {};
const stalling: RequestListener = (_, response) => {
  response.writeHead(200);
  response.write("half");
};
const saying =
  (text: string, status = 200): RequestListener =>
  (_, response) => {
    response.writeHead(status, { "X-Test": "yes" });
    response.end(status === 204 ? undefined : text);
  };

it.each([200, 204, 404, 500])("passes on an answer with status %i", async (status) => {
  answer = saying("text", status);
  const response = await limitBackendTime(fetch, origin)(`${origin}/path`);
  expect([response.status, response.headers.get("X-Test")]).toEqual([status, "yes"]);
  expect(await response.text()).toBe(status === 204 ? "" : "text");
});

it.each([
  ["never answers", silent],
  ["stops in the body", stalling],
])("gives up on a backend that %s", async (_, listener) => {
  const timeout = shorten(50);
  answer = listener;
  await expect(limitBackendTime(fetch, origin)(`${origin}/path`)).rejects.toThrow(/timeout/);
  expect(timeout).toHaveBeenCalledExactlyOnceWith(5000);
  expect(requests).toBe(1);
});

it("throws without a second try when there is no connection", async () => {
  const send = vi.fn<typeof fetch>().mockRejectedValue(new TypeError("fetch failed"));
  await expect(limitBackendTime(send, origin)(`${origin}/path`)).rejects.toThrow("fetch failed");
  expect(send).toHaveBeenCalledOnce();
});

it("ends with the signal of the caller too", async () => {
  answer = silent;
  const signal = AbortSignal.timeout(20);
  await expect(limitBackendTime(fetch, origin)(`${origin}/path`, { signal })).rejects.toThrow(/timeout/);
});

it.each([
  ["had not begun", silent],
  ["was on its way", stalling],
])("asks again when a tag expires and the answer %s", async (_, listener) => {
  answer = listener;
  const response = ask(["slug:a", "slug:b"]);
  await vi.waitFor(() => expect(requests).toBe(1));
  answer = saying("new");
  await expireTags(["slug:b"]);
  expect(await (await response).text()).toBe("new");
  expect(requests).toBe(2);
});

it("does not ask again for the tag of something else", async () => {
  const timeout = shorten(100);
  answer = silent;
  const response = ask(["slug:a"]);
  const failure = expect(response).rejects.toThrow(/timeout/);
  await vi.waitFor(() => expect(requests).toBe(1));
  await expireTags(["slug:b"]);
  await failure;
  expect(requests).toBe(1);
  expect(timeout).toHaveBeenCalledOnce();
});

it("does not begin the 5 seconds anew when it asks again", async () => {
  shorten(150);
  answer = silent;
  const begin = performance.now();
  const response = ask(["slug:a"]);
  const failure = expect(response).rejects.toThrow(/timeout/);
  await new Promise((resolve) => setTimeout(resolve, 100));
  await expireTags(["slug:a"]);
  await failure;
  expect(performance.now() - begin).toBeLessThan(240);
});

it.each([
  [404, true],
  [503, false],
])("after an answer with status %i, the next one counts from its own start: %s", async (status, isUsable) => {
  const url = `${origin}/path`;
  const tags = ["slug:a"];
  const cache = new PageCache({ maxMemoryCacheSize: 1e6, _requestHeaders: {}, revalidatedTags: [] });
  // What Next.js does around the request: it looks for the answer first, and stores it only when it is a 200.
  const lookUp = () => cache.get(url, { kind: "FETCH", tags, fetchUrl: url } as Parameters<PageCache["get"]>[1]);
  await lookUp();
  answer = saying("text", status);
  await ask(tags);
  await expireTags(tags);
  await new Promise((resolve) => setTimeout(resolve, 2));
  await lookUp();
  const stored = { kind: "FETCH", data: { headers: {}, body: "", url }, tags, revalidate: 3600 };
  await cache.set(url, stored as never, { fetchCache: true, tags });
  expect((await lookUp()) !== null).toBe(isUsable);
});

it("leaves requests to other servers alone", async () => {
  const send = vi.fn<typeof fetch>().mockResolvedValue(new Response());
  const limited = limitBackendTime(send, "http://api:8080");
  const init = { headers: { a: "b" } };
  for (const url of ["http://api:80801/", "https://api:8080/", "http://elsewhere/http://api:8080/", "/relative"]) {
    await limited(url, init);
    expect(send).toHaveBeenLastCalledWith(url, init);
  }
});
