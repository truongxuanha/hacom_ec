import { spawn, type ChildProcess } from "node:child_process";
import { cpSync, existsSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { createServer, type AddressInfo } from "node:net";
import { join } from "node:path";

const ROOT = join(import.meta.dirname, "../..");
/** Next to the application, not in a temporary directory: Turbopack follows no node_modules outside the workspace. */
export const COPY = join(ROOT, ".production-test");
const NEXT = join(ROOT, "node_modules/next/dist/bin/next");
const FILES = [
  "app", "components", "lib", "public", "instrumentation.ts", "next.config.ts", "package.json", "postcss.config.mjs",
  "tsconfig.json",
];

type Settings = Record<string, string>;

function next(args: string[], settings: Settings) {
  // Nothing of the calling shell gets in: a setting there would hide that the build asks for it.
  const env = { PATH: process.env.PATH, HOME: process.env.HOME, NEXT_TELEMETRY_DISABLED: "1", ...settings };
  const child = spawn(process.execPath, [NEXT, ...args], { cwd: COPY, env: env as unknown as NodeJS.ProcessEnv });
  let output = "";
  child.stdout.on("data", (chunk) => (output += chunk));
  child.stderr.on("data", (chunk) => (output += chunk));
  const exit = new Promise<number | null>((resolve) => child.once("exit", resolve));
  return { child, exit, output: () => output };
}

interface Options {
  /** Seconds after which pages and answers are refreshed, in place of the hour. */
  page?: number;
  /** The same for a page that has to do without its related products, in place of the minute. */
  incompletePage?: number;
  /** A directory whose content is added to app/ of the copy: pages that no real build has. */
  extraPages?: string;
}

/** Copies the application and builds it. */
export async function build(
  settings: Settings,
  { page = 3600, incompletePage = 60, extraPages }: Options = {},
): Promise<string> {
  rmSync(COPY, { recursive: true, force: true });
  for (const file of FILES) {
    if (existsSync(join(ROOT, file))) cpSync(join(ROOT, file), join(COPY, file), { recursive: true });
  }
  if (extraPages) cpSync(join(ROOT, extraPages), join(COPY, "app"), { recursive: true });
  setLifetime("lib/api.ts", 3600, page);
  setLifetime("lib/api.ts", 60, incompletePage);
  for (const file of ["[slug]/page.tsx", "[slug]/view/[sort]/[page]/page.tsx", "collections/all/view/[sort]/[page]/page.tsx"]) {
    setLifetime(`app/${file}`, 3600, page);
  }
  const run = next(["build"], settings);
  if ((await run.exit) !== 0) throw new Error(`next build failed:\n${run.output()}`);
  return run.output();
}

function setLifetime(file: string, from: number, to: number): void {
  const code = readFileSync(join(COPY, file), "utf8");
  if (!code.includes(`= ${from};`)) throw new Error(`${file} does not name its lifetime of ${from} seconds`);
  writeFileSync(join(COPY, file), code.replace(`= ${from};`, `= ${to};`));
}

export interface Running {
  origin: string;
  process: ChildProcess;
  output(): string;
  stop(): Promise<void>;
}

/** Starts the build and waits until it answers. Throws with its output when it exits first. */
export async function start(settings: Settings): Promise<Running> {
  const port = await freePort();
  const run = next(["start", "-H", "127.0.0.1", "-p", String(port)], settings);
  const origin = `http://127.0.0.1:${port}`;
  let exited = false;
  void run.exit.then(() => (exited = true));
  for (let i = 0; i < 100; i++) {
    if (exited) throw new Error(`next start ended:\n${run.output()}`);
    // Not a file of public/: those are answered before the server has checked its settings.
    const answered = await fetch(`${origin}/not/a/page`).then((response) => response.status === 404, () => false);
    if (answered) {
      return {
        origin,
        process: run.child,
        output: run.output,
        async stop() {
          run.child.kill();
          await run.exit;
        },
      };
    }
    await new Promise((resolve) => setTimeout(resolve, 100));
  }
  run.child.kill("SIGKILL");
  throw new Error(`next start does not answer:\n${run.output()}`);
}

export async function freePort(): Promise<number> {
  const server = createServer();
  await new Promise<void>((resolve) => server.listen(0, "127.0.0.1", resolve));
  const { port } = server.address() as AddressInfo;
  await new Promise((resolve) => server.close(resolve));
  return port;
}
