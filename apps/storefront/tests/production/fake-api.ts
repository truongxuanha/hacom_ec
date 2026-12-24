import { createServer, type Server } from "node:http";
import type { AddressInfo } from "node:net";

export interface FakeProduct {
  id: string;
  name: string;
  categoryId: string;
}

/** A backend that answers the three reads of the storefront from what the test put into it, and writes them down. */
export class FakeApi {
  /** Slug → what it leads to. */
  readonly routes = new Map<string, { type: "PRODUCT" | "CATEGORY"; id: string; slug: string; moved: boolean }>();
  /** Slug → product. */
  readonly products = new Map<string, FakeProduct>();
  /**
   * How requests are answered from now on: `failing` is 503, `silent` accepts the connection and never answers,
   * `stalling` sends the headers and half of the body.
   */
  mode: "answering" | "failing" | "silent" | "stalling" = "answering";
  /** For each request whose connection was closed before it had its answer: how long it had been open, in ms. */
  readonly givenUp: number[] = [];
  /** Requests that have no complete answer yet. */
  pending = 0;
  /** Path and internal key of each request since the last call of `takeRequests`. */
  private requests: { path: string; key: string | undefined }[] = [];
  private server: Server | undefined;
  /** Path → what its next answer waits for. */
  private readonly held = new Map<string, Promise<void>>();

  async start(): Promise<string> {
    const server = createServer((request, response) => {
      const path = request.url ?? "";
      this.requests.push({ path, key: request.headers["x-oks-internal-key"]?.toString() });
      const begin = performance.now();
      this.pending++;
      response.once("close", () => {
        this.pending--;
        if (!response.writableFinished) this.givenUp.push(performance.now() - begin);
      });
      if (this.mode === "silent") return;
      // Made now, sent later: a held answer carries what was true when it was asked for.
      const body = this.mode === "failing" ? undefined : this.answer(path);
      const text = JSON.stringify(body ?? {});
      response.writeHead(this.mode === "failing" ? 503 : body === undefined ? 404 : 200, {
        "Content-Type": "application/json",
      });
      if (this.mode === "stalling") {
        response.write(text.slice(0, text.length / 2));
        return;
      }
      const held = this.held.get(path);
      this.held.delete(path);
      if (held === undefined) response.end(text);
      else void held.then(() => response.end(text));
    });
    this.server = server;
    await new Promise<void>((resolve) => server.listen(0, "127.0.0.1", resolve));
    return `http://127.0.0.1:${(server.address() as AddressInfo).port}`;
  }

  stop(): void {
    this.server?.close();
    this.closeConnections();
  }

  /** Ends whatever is waiting for an answer. */
  closeConnections(): void {
    this.server?.closeAllConnections();
  }

  add(slug: string, product: FakeProduct): void {
    this.products.set(slug, product);
    this.routes.set(slug, { type: "PRODUCT", id: product.id, slug, moved: false });
  }

  /** Holds back the next answer for the path until the returned function is called. */
  hold(path: string): () => void {
    let release = () => {};
    this.held.set(path, new Promise((resolve) => (release = resolve)));
    return release;
  }

  takeRequests() {
    return this.requests.splice(0);
  }

  private answer(path: string): unknown {
    const [, kind, slug = "", related] = /^\/api\/v1\/(routes|products)\/([^/]+)(\/related)?$/.exec(path) ?? [];
    if (kind === "routes") return this.routes.get(slug);
    const product = this.products.get(slug);
    if (product === undefined) return undefined;
    if (related) {
      return [...this.products.values()]
        .filter((other) => other.categoryId === product.categoryId && other.id !== product.id)
        .map(({ id, name }) => ({ id, name }));
    }
    return { id: product.id, slug, name: product.name, primaryCategoryId: product.categoryId };
  }
}
