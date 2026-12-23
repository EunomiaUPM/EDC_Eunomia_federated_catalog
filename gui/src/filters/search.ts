// The filters in the URL, so a filtered list can be shared, reloaded and come back to:
// `?q=rail&theme=["…/TRAN"]&issued={"from":"2026-01-01"}`. Each facet is a parameter with its id.

import type { Filters, Selection } from "./model";

/** The search parameters of a page with filters. */
export interface FilterSearch {
  q?: string;
  [facetId: string]: Selection | undefined;
}

/** One parameter as a selection; whatever is not one is ignored. Typed by hand, `version=2` is a number. */
const asSelection = (value: unknown): Selection | undefined => {
  if (typeof value === "string" || typeof value === "number" || typeof value === "boolean")
    return String(value) || undefined;
  if (Array.isArray(value)) {
    const picked = value.filter((v) => ["string", "number", "boolean"].includes(typeof v)).map(String);
    return picked.length > 0 ? picked : undefined;
  }
  if (value && typeof value === "object") {
    const { from, to } = value as Record<string, unknown>;
    const bounds = { ...(from ? { from: String(from) } : {}), ...(to ? { to: String(to) } : {}) };
    return Object.keys(bounds).length > 0 ? bounds : undefined;
  }
  return undefined;
};

/** For a route's `validateSearch`: only well-formed filters come through. */
export const parseSearch = (search: Record<string, unknown>): FilterSearch =>
  Object.fromEntries(
    Object.entries(search).flatMap(([key, value]) => {
      const selection = key === "q" ? (value === undefined ? undefined : String(value)) : asSelection(value);
      return selection ? [[key, selection]] : [];
    }),
  );

export const filtersFromSearch = ({ q, ...facets }: FilterSearch): Filters => ({
  query: q ?? "",
  facets: facets as Record<string, Selection>,
});

export const searchFromFilters = ({ query, facets }: Filters): FilterSearch => ({
  ...(query ? { q: query } : {}),
  ...facets,
});
