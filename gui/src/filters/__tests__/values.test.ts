import { describe, expect, it } from "vitest";
import { daysOf, termsOf } from "../values";

describe("dates", () => {
  it.each([
    ["2026-02-10", "2026-02-10", "2026-02-10"],
    ["2024-02", "2024-02-01", "2024-02-29"],
    ["2016", "2016-01-01", "2016-12-31"],
  ])("%s covers its own days", (value, from, to) => {
    expect(daysOf(value)).toEqual({ from, to });
  });

  it("puts a time on the local day, the one the console shows", () => {
    const local = new Date(2026, 5, 1, 0, 30);
    expect(daysOf(local.toISOString())).toEqual({ from: "2026-06-01", to: "2026-06-01" });
  });

  it("ignores what is not a date", () => {
    expect(daysOf("2026-13-45")).toBeUndefined();
    expect(daysOf("soon")).toBeUndefined();
  });
});

describe("terms", () => {
  it.each([
    ["http://purl.org/adms/status/Completed", "Completed"],
    ["https://creativecommons.org/licenses/by/4.0/", "creativecommons.org/licenses/by/4.0"],
    ["mailto:info@example.org", "info@example.org"],
    ["urn:org:adif", "urn:org:adif"],
  ])("label %s", (value, label) => {
    expect(termsOf({ "@id": value })).toEqual([{ value, label }]);
  });

  it("name a node by its own name and compare it by its id", () => {
    expect(termsOf({ "@id": "urn:org:1", "@type": "foaf:Agent", "foaf:name": "Adif" })).toEqual([
      { value: "urn:org:1", label: "Adif" },
    ]);
  });

  it("read inside a node without id or name, but not its type", () => {
    expect(termsOf({ "@type": "dct:Location", "dcat:bbox": "POLYGON(…)" })).toEqual([
      { value: "POLYGON(…)", label: "POLYGON(…)" },
    ]);
  });
});
