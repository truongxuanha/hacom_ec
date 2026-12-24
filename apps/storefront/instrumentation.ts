/** Runs once when a server starts, not in a build. */
export async function register(): Promise<void> {
  if (process.env.NEXT_RUNTIME === "nodejs") {
    const [{ env }, { limitBackendTime }] = await Promise.all([import("./lib/env"), import("./lib/backend-fetch")]);
    try {
      // Before Next.js wraps `fetch` for its cache, which it does when it loads the first page.
      globalThis.fetch = limitBackendTime(globalThis.fetch, env().apiBaseUrl);
    } catch (error) {
      // An error thrown from here is only logged: the server would go on and answer every page with 500.
      console.error(error instanceof Error ? error.message : error);
      process.exit(1);
    }
  }
}
