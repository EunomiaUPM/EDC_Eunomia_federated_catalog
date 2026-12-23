// What a dataset can be filtered by. A facet reads one field of a dataset and says how it is picked:
//   terms   any of a list of values         (theme, license, format…)
//   text    a piece of text it contains     (title, description…)
//   date    a period it falls in or overlaps (issued, temporal coverage…)
//   number  a range of amounts              (size)
// The engine, the panel and the URL work on any facet, so a new field is only a new entry in `facets.ts`.

import type { OwnedDataset } from "../data/federation";

export const FACET_GROUPS = [
  "Source",
  "Subject",
  "Rights",
  "Offer policies",
  "Distributions",
  "Dates",
  "Responsible parties and upkeep",
  "Text",
  "Other properties",
] as const;
export type FacetGroup = (typeof FACET_GROUPS)[number];

/** One value of a field: what is compared and what is shown. */
export interface Term {
  value: string;
  label: string;
}

/** A closed interval; an open end has no bound. Dates are local days (`YYYY-MM-DD`). */
export interface Interval<T> {
  from?: T;
  to?: T;
}

interface FacetBase {
  /** Key in the URL. */
  id: string;
  label: string;
  group: FacetGroup;
}

export interface TermsFacet extends FacetBase {
  kind: "terms";
  read: (dataset: OwnedDataset) => Term[];
}

export interface TextFacet extends FacetBase {
  kind: "text";
  read: (dataset: OwnedDataset) => string[];
}

export interface DateFacet extends FacetBase {
  kind: "date";
  read: (dataset: OwnedDataset) => Interval<string>[];
}

export interface NumberFacet extends FacetBase {
  kind: "number";
  read: (dataset: OwnedDataset) => number[];
}

export type Facet = TermsFacet | TextFacet | DateFacet | NumberFacet;

/** The value that picks the datasets without the field. */
export const NOT_STATED = "(not stated)";

/** What is picked in a facet: values of a `terms` one, a text, or the bounds of a range. */
export type Selection = string | string[] | Interval<string>;

/** Every filter in use: the free text and one selection per facet, by its id. */
export interface Filters {
  query: string;
  facets: Record<string, Selection>;
}

export const NO_FILTERS: Filters = { query: "", facets: {} };

/** The picked values of a `terms` facet. */
export const pickedTerms = (selection: Selection | undefined): string[] =>
  selection === undefined || (typeof selection === "object" && !Array.isArray(selection))
    ? []
    : [selection].flat().filter(Boolean);

/** The text a `text` facet looks for. */
export const pickedText = (selection: Selection | undefined): string =>
  typeof selection === "string" ? selection : "";

/** The bounds of a `date` or `number` facet. */
export const pickedInterval = (selection: Selection | undefined): Interval<string> =>
  typeof selection === "object" && !Array.isArray(selection) ? selection : {};

/** Whether a selection picks nothing, so it is the same as no selection. */
export const isEmpty = (selection: Selection | undefined): boolean =>
  pickedTerms(selection).length === 0 && !pickedInterval(selection).from && !pickedInterval(selection).to;

/** `filters` with the selection of one facet replaced; an empty one is dropped. */
export const withSelection = (filters: Filters, facetId: string, selection: Selection | undefined): Filters => {
  const { [facetId]: _, ...others } = filters.facets;
  return {
    ...filters,
    facets: selection === undefined || isEmpty(selection) ? others : { ...others, [facetId]: selection },
  };
};
