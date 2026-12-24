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
  /** Every request answers 503 while it is set. */
  isDown = false;
  /** Path and internal key of each request since the last call of `takeRequests`. */
  private requests: { path: string; key: string | undefined }[] = [];
  private server: Server | undefined;

  async start(): Promise<string> {
    const server = createServer((request, response) => {
      const path = request.url ?? "";
      this.requests.push({ path, key: request.headers["x-oks-internal-key"]?.toString() });
      const body = this.isDown ? undefined : this.answer(path);
      response.writeHead(this.isDown ? 503 : body === undefined ? 404 : 200, { "Content-Type": "application/json" });
      response.end(JSON.stringify(body ?? {}));
    });
    this.server = server;
    await new Promise<void>((resolve) => server.listen(0, "127.0.0.1", resolve));
    return `http://127.0.0.1:${(server.address() as AddressInfo).port}`;
  }

  stop(): void {
    this.server?.close();
    this.server?.closeAllConnections();
  }

  add(slug: string, product: FakeProduct): void {
    this.products.set(slug, product);
    this.routes.set(slug, { type: "PRODUCT", id: product.id, slug, moved: false });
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
