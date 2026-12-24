/** Runs once when a server starts, not in a build. */
export async function register(): Promise<void> {
  if (process.env.NEXT_RUNTIME === "nodejs") {
    const { env } = await import("./lib/env");
    try {
      env();
    } catch (error) {
      // An error thrown from here is only logged: the server would go on and answer every page with 500.
      console.error(error instanceof Error ? error.message : error);
      process.exit(1);
    }
  }
}
