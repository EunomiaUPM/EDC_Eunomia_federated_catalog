import { describe, expect, it } from "vitest";
import { filtersFromSearch, parseSearch, searchFromFilters } from "../search";

describe("filters in the URL", () => {
  it("come back as they were", () => {
    const filters = {
      query: "rail",
      facets: { theme: ["a", "b"], issued: { from: "2026-01-01" }, title: "track", "x.adms:status": ["c"] },
    };
    expect(filtersFromSearch(parseSearch(searchFromFilters(filters)))).toEqual(filters);
  });

  it("keep the links with a single participant working", () => {
    expect(parseSearch({ participant: "did:web:rail.example" })).toEqual({ participant: "did:web:rail.example" });
  });

  it("read as text what the router takes for a number", () => {
    expect(parseSearch({ q: 2026, version: 2, size: { from: 4 } })).toEqual({
      q: "2026",
      version: "2",
      size: { from: "4" },
    });
  });

  it("drop what is not a filter", () => {
    expect(parseSearch({ theme: [], issued: { other: 1 }, format: null, title: "", keyword: [{}] })).toEqual({});
  });
});
