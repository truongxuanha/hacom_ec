import { build } from "../tests/production/storefront";

export default async function globalSetup(): Promise<void> {
  // The build must fit the environment that the servers of the tests name (stub-api.ts).
  await build({ SITE_ENV: "staging" }, { extraPages: "e2e/pages" });
}
