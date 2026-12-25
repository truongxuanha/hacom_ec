import { describe, expect, it } from "vitest";
import { listingHref, parseListing } from "./listing";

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
