import { describe, expect, it } from "vitest";
import { activeFilters, applyFilters, indexDatasets } from "../engine";
import { NOT_STATED, NO_FILTERS, withSelection, type Selection } from "../model";
import { LICENCE, THEME, datasets } from "./datasets";

const index = indexDatasets(datasets);
const TRACKS = "tracks";
const STATIONS = "stations";
const FORECAST = "forecast";

/** The short ids of the datasets that pass one selection per facet and a free text. */
const matching = (facets: Record<string, Selection>, query = "") =>
  applyFilters(index, { query, facets }).datasets.map((d) => d.id.split(":").pop());

const options = (facet: string, facets: Record<string, Selection> = {}) =>
  applyFilters(index, { query: "", facets })
    .options.get(facet)
    ?.map((o) => [o.label, o.count]);

describe("free text", () => {
  it("finds words in any field, without case or accents", () => {
    expect(matching({}, "PREDICCION obras")).toEqual([TRACKS]);
    expect(matching({}, "adif")).toEqual([TRACKS]);
    expect(matching({}, "text/csv")).toEqual([TRACKS, STATIONS]);
  });

  it("finds a value by the label shown for it", () => {
    expect(matching({}, "transport")).toEqual([TRACKS]);
    expect(matching({}, "weather")).toEqual([FORECAST]);
  });

  it("does not match the state of the copy nor the terms of the offers", () => {
    expect(matching({}, "up to date")).toEqual([]);
    expect(matching({}, "distribute")).toEqual([]);
  });
});

describe("one facet at a time", () => {
  it.each<[string, Selection, string[]]>([
    ["participant", ["did:web:rail.example"], [TRACKS, STATIONS]],
    ["crawl", ["failed"], [FORECAST]],
    ["theme", [`${THEME}/TRAN`, `${THEME}/ENVI`], [TRACKS, FORECAST]],
    ["keyword", ["rail"], [TRACKS, STATIONS]],
    ["publisher", ["urn:org:adif"], [TRACKS]],
    ["license", [`${LICENCE}/CC_BY_4_0`], [TRACKS]],
    ["format", ["http+push"], [STATIONS]],
    ["mediaType", ["text/csv"], [TRACKS, STATIONS]],
    ["endpoint", ["https://rail.example/dsp"], [TRACKS]],
    ["size", { from: "4", to: "6" }, [TRACKS]],
    ["size", { from: "6" }, []],
    ["title", "STATION", [STATIONS]],
    ["identifier", "forecast", [FORECAST]],
    ["offer", ["no"], [FORECAST]],
    ["permits", ["odrl:use"], [TRACKS, STATIONS]],
    ["prohibits", ["odrl:distribute"], [TRACKS]],
    ["obliges", ["odrl:attribute"], [TRACKS]],
    ["restrictedBy", ["odrl:count"], [TRACKS]],
    ["condition", ["odrl:purpose odrl:eq research"], [TRACKS]],
  ])("%s %j", (facet, selection, expected) => {
    expect(matching({ [facet]: selection })).toEqual(expected);
  });

  it("picks the datasets without the field", () => {
    expect(matching({ theme: [NOT_STATED] })).toEqual([STATIONS]);
    expect(matching({ theme: [NOT_STATED, `${THEME}/ENVI`] })).toEqual([STATIONS, FORECAST]);
  });

  it("compares dates by day, bounds included and either one open", () => {
    expect(matching({ issued: { from: "2026-06-01", to: "2026-06-01" } })).toEqual([STATIONS]);
    expect(matching({ issued: { from: "2026-06-01" } })).toEqual([STATIONS, FORECAST]);
    expect(matching({ issued: { to: "2025-12-31" } })).toEqual([TRACKS]);
  });

  it("matches a period covered that overlaps, up to the end of its last month", () => {
    expect(matching({ temporal: { from: "2026-02-28" } })).toEqual([TRACKS]);
    expect(matching({ temporal: { from: "2026-03-01" } })).toEqual([]);
    expect(matching({ temporal: { to: "2008-12-31" } })).toEqual([]);
  });
});

describe("several facets", () => {
  it("narrow each other", () => {
    expect(matching({ keyword: ["rail"], format: ["http+pull"] })).toEqual([TRACKS]);
    expect(matching({ keyword: ["rail"], crawl: ["failed"] })).toEqual([]);
  });

  it("count each option with the other facets on, not with its own", () => {
    expect(options("format", { format: ["http+pull"] })).toEqual([
      ["HTTP pull", 1],
      ["HTTP push", 1],
      ["Not stated", 1],
    ]);
    expect(options("format", { theme: [`${THEME}/TRAN`] })).toEqual([
      ["HTTP pull", 1],
      ["HTTP push", 0],
      ["Not stated", 0],
    ]);
  });
});

describe("fields", () => {
  const facet = (id: string) => index.facets.find((f) => f.id === id);

  it("offers the properties nobody declared, picked by what they hold", () => {
    expect(facet("x.adms:status")).toMatchObject({ kind: "terms", label: "Status", group: "Other properties" });
    expect(facet("x.dct:provenance")).toMatchObject({ kind: "text" });
    expect(matching({ "x.adms:status": ["http://purl.org/adms/status/Completed"] })).toEqual([TRACKS]);
  });

  it("does not offer a declared one twice, however it is written", () => {
    expect(index.facets.filter((f) => f.group === "Other properties").map((f) => f.id)).toEqual([
      "x.dct:provenance",
      "x.adms:status",
    ]);
  });

  it("tells the known ones without data apart", () => {
    expect(index.unused.map((f) => f.id)).toContain("frequency");
    expect(facet("frequency")).toBeUndefined();
  });

  it("leaves out the hidden ones", () => {
    const own = indexDatasets(datasets, ["participant"]);
    expect([...own.facets, ...own.unused].map((f) => f.id)).not.toContain("participant");
  });
});

describe("filters in use", () => {
  it("are one per value, in words, and know what is left without them", () => {
    const filters = {
      query: "",
      facets: { theme: [`${THEME}/TRAN`, NOT_STATED], issued: { from: "2026-01-01" }, title: "rail" },
    };
    expect(activeFilters(index, filters).map((f) => [f.facet, f.value, f.without])).toEqual([
      ["Theme", "Transport", [NOT_STATED]],
      ["Theme", "Not stated", [`${THEME}/TRAN`]],
      ["Issued", "from 2026-01-01", undefined],
      ["Title", "“rail”", undefined],
    ]);
  });

  it("of a field no dataset has any more pass nothing and can still be removed", () => {
    const filters = { query: "", facets: { "x.dcat:landingPage": ["https://gone.example"] } };
    expect(applyFilters(index, filters).datasets).toEqual([]);
    const [gone] = activeFilters(index, filters);
    expect(gone.facet).toBe("Landing page");
    expect(withSelection(filters, gone.facetId, gone.without)).toEqual(NO_FILTERS);
  });
});
