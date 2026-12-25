/** The orders of a list. The first one is what a list has without a parameter. */
const SORTS = ["newest", "name-asc", "name-desc"] as const;

export type Sort = (typeof SORTS)[number];

/** What visitors read. */
export const SORT_NAMES: Record<Sort, string> = { newest: "Mới nhất", "name-asc": "Tên A – Z", "name-desc": "Tên Z – A" };

/** Which part of a list of products a page shows. */
export interface Listing {
  sort: Sort;
  /** From 1. */
  page: number;
}

export const FIRST_PAGE: Listing = { sort: "newest", page: 1 };

/** The address of a page of the list at `path`, for visitors and in the API alike. Defaults are left out. */
export function listingHref(path: string, { sort, page }: Listing): string {
  const parameters = new URLSearchParams();
  if (sort !== FIRST_PAGE.sort) parameters.set("sort", sort);
  if (page !== FIRST_PAGE.page) parameters.set("page", String(page));
  return parameters.size > 0 ? `${path}?${parameters}` : path;
}

/** The numbers under a list of several pages: the ends and what is next to the page. null stands for those left out. */
export function shownPages(page: number, total: number): (number | null)[] {
  if (total <= 7) return Array.from({ length: total }, (_, i) => i + 1);
  const around = [page - 1, page, page + 1].filter((it) => it > 1 && it < total);
  return [1, ...(page > 3 ? [null] : []), ...around, ...(page < total - 2 ? [null] : []), total];
}

/** What the internal path of a list says, or null when `listingRewrites` does not make such a path. */
export function parseListing(parameters: { sort: string; page: string }): Listing | null {
  const sort = SORTS.find((known) => known === parameters.sort);
  if (sort === undefined || !/^[1-9]\d{0,3}$/.test(parameters.page)) return null;
  return { sort, page: Number(parameters.page) };
}

/** What the public address of a list says: as `listingRewrites`, for the browser. */
export function readListing(query: Pick<URLSearchParams, "get">): Listing {
  const { sort, page } = FIRST_PAGE;
  return {
    sort: parseListing({ sort: query.get("sort") ?? "", page: "1" })?.sort ?? sort,
    page: parseListing({ sort, page: query.get("page") ?? "" })?.page ?? page,
  };
}

const PAGE = { type: "query", key: "page", value: "(?<page>[2-9]|[1-9]\\d{1,3})" } as const;
const SORT = { type: "query", key: "sort", value: `(?<sort>${SORTS.slice(1).join("|")})` } as const;

/**
 * For next.config.ts: turns the query of a list into a path. A page that reads the query itself is not cached. What
 * is no page number or order, or is the default, stays in the query, where nobody reads it.
 *
 * @param source pattern of the public path
 * @param path the same path in a destination
 */
export function listingRewrites(source: string, path: string) {
  return [
    { source, has: [PAGE, SORT], destination: `${path}/view/:sort/:page` },
    { source, has: [PAGE], destination: `${path}/view/${FIRST_PAGE.sort}/:page` },
    { source, has: [SORT], destination: `${path}/view/:sort/${FIRST_PAGE.page}` },
  ];
}
