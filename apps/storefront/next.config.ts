import type { NextConfig } from "next";

// Decided when the application is built: `next build` writes the headers into its output. Without a setting it is the
// safe one. lib/env.ts refuses to start such a build in production, and the other way round.
const noindex = process.env.SITE_ENV !== "production";

const config: NextConfig = {
  transpilePackages: ["@oks/api-client"],
  poweredByHeader: false,
  env: { BUILT_WITH_NOINDEX: String(noindex) },
  // Pages are kept in memory only. On disk nothing bounds them, and anyone can ask for slugs that do not exist.
  // About 700 pages of the site at 200 KB each (HTML and React data) fit; beyond that, the least recently used goes.
  cacheMaxMemorySize: 256 * 1024 * 1024,
  experimental: {
    // Not in the documentation, only in the types of Next.js (config-shared.d.ts); tests/production checks the disk.
    isrFlushToDisk: false,
  },
  async headers() {
    return noindex ? [{ source: "/:path*", headers: [{ key: "X-Robots-Tag", value: "noindex" }] }] : [];
  },
};

export default config;
