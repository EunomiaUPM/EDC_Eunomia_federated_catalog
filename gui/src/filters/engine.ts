// Faceted search over the crawled datasets: which ones pass the filters, and how many each option of
// each facet would leave. Values of one facet add up (any of them); facets narrow each other (all of them).

import type { OwnedDataset } from "../data/federation";
import { KNOWN_FACETS, OTHER_PREFIX, otherFacets, otherLabel } from "./facets";
import {
  NOT_STATED,
  isEmpty,
  pickedInterval,
  pickedTerms,
  pickedText,
  type Facet,
  type FacetGroup,
  type Filters,
  type Interval,
  type Selection,
  type Term,
} from "./model";
import { deepTexts, fold } from "./values";

/** A dataset with every facet already read, so filtering again does not parse it again. */
interface Entry {
  dataset: OwnedDataset;
  /** Everything the free text looks in, folded. */
  haystack: string;
  terms: Map<string, Set<string>>;
  texts: Map<string, string[]>;
  intervals: Map<string, Interval<string | number>[]>;
}

/** The datasets ready to be filtered, with the facets at least one of them has a value for. */
export interface DatasetIndex {
  entries: Entry[];
  facets: Facet[];
  /** Known fields no dataset uses. */
  unused: Facet[];
  /** The label of each value of each `terms` facet, the first one seen. */
  labels: Map<string, Map<string, string>>;
}

/** One option of a `terms` facet and how many datasets it would leave with the other filters on. */
export interface FacetOption extends Term {
  count: number;
}

export interface FilterResult {
  datasets: OwnedDataset[];
  options: Map<string, FacetOption[]>;
}

/** One selection in words, to show it as a removable chip. */
export interface ActiveFilter {
  key: string;
  facet: string;
  value: string;
  /** The filters without it. */
  without: Selection | undefined;
  facetId: string;
}

/** Two values of a facet with the same label (two licences called `terms`) show the whole value instead. */
const disambiguate = (labels: Map<string, string>): Map<string, string> => {
  const uses = new Map<string, number>();
  for (const label of labels.values()) uses.set(label, (uses.get(label) ?? 0) + 1);
  return new Map([...labels].map(([value, label]) => [value, uses.get(label)! > 1 ? value : label]));
};

/** Labels the free text skips: they are about the copy or the offers, and nearly every dataset has them. */
const NOT_SEARCHED = new Set<FacetGroup>(["Source", "Offer policies"]);

/** What the free text searches: the metadata and its labels, not the ids and terms of the offers. */
const haystackOf = (dataset: OwnedDataset, labels: string[]): string => {
  const { hasPolicy: _, ...metadata } = dataset.node;
  return fold([...deepTexts(metadata), dataset.participant.nick, dataset.participant.id, ...labels].join("\n"));
};

/** Reads every facet of every dataset once. `hidden` leaves out the facets a screen has no use for. */
export const indexDatasets = (datasets: OwnedDataset[], hidden: string[] = []): DatasetIndex => {
  const candidates = [...KNOWN_FACETS, ...otherFacets(datasets)].filter((facet) => !hidden.includes(facet.id));
  const labels = new Map<string, Map<string, string>>();
  const used = new Set<string>();

  const entries = datasets.map((dataset): Entry => {
    const entry: Entry = { dataset, haystack: "", terms: new Map(), texts: new Map(), intervals: new Map() };
    const shown: string[] = [];
    for (const facet of candidates) {
      const count = readInto(entry, facet, (term) => {
        const known = labels.get(facet.id) ?? new Map<string, string>();
        if (!known.has(term.value)) known.set(term.value, term.label);
        labels.set(facet.id, known);
        if (!NOT_SEARCHED.has(facet.group)) shown.push(term.label);
      });
      if (count > 0) used.add(facet.id);
    }
    entry.haystack = haystackOf(dataset, shown);
    return entry;
  });

  return {
    entries,
    facets: candidates.filter((facet) => used.has(facet.id)),
    unused: candidates.filter((facet) => !used.has(facet.id)),
    labels: new Map([...labels].map(([id, known]) => [id, disambiguate(known)])),
  };
};

/** Reads one facet of a dataset into its entry; answers how many values it found. */
const readInto = (entry: Entry, facet: Facet, onTerm: (term: Term) => void): number => {
  switch (facet.kind) {
    case "terms": {
      const terms = facet.read(entry.dataset);
      terms.forEach(onTerm);
      entry.terms.set(facet.id, new Set(terms.map((term) => term.value)));
      return terms.length;
    }
    case "text": {
      const texts = facet.read(entry.dataset).filter(Boolean).map(fold);
      entry.texts.set(facet.id, texts);
      return texts.length;
    }
    case "date": {
      const intervals = facet.read(entry.dataset);
      entry.intervals.set(facet.id, intervals);
      return intervals.length;
    }
    case "number": {
      const intervals = facet.read(entry.dataset).map((n) => ({ from: n, to: n }));
      entry.intervals.set(facet.id, intervals);
      return intervals.length;
    }
  }
};

/** Whether two intervals share a point; an open end reaches as far as needed. */
const overlaps = <T extends string | number>(a: Interval<T>, b: Interval<T>): boolean =>
  (a.from === undefined || b.to === undefined || a.from <= b.to) &&
  (b.from === undefined || a.to === undefined || b.from <= a.to);

