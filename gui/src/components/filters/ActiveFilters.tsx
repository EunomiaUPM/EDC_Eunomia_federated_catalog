import { X } from "lucide-react";
import { Button } from "@eunomia/ui";
import { activeFilters, type DatasetIndex } from "../../filters/engine";
import { NO_FILTERS, withSelection, type Filters } from "../../filters/model";

/** The filters in use, each removable on its own, and a way to drop them all. */
export function ActiveFilters({
  index,
  filters,
  onChange,
}: {
  index: DatasetIndex;
  filters: Filters;
  onChange: (filters: Filters) => void;
}) {
  const active = activeFilters(index, filters);
  if (active.length === 0 && !filters.query) return null;
  return (
    <div className="flex flex-wrap items-center gap-1.5">
      {active.map(({ key, facetId, facet, value, without }) => (
        <button
          key={key}
          type="button"
          aria-label={`Remove filter ${facet}: ${value}`}
          title={`${facet}: ${value}`}
          onClick={() => onChange(withSelection(filters, facetId, without))}
          className="inline-flex min-h-7 max-w-xs items-center gap-1 rounded-md border border-line bg-surface-2 px-2 text-xs hover:border-brand-sky"
        >
          <span className="shrink-0 text-muted-foreground">{facet}:</span>
          <span className="truncate font-medium">{value}</span>
          <X className="h-3 w-3 shrink-0 text-muted-foreground" />
        </button>
      ))}
      <Button variant="link" size="sm" onClick={() => onChange(NO_FILTERS)}>
        Clear all
      </Button>
    </div>
  );
}
