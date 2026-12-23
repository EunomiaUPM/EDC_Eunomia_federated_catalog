import { useId, useState } from "react";
import { CountBadge, DisclosureArrow, DisclosurePanel, Input } from "@eunomia/ui";
import type { DatasetIndex, FilterResult } from "../../filters/engine";
import {
  FACET_GROUPS,
  isEmpty,
  pickedTerms,
  withSelection,
  type Facet,
  type Filters,
  type Selection,
} from "../../filters/model";
import { fold } from "../../filters/values";
import { FacetControl } from "./FacetControl";

/** The fields most searches start from, open from the beginning. */
const OPEN_AT_FIRST = new Set(["participant", "theme", "keyword", "format"]);

/** Every field the datasets can be filtered by, grouped, each with its values. */
export function FilterPanel({
  index,
  result,
  filters,
  onChange,
}: {
  index: DatasetIndex;
  result: FilterResult;
  filters: Filters;
  onChange: (filters: Filters) => void;
}) {
  const [field, setField] = useState("");
  const facets = index.facets.filter((facet) => fold(facet.label).includes(fold(field)));

  return (
    <div className="flex flex-col gap-4">
      <Input
        aria-label="Find a field"
        placeholder={`Find a field (${index.facets.length})`}
        value={field}
        onChange={(e) => setField(e.target.value)}
        onClear={() => setField("")}
        className="h-8 text-xs"
      />
      {FACET_GROUPS.map((group) => {
        const own = facets.filter((facet) => facet.group === group);
        if (own.length === 0) return null;
        return (
          <section key={group} aria-label={group} className="flex flex-col">
            <h2 className="pb-1 text-2xs font-semibold uppercase tracking-wide text-muted-foreground">{group}</h2>
            {own.map((facet) => (
              <FacetSection
                key={facet.id}
                facet={facet}
                options={result.options.get(facet.id) ?? []}
                selection={filters.facets[facet.id]}
                onChange={(selection) => onChange(withSelection(filters, facet.id, selection))}
              />
            ))}
          </section>
        );
      })}
      {facets.length === 0 && <p className="text-xs text-muted-foreground">No field matches.</p>}
      {index.unused.length > 0 && !field && (
        <p className="text-xs text-muted-foreground">
          Not used by any dataset: {index.unused.map((facet) => facet.label).join(", ")}.
        </p>
      )}
    </div>
  );
}

/** One field, folded until it is opened or has something picked. */
function FacetSection({
  facet,
  options,
  selection,
  onChange,
}: {
  facet: Facet;
  options: React.ComponentProps<typeof FacetControl>["options"];
  selection: Selection | undefined;
  onChange: (selection: Selection | undefined) => void;
}) {
  const [open, setOpen] = useState(OPEN_AT_FIRST.has(facet.id) || !isEmpty(selection));
  const panelId = useId();
  const picked = facet.kind === "terms" ? pickedTerms(selection).length : Number(!isEmpty(selection));

  return (
    <div className="border-t border-line">
      <button
        type="button"
        aria-expanded={open}
        aria-controls={panelId}
        onClick={() => setOpen(!open)}
        className="flex min-h-9 w-full items-center gap-2 text-left text-sm font-medium hover:text-brand-sky"
      >
        <span className="min-w-0 flex-1 truncate">{facet.label}</span>
        <CountBadge n={picked} />
        <DisclosureArrow open={open} />
      </button>
      <DisclosurePanel id={panelId} open={open}>
        <div className="pb-3">
          <FacetControl facet={facet} options={options} selection={selection} onChange={onChange} />
        </div>
      </DisclosurePanel>
    </div>
  );
}