const numeric = (bound: string | undefined): number | undefined =>
  bound === undefined || bound === "" || Number.isNaN(Number(bound)) ? undefined : Number(bound);

/** Whether a dataset passes the selection of one facet. */
const passes = (entry: Entry, facet: Facet, selection: Selection): boolean => {
  switch (facet.kind) {
    case "terms": {
      const values = entry.terms.get(facet.id) ?? new Set();
      return pickedTerms(selection).some((picked) => (picked === NOT_STATED ? values.size === 0 : values.has(picked)));
    }
    case "text": {
      const wanted = fold(pickedText(selection));
      return (entry.texts.get(facet.id) ?? []).some((text) => text.includes(wanted));
    }
    case "date": {
      const { from, to } = pickedInterval(selection);
      return (entry.intervals.get(facet.id) ?? []).some((i) => overlaps(i, { from: from || undefined, to: to || undefined }));
    }
    case "number": {
      const { from, to } = pickedInterval(selection);
      return (entry.intervals.get(facet.id) ?? []).some((i) => overlaps(i, { from: numeric(from), to: numeric(to) }));
    }
  }
};

/** Whether every word of the free text is somewhere in the dataset. */
const matchesQuery = (entry: Entry, query: string): boolean =>
  fold(query)
    .split(/\s+/)
    .every((word) => entry.haystack.includes(word));

/** The datasets that pass the filters, and the options of each facet with their counts. */
export const applyFilters = (index: DatasetIndex, filters: Filters): FilterResult => {
  const active = Object.entries(filters.facets).filter(([, selection]) => !isEmpty(selection));
  const byId = new Map([...index.facets, ...index.unused].map((facet) => [facet.id, facet]));
  const counts = new Map(index.facets.map((facet) => [facet.id, new Map<string, number>()]));
  const datasets: OwnedDataset[] = [];

  const count = (entry: Entry, facet: Facet) => {
    if (facet.kind !== "terms") return;
    const tally = counts.get(facet.id)!;
    const values = entry.terms.get(facet.id) ?? new Set();
    for (const value of values.size > 0 ? values : [NOT_STATED]) tally.set(value, (tally.get(value) ?? 0) + 1);
  };

  for (const entry of index.entries) {
    if (!matchesQuery(entry, filters.query)) continue;
    // A facet nobody has any more passes nothing.
    const failed = active.filter(([id, selection]) => {
      const facet = byId.get(id);
      return !facet || !passes(entry, facet, selection);
    });
    if (failed.length === 0) {
      datasets.push(entry.dataset);
      index.facets.forEach((facet) => count(entry, facet));
    } else if (failed.length === 1) {
      // Only this facet leaves it out, so picking one of its values there would bring it back.
      const facet = byId.get(failed[0][0]);
      if (facet && counts.has(facet.id)) count(entry, facet);
    }
  }
  return { datasets, options: optionsOf(index, counts) };
};

/** Every option of each `terms` facet, most used first whatever the filters, so they stay in place. */
const optionsOf = (index: DatasetIndex, counts: Map<string, Map<string, number>>): Map<string, FacetOption[]> => {
  const options = new Map<string, FacetOption[]>();
  for (const facet of index.facets) {
    if (facet.kind !== "terms") continue;
    const totals = new Map<string, number>();
    let without = 0;
    for (const entry of index.entries) {
      const values = entry.terms.get(facet.id)!;
      if (values.size === 0) without++;
      for (const value of values) totals.set(value, (totals.get(value) ?? 0) + 1);
    }
    const tally = counts.get(facet.id)!;
    const listed = [...totals]
      .map(([value, total]) => ({ value, label: index.labels.get(facet.id)?.get(value) ?? value, total }))
      .sort((a, b) => b.total - a.total || a.label.localeCompare(b.label))
      .map(({ value, label }) => ({ value, label, count: tally.get(value) ?? 0 }));
    if (without > 0) listed.push({ value: NOT_STATED, label: "Not stated", count: tally.get(NOT_STATED) ?? 0 });
    options.set(facet.id, listed);
  }
  return options;
};

/** `2026-01-01 – 2026-06-30`, `from 2026-01-01` or `up to 2026-06-30`. */
const intervalLabel = ({ from, to }: Interval<string>): string =>
  from && to ? `${from} – ${to}` : from ? `from ${from}` : `up to ${to}`;

/** The filters in use, one per picked value, in words. */
export const activeFilters = (index: DatasetIndex, filters: Filters): ActiveFilter[] => {
  const known = new Map([...index.facets, ...index.unused].map((facet) => [facet.id, facet]));
  return Object.entries(filters.facets)
    .filter(([, selection]) => !isEmpty(selection))
    .flatMap(([facetId, selection]): ActiveFilter[] => {
      const facet = known.get(facetId)?.label ?? (facetId.startsWith(OTHER_PREFIX) ? otherLabel(facetId) : facetId);
      const one = (value: string): ActiveFilter => ({ key: facetId, facetId, facet, value, without: undefined });
      if (typeof selection === "object" && !Array.isArray(selection)) return [one(intervalLabel(selection))];
      if (known.get(facetId)?.kind === "text") return [one(`“${pickedText(selection)}”`)];
      const picked = pickedTerms(selection);
      return picked.map((value) => ({
        ...one(value === NOT_STATED ? "Not stated" : (index.labels.get(facetId)?.get(value) ?? value)),
        key: `${facetId}|${value}`,
        without: picked.filter((other) => other !== value),
      }));
    });
};
