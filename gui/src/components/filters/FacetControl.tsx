import { useState } from "react";
import { Checkbox, Input, cn } from "@eunomia/ui";
import type { FacetOption } from "../../filters/engine";
import {
  pickedInterval,
  pickedTerms,
  pickedText,
  type Facet,
  type Interval,
  type Selection,
} from "../../filters/model";
import { fold } from "../../filters/values";
import { BufferedInput } from "./BufferedInput";

/** Options shown before asking for the rest; with more than these there is also a search. */
const SHORT_LIST = 8;

interface ControlProps {
  facet: Facet;
  options: FacetOption[];
  selection: Selection | undefined;
  onChange: (selection: Selection | undefined) => void;
}

/** What picks the values of one facet, by its kind. */
export function FacetControl({ facet, options, selection, onChange }: ControlProps) {
  switch (facet.kind) {
    case "terms":
      return <OptionList facet={facet} options={options} picked={pickedTerms(selection)} onChange={onChange} />;
    case "text":
      return (
        <BufferedInput
          aria-label={`${facet.label} contains`}
          placeholder="Contains…"
          value={pickedText(selection)}
          onCommit={onChange}
          className="h-8 text-xs"
        />
      );
    case "date":
    case "number":
      return <RangeFields facet={facet} interval={pickedInterval(selection)} onChange={onChange} />;
  }
}

/** The values of a facet with a checkbox and how many datasets each leaves. */
function OptionList({
  facet,
  options,
  picked,
  onChange,
}: {
  facet: Facet;
  options: FacetOption[];
  picked: string[];
  onChange: (picked: string[]) => void;
}) {
  const [term, setTerm] = useState("");
  const [all, setAll] = useState(false);
  const matching = options.filter((o) => fold(`${o.label} ${o.value}`).includes(fold(term)));
  // A picked option is never hidden behind "Show more".
  const shown = all || term ? matching : matching.filter((o, i) => i < SHORT_LIST || picked.includes(o.value));
  const hidden = matching.length - shown.length;

  const toggle = (value: string) =>
    onChange(picked.includes(value) ? picked.filter((v) => v !== value) : [...picked, value]);

  return (
    <div className="flex flex-col gap-1">
      {options.length > SHORT_LIST && (
        <Input
          aria-label={`Search in ${facet.label}`}
          placeholder={`Search ${options.length} values`}
          value={term}
          onChange={(e) => setTerm(e.target.value)}
          onClear={() => setTerm("")}
          className="h-8 text-xs"
        />
      )}
      <ul className="flex flex-col">
        {shown.map((option) => {
          const on = picked.includes(option.value);
          return (
            <li key={option.value}>
              <label
                title={option.value}
                className={cn(
                  "flex min-h-7 cursor-pointer items-center gap-2 rounded px-1 text-xs hover:bg-surface-2",
                  option.count === 0 && !on && "text-muted-foreground",
                )}
              >
                <Checkbox checked={on} onCheckedChange={() => toggle(option.value)} />
                <span className={cn("min-w-0 flex-1 truncate", facet.id === "participant" && "capitalize")}>
                  {option.label}
                </span>
                <span className="tabular-nums text-muted-foreground">{option.count}</span>
              </label>
            </li>
          );
        })}
      </ul>
      {matching.length === 0 && <p className="px-1 text-xs text-muted-foreground">No value matches.</p>}
      {(hidden > 0 || all) && !term && options.length > SHORT_LIST && (
        <button
          type="button"
          onClick={() => setAll(!all)}
          className="self-start px-1 text-xs text-brand-sky hover:underline"
        >
          {all ? "Show fewer" : `Show ${hidden} more`}
        </button>
      )}
    </div>
  );
}

/** The two bounds of a range of dates or amounts; either may stay open. */
function RangeFields({
  facet,
  interval,
  onChange,
}: {
  facet: Facet;
  interval: Interval<string>;
  onChange: (interval: Interval<string>) => void;
}) {
  const type = facet.kind === "date" ? "date" : "number";
  const field = (bound: keyof Interval<string>, label: string) => (
    <label className="flex items-center gap-2 text-xs text-muted-foreground">
      <span className="w-8">{label}</span>
      <BufferedInput
        type={type}
        min={type === "number" ? 0 : undefined}
        step="any"
        aria-label={`${facet.label} ${label.toLowerCase()}`}
        value={interval[bound] ?? ""}
        onCommit={(value) => onChange({ ...interval, [bound]: value || undefined })}
        className="h-8 text-xs"
        containerClassName="flex-1"
      />
    </label>
  );
  return (
    <div className="flex flex-col gap-1.5">
      {field("from", "From")}
      {field("to", "To")}
    </div>
  );
}
