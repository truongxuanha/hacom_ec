import "server-only";

const SITE_ENVS = ["development", "staging", "production"] as const;

export interface Env {
  /** Origin of the backend as this server reaches it, such as `http://api:8080`. */
  readonly apiBaseUrl: string;
  /** Sent to the backend, which then does not count the request into the limit for visitors. */
  readonly internalKey: string;
  /** The backend sends it to have pages refreshed. */
  readonly revalidateKey: string;
  /** Origin of the site as visitors see it. */
  readonly siteUrl: string;
  readonly siteEnv: (typeof SITE_ENVS)[number];
}

/** The rule of the backend: a header carries nothing else unchanged. */
const USABLE_KEY = /^[!-~]{32,}$/;

function isOrigin(text: string): boolean {
  const url = URL.parse(text);
  return url !== null && /^https?:$/.test(url.protocol) && url.origin === text;
}

/**
 * Checks the settings.
 *
 * @throws Error naming every setting that cannot be used, never with a value: it may be a key
 */
export function readEnv(source: Readonly<Record<string, string | undefined>>): Env {
  const problems: string[] = [];
  const read = (name: string, isValid: (value: string) => boolean, rule: string): string => {
    const value = source[name] ?? "";
    if (!isValid(value)) problems.push(`${name} must be ${rule}`);
    return value;
  };
  const key = "at least 32 characters of visible ASCII without spaces";

  const siteEnv = SITE_ENVS.find((name) => name === source.SITE_ENV) ?? "development";
  read("SITE_ENV", (value) => value === siteEnv, `one of ${SITE_ENVS.join(", ")}`);
  const production = siteEnv === "production";

  const result: Env = {
    apiBaseUrl: read("OKS_API_BASE_URL", isOrigin, "http(s)://host[:port], without a slash at the end"),
    internalKey: read("OKS_INTERNAL_KEY", (value) => USABLE_KEY.test(value), key),
    revalidateKey: read("OKS_REVALIDATE_KEY", (value) => USABLE_KEY.test(value), key),
    siteUrl: read(
      "SITE_URL",
      (value) => isOrigin(value) && (!production || value.startsWith("https:")),
      "http(s)://host[:port], without a slash at the end, and https in production",
    ),
    siteEnv,
  };

  if (result.internalKey !== "" && result.internalKey === result.revalidateKey) {
    problems.push("OKS_REVALIDATE_KEY must differ from OKS_INTERNAL_KEY");
  }
  // Set by next.config.ts at build time, when the noindex header is decided; unset outside a build.
  const builtWithNoindex = process.env.BUILT_WITH_NOINDEX;
  if (builtWithNoindex && builtWithNoindex !== String(!production)) {
    problems.push("SITE_ENV must be the one the application was built with: search engines were told so in the build");
  }

  if (problems.length > 0) {
    throw new Error(`The storefront cannot run with these settings:\n- ${problems.join("\n- ")}`);
  }
  return result;
}

let checked: Env | undefined;

/** The settings of this server. Read on first use and not on import: `next build` has none of them. */
export function env(): Env {
  return (checked ??= readEnv(process.env));
}
