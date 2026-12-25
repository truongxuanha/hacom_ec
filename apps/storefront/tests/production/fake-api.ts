import { createServer, type Server } from "node:http";
import type { AddressInfo } from "node:net";
import type { components } from "@oks/api-client";

type Schemas = components["schemas"];
type ProductResponse = Schemas["ProductResponse"];

/** What a test says about a product. Whatever it leaves out is missing from the product too. */
export interface FakeProduct extends Partial<Omit<ProductResponse, "slug" | "primaryCategoryId">> {
  id: string;
  name: string;
  categoryId: string | null;
}

export interface FakeCategory {
  id: string;
  name: string;
  /** Slug of the category above it. */
  parent?: string;
  seoTitle?: string;
  seoDescription?: string;
}

/** Fixed by the backend. */
export const PAGE_SIZE = 24;

/** A backend that answers the reads of the storefront from what the test put into it, and writes them down. */
export class FakeApi {
  /** Slug → what it leads to. */
  readonly routes = new Map<string, { type: "PRODUCT" | "CATEGORY"; id: string; slug: string; moved: boolean }>();
  /** Slug → product. */
  readonly products = new Map<string, FakeProduct>();
  /** Slug → category. */
  readonly categories = new Map<string, FakeCategory>();
  /**
   * How requests are answered from now on: `failing` is 503, `silent` accepts the connection and never answers,
   * `stalling` sends the headers and half of the body.
   */
  mode: "answering" | "failing" | "silent" | "stalling" = "answering";
  /** Paths that are answered with 503 while the rest works. */
  readonly failingPaths = new Set<string>();
  /** Paths that are answered with 404 whatever there is, as by a version of the backend that does not know them yet. */
  readonly missingPaths = new Set<string>();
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
      const isFailing = this.mode === "failing" || this.failingPaths.has(path);
      const body = isFailing || this.missingPaths.has(path) ? undefined : this.answer(path);
      const text = JSON.stringify(body ?? {});
      response.writeHead(isFailing ? 503 : body === undefined ? 404 : body === REFUSED ? 400 : 200, {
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

  addCategory(slug: string, category: FakeCategory): void {
    this.categories.set(slug, category);
    this.routes.set(slug, { type: "CATEGORY", id: category.id, slug, moved: false });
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

  private answer(address: string): unknown {
    const { pathname: path, searchParams } = new URL(address, "http://api");
    if (path === "/api/v1/products") return listOf([...this.products], searchParams);
    if (path === "/api/v1/categories") return this.childrenOf(undefined);
    const [, categorySlug, products] = /^\/api\/v1\/categories\/([^/]+)(\/products)?$/.exec(path) ?? [];
    if (categorySlug !== undefined) {
      const category = this.categories.get(categorySlug);
      if (category === undefined) return undefined;
      if (products) return listOf(this.productsIn(categorySlug), searchParams);
      const { id, name, seoTitle = null, seoDescription = null } = category;
      const children = this.childrenOf(categorySlug);
      return { id, name, slug: categorySlug, seoTitle, seoDescription, breadcrumb: this.wayTo(category), children };
    }
    const [, kind, slug = "", related] = /^\/api\/v1\/(routes|products)\/([^/]+)(\/related)?$/.exec(path) ?? [];
    if (kind === "routes") return this.routes.get(slug);
    const product = this.products.get(slug);
    if (product === undefined) return undefined;
    if (related) {
      if (product.categoryId === null) return [];
      return [...this.products]
        .filter(([, other]) => other.categoryId === product.categoryId && other.id !== product.id)
        .slice(0, 5)
        .map(([otherSlug, other]) => cardOf(otherSlug, other));
    }
    return pageOf(slug, product);
  }

  private childrenOf(parent: string | undefined): Schemas["CategoryLinkResponse"][] {
    return [...this.categories]
      .filter(([, category]) => category.parent === parent)
      .map(([slug, { id, name }]) => ({ id, name, slug, productCount: this.productsIn(slug).length }));
  }

  private wayTo({ parent }: FakeCategory): Schemas["BreadcrumbResponse"][] {
    const above = parent === undefined ? undefined : this.categories.get(parent);
    return parent === undefined || above === undefined ? [] : [...this.wayTo(above), { name: above.name, slug: parent }];
  }

  /** Those of the category and of every one below it. */
  private productsIn(slug: string): [string, FakeProduct][] {
    const below = [...this.categories].filter(([, { parent }]) => parent === slug);
    const own = [...this.products].filter(([, { categoryId }]) => categoryId === this.categories.get(slug)?.id);
    return [...own, ...below.flatMap(([child]) => this.productsIn(child))];
  }
}

/** The answer to parameters that the backend does not take. */
const REFUSED = {};

function listOf(products: [string, FakeProduct][], parameters: URLSearchParams): unknown {
  const page = parameters.get("page") ?? "1";
  const sort = parameters.get("sort") ?? "newest";
  if (!/^[1-9]\d{0,3}$/.test(page) || !["newest", "name-asc", "name-desc"].includes(sort)) return REFUSED;
  const totalPages = Math.ceil(products.length / PAGE_SIZE);
  if (Number(page) > Math.max(1, totalPages)) return undefined;
  const byName = (a: FakeProduct, b: FakeProduct) => a.name.localeCompare(b.name, "vi");
  const sorted = products.toSorted(([, a], [, b]) => {
    if (sort === "newest") return a.id < b.id ? 1 : -1;
    return sort === "name-asc" ? byName(a, b) : byName(b, a);
  });
  const items = sorted.slice((Number(page) - 1) * PAGE_SIZE, Number(page) * PAGE_SIZE);
  return {
    items: items.map(([slug, product]) => cardOf(slug, product)),
    page: Number(page),
    pageSize: PAGE_SIZE,
    totalItems: products.length,
    totalPages,
  } satisfies Schemas["ProductListResponse"];
}

function pageOf(slug: string, { categoryId, ...product }: FakeProduct): ProductResponse {
  return {
    slug,
    primaryCategoryId: categoryId,
    brand: null,
    breadcrumb: [],
    descriptionHtml: null,
    documents: [],
    media: [],
    seoDescription: null,
    seoTitle: null,
    specifications: [],
    summary: null,
    // A product has at least one variant. Its id only has to be a UUID of its own.
    variants: [{ id: product.id.replace("-7abc-", "-7abd-"), name: null, price: null, sku: null }],
    ...product,
  };
}

function cardOf(slug: string, product: FakeProduct): Schemas["ProductCardResponse"] {
  const { id, name, brand, media, variants } = pageOf(slug, product);
  const [variant] = variants;
  if (variant === undefined) throw new Error(`${slug} has no variant`);
  return {
    id,
    slug,
    name,
    brandName: brand?.name ?? null,
    image: media[0] ?? null,
    price: variant.price,
    sku: variant.sku,
    variantId: variant.id,
  };
}
