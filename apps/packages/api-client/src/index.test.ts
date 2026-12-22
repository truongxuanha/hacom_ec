import assert from "node:assert/strict";
import { afterEach, beforeEach, describe, it } from "node:test";
import { createOksClient } from "./index.ts";

const realFetch = globalThis.fetch;
const realDocument = Object.getOwnPropertyDescriptor(globalThis, "document");

let sent: Request[];

/** The browser's cookie jar as the client sees it. */
function cookies(value: string): void {
  Object.defineProperty(globalThis, "document", { value: { cookie: value }, configurable: true });
}

beforeEach(() => {
  sent = [];
  // The client takes the fetch of the moment it is created, so the stub is in place before each test builds one.
  globalThis.fetch = (async (input: RequestInfo | URL) => {
    sent.push(input as Request);
    return new Response(null, { status: 204 });
  }) as typeof fetch;
  cookies("");
});

afterEach(() => {
  globalThis.fetch = realFetch;
  if (realDocument) {
    Object.defineProperty(globalThis, "document", realDocument);
  } else {
    Reflect.deleteProperty(globalThis, "document");
  }
});

describe("createOksClient", () => {
  it("sends the cookies of the site with every request", async () => {
    await createOksClient("https://oks.test").GET("/api/v1/auth/me");

    assert.equal(sent[0]?.credentials, "include");
  });

  it("sends the XSRF-TOKEN cookie as the X-XSRF-TOKEN header of a write", async () => {
    cookies("OTHER=1; XSRF-TOKEN=abc123; THEME=dark");

    await createOksClient("https://oks.test").POST("/api/v1/auth/logout");

    assert.equal(sent[0]?.method, "POST");
    assert.equal(sent[0]?.headers.get("X-XSRF-TOKEN"), "abc123");
  });

  it("decodes the value of the cookie", async () => {
    cookies("XSRF-TOKEN=a%2Fb%3D");

    await createOksClient("https://oks.test").POST("/api/v1/auth/logout");

    assert.equal(sent[0]?.headers.get("X-XSRF-TOKEN"), "a/b=");
  });

  it("does not take a cookie that only ends with the name", async () => {
    cookies("OLD-XSRF-TOKEN=stale");

    await createOksClient("https://oks.test").POST("/api/v1/auth/logout");

    assert.equal(sent[0]?.headers.has("X-XSRF-TOKEN"), false);
  });

  it("sends no header when there is no token", async () => {
    await createOksClient("https://oks.test").POST("/api/v1/auth/logout");

    assert.equal(sent[0]?.headers.has("X-XSRF-TOKEN"), false);
  });

  it("keeps the token off a read", async () => {
    cookies("XSRF-TOKEN=abc123");

    await createOksClient("https://oks.test").GET("/api/v1/auth/me");

    assert.equal(sent[0]?.method, "GET");
    assert.equal(sent[0]?.headers.has("X-XSRF-TOKEN"), false);
  });

  it("keeps the token off a HEAD request", async () => {
    cookies("XSRF-TOKEN=abc123");
    // The API lists no operation for HEAD, so the typed client has no such call: reach it as the library does.
    const client = createOksClient("https://oks.test") as unknown as { HEAD(path: string): Promise<unknown> };

    await client.HEAD("/api/v1/auth/me");

    assert.equal(sent[0]?.method, "HEAD");
    assert.equal(sent[0]?.headers.has("X-XSRF-TOKEN"), false);
  });

  it("reads the token again for every request", async () => {
    const client = createOksClient("https://oks.test");
    cookies("XSRF-TOKEN=first");
    await client.POST("/api/v1/auth/logout");
    // The token changes at sign-in.
    cookies("XSRF-TOKEN=second");
    await client.POST("/api/v1/auth/logout");

    assert.equal(sent[0]?.headers.get("X-XSRF-TOKEN"), "first");
    assert.equal(sent[1]?.headers.get("X-XSRF-TOKEN"), "second");
  });

  it("works where there is no document", async () => {
    Reflect.deleteProperty(globalThis, "document");

    await createOksClient("https://oks.test").POST("/api/v1/auth/logout");

    assert.equal(sent[0]?.headers.has("X-XSRF-TOKEN"), false);
  });
});
