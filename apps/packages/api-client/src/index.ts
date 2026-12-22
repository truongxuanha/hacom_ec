import createClient, { type Middleware } from "openapi-fetch";
import type { paths } from "./schema";

export type { components, paths } from "./schema";

/** The cookie the server sets (see GET /api/v1/auth/csrf) and the header it expects back on a write. */
const CSRF_COOKIE = "XSRF-TOKEN";
const CSRF_HEADER = "X-XSRF-TOKEN";

/** Requests that change nothing on the server need no token. */
const READ_METHODS = new Set(["GET", "HEAD"]);

/** The value of a cookie of the page, or undefined where there is none (no cookie, or no browser). */
function readCookie(name: string): string | undefined {
  if (typeof document === "undefined") {
    return undefined;
  }
  for (const pair of document.cookie.split(";")) {
    const separator = pair.indexOf("=");
    // Compare whole names: "OLD-XSRF-TOKEN" is not the cookie we are after.
    if (separator < 0 || pair.slice(0, separator).trim() !== name) {
      continue;
    }
    const value = pair.slice(separator + 1).trim();
    try {
      return decodeURIComponent(value);
    } catch {
      // Not a percent-encoded value: use it as it is.
      return value;
    }
  }
  return undefined;
}

/** Sends the CSRF token of the session with every request that writes. */
const csrfMiddleware: Middleware = {
  onRequest({ request }) {
    if (READ_METHODS.has(request.method.toUpperCase())) {
      return request;
    }
    const token = readCookie(CSRF_COOKIE);
    if (token !== undefined) {
      request.headers.set(CSRF_HEADER, token);
    }
    return request;
  },
};

/**
 * The client of the OKS API, typed by openapi.json.
 *
 * The admin signs in with a session cookie, so every request carries the cookies of the site and a write carries the
 * CSRF token. Call GET /api/v1/auth/csrf once before the first write of a visitor who has not signed in.
 *
 * @param baseUrl address of the API, such as `https://oks.com.vn`; empty for the site the page came from
 */
export function createOksClient(baseUrl: string) {
  const client = createClient<paths>({ baseUrl, credentials: "include" });
  client.use(csrfMiddleware);
  return client;
}
