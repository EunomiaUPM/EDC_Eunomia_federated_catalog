import { useMemo, useState, type ReactNode } from "react";
import { SlidersHorizontal } from "lucide-react";
import { Button, CountBadge, cn } from "@eunomia/ui";
import type { OwnedDataset } from "../../data/federation";
import { activeFilters, applyFilters, indexDatasets } from "../../filters/engine";
import { NO_FILTERS, type Filters } from "../../filters/model";
import { ActiveFilters } from "./ActiveFilters";
import { BufferedInput } from "./BufferedInput";
import { FilterPanel } from "./FilterPanel";

/** A list of datasets with its filters: the search and the fields beside it, the ones in use above it. */
export function DatasetExplorer({
  datasets,
  filters,
  onChange,
  hidden,
  toolbar,
  empty,
  children,
}: {
  datasets: OwnedDataset[];
  filters: Filters;
  onChange: (filters: Filters) => void;
  /** Facets this list has no use for (the participant, in the page of one). A constant. */
  hidden?: string[];
  /** Controls at the end of the search row. */
  toolbar?: ReactNode;
  /** Shown when there is no dataset to filter. */
  empty: string;
  /** Draws the datasets that pass; never called with none. */
  children: (datasets: OwnedDataset[]) => ReactNode;
}) {
  const [panel, setPanel] = useState(false);
  const index = useMemo(() => indexDatasets(datasets, hidden), [datasets, hidden]);
  const result = useMemo(() => applyFilters(index, filters), [index, filters]);

  if (datasets.length === 0) return <Notice>{empty}</Notice>;

  return (
    <div className="grid grid-cols-1 items-start gap-5 lg:grid-cols-[16rem_minmax(0,1fr)]">
      {/* Beside the list where it fits; behind a button on narrow screens. */}
      <aside
        id="dataset-filters"
        aria-label="Filters"
        className={cn("lg:block", panel ? "order-2 lg:order-none" : "hidden")}
      >
        <FilterPanel index={index} result={result} filters={filters} onChange={onChange} />
      </aside>

      <div className="contents lg:flex lg:min-w-0 lg:flex-col lg:gap-3">
        <div className="order-1 flex flex-col gap-3 lg:order-none">
          <div className="flex flex-wrap items-center gap-2">
            <BufferedInput
              aria-label="Search datasets"
              placeholder="Search in any field"
              value={filters.query}
              onCommit={(query) => onChange({ ...filters, query })}
              containerClassName="w-80 max-w-full"
            />
            <Button
              variant="outline"
              size="sm"
              className="lg:hidden"
              aria-expanded={panel}
              aria-controls="dataset-filters"
              onClick={() => setPanel(!panel)}
            >
              <SlidersHorizontal /> Filters <CountBadge n={activeFilters(index, filters).length} />
            </Button>
            <span role="status" className="text-xs text-muted-foreground">
              {result.datasets.length === datasets.length
                ? `${datasets.length} ${datasets.length === 1 ? "dataset" : "datasets"}`
                : `${result.datasets.length} of ${datasets.length} datasets`}
            </span>
            {toolbar && <div className="ml-auto">{toolbar}</div>}
          </div>
          <ActiveFilters index={index} filters={filters} onChange={onChange} />
        </div>

        <div className="order-3 min-w-0 lg:order-none">
          {result.datasets.length > 0 ? (
            children(result.datasets)
          ) : (
            <Notice>
              No dataset matches these filters.{" "}
              <Button variant="link" onClick={() => onChange(NO_FILTERS)}>
                Clear all
              </Button>
            </Notice>
          )}
        </div>
      </div>
    </div>
  );
}

const Notice = ({ children }: { children: ReactNode }) => (
  <p className="rounded-lg border border-dashed border-line py-8 text-center text-sm text-foreground-300">{children}</p>
);
