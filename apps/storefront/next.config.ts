import { join } from "node:path";
import type { NextConfig } from "next";
import { FIRST_PAGE, listingRewrites } from "./lib/listing";

// Decided when the application is built: `next build` writes the headers into its output. Without a setting it is the
// safe one. lib/env.ts refuses to start such a build in production, and the other way round.
const noindex = process.env.SITE_ENV !== "production";

const config: NextConfig = {
  transpilePackages: ["@oks/api-client"],
  poweredByHeader: false,
  // `next dev` would write an AGENTS.md into the application.
  agentRules: false,
  env: { BUILT_WITH_NOINDEX: String(noindex) },
  // Pages are kept in memory only. On disk nothing would bound them, and anyone can ask for slugs that do not exist.
  // Not enough for the whole site: 256 MB hold about 660 pages of products or 340 pages of lists, with the answers they were
  // made from (measured with made-up data on 25/12/2026). Beyond that, the least recently used goes and is made anew when
  // somebody asks for it. Raise it only together with the heap, after measuring: docs/runbook.md, section 12.
  cacheHandler: join(process.cwd(), "lib/page-cache.ts"),
  cacheMaxMemorySize: 256 * 1024 * 1024,
  async rewrites() {
    const all = "/collections/all";
    return {
      // The paths that the rules below lead to are not addresses: each would be a second one of the same page. This
      // goes by what the visitor asked for, not by what a rule made of it.
      beforeFiles: ["/:slug", all].map((path) => ({ source: `${path}/view/:rest*`, destination: "/not/a/page" })),
      afterFiles: [
        // Any path of one part: the pattern sees "%61" where the page sees "a". Files and other routes come first.
        ...listingRewrites("/:slug", "/:slug"),
        ...listingRewrites(all, all),
        // It has no page of its own: without a parameter, the build would render it, and has no backend to ask.
        { source: all, destination: `${all}/view/${FIRST_PAGE.sort}/${FIRST_PAGE.page}` },
      ],
      fallback: [],
    };
  },
  async headers() {
    return noindex ? [{ source: "/:path*", headers: [{ key: "X-Robots-Tag", value: "noindex" }] }] : [];
  },
};

export default config;
