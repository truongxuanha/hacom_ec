import { describe, expect, it } from "vitest";
import { listingHref, parseListing, readListing, shownPages } from "./listing";

describe("listingHref", () => {
  it.each([
    ["newest", 1, "/van"],
    ["newest", 2, "/van?page=2"],
    ["name-asc", 1, "/van?sort=name-asc"],
    ["name-desc", 27, "/van?sort=name-desc&page=27"],
  ] as const)("has only what is not the default: %s, page %i", (sort, page, href) => {
    expect(listingHref("/van", { sort, page })).toBe(href);
  });
});

describe("parseListing", () => {
  it.each([
    ["newest", "1"],
    ["name-asc", "9999"],
  ])("reads %s, page %s", (sort, page) => {
    expect(parseListing({ sort, page })).toEqual({ sort, page: Number(page) });
  });

  it.each([
    ["evil", "1"],
    ["", "1"],
    ["newest", "0"],
    ["newest", "02"],
    ["newest", "10000"],
    ["newest", "1e3"],
    ["newest", ""],
  ])("refuses sort %j with page %j", (sort, page) => {
    expect(parseListing({ sort, page })).toBeNull();
  });
});

describe("readListing", () => {
  it.each([
    ["", "newest", 1],
    ["page=2", "newest", 2],
    ["sort=name-asc&page=27&utm_source=zalo", "name-asc", 27],
    ["sort=evil&page=2", "newest", 2],
    ["sort=name-desc&page=02", "name-desc", 1],
    ["page=10000", "newest", 1],
  ])("reads %j like the rewrites", (query, sort, page) => {
    expect(readListing(new URLSearchParams(query))).toEqual({ sort, page });
  });
});

describe("shownPages", () => {
  it.each([
    [1, 1, "1"],
    [1, 2, "1 2"],
    [2, 2, "1 2"],
    [4, 7, "1 2 3 4 5 6 7"],
    [1, 8, "1 2 … 8"],
    [3, 8, "1 2 3 4 … 8"],
    [4, 8, "1 … 3 4 5 … 8"],
    [6, 8, "1 … 5 6 7 8"],
    [8, 8, "1 … 7 8"],
    [1, 27, "1 2 … 27"],
    [2, 27, "1 2 3 … 27"],
    [14, 27, "1 … 13 14 15 … 27"],
    [26, 27, "1 … 25 26 27"],
    [27, 27, "1 … 26 27"],
  ])("page %i of %i", (page, total, shown) => {
    expect(shownPages(page, total).map((it) => it ?? "…").join(" ")).toBe(shown);
  });
});
