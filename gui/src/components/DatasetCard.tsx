import { useId, useState } from "react";
import { Link } from "@tanstack/react-router";
import { ArrowUpRight, Calendar, Layers, ShieldCheck } from "lucide-react";
import {
  Badge,
  Card,
  CardContent,
  CardFooter,
  CardHeader,
  DisclosureArrow,
  DisclosurePanel,
  FormatDate,
  Heading,
} from "@eunomia/ui";
import { DcatVocabularies } from "../data/dcat";
import { dspTitle, idOf, type DatasetView } from "../data/dsp";
import { Odrl } from "../data/odrl";

/** A dataset of a participant's catalog, as the ds-protocol console's dataset card. */
export function DatasetCard({
  dataset,
  participantId,
  owner,
  fromAllDatasets = false,
}: {
  dataset: DatasetView;
  participantId: string;
  /** Shown in cross-participant lists. */
  owner?: string;
  /** Opened from "All datasets": the sidebar keeps that entry active. */
  fromAllDatasets?: boolean;
}) {
  const [open, setOpen] = useState(false);
  const panelId = useId();
  const { policies, distributions } = dataset;

  return (
    <Card variant="interactive" className="group flex h-full flex-col justify-between transition-all duration-200">
      <CardHeader className="space-y-1.5 p-4 pb-2.5">
        <Link
          to="/catalog/participant/$participantId/dataset/$datasetId"
          params={{ participantId, datasetId: dataset.id }}
          state={{ fromAllDatasets }}
        >
          <div className="flex items-start justify-between gap-2">
            <Heading
              level="h5"
              className="!mb-0 line-clamp-1 font-semibold text-foreground underline-offset-2 hover:underline group-hover:text-brand-sky"
            >
              {dataset.title || "Untitled Dataset"}
            </Heading>
            <ArrowUpRight className="mt-0.5 h-4 w-4 flex-shrink-0 text-muted-foreground transition-colors group-hover:text-brand-sky" />
          </div>
        </Link>
        {owner && <p className="text-xs font-medium capitalize text-foreground-300">{owner}</p>}
        {dataset.description && (
          <p className="line-clamp-2 text-xs leading-relaxed text-muted-foreground">{dataset.description}</p>
        )}
      </CardHeader>

      <CardContent className="space-y-2.5 px-4 pb-3">
        {(dataset.themes.length > 0 || dataset.keywords.length > 0) && (
          <div className="flex flex-wrap gap-1">
            {dataset.themes.map((t) => (
              <span key={t} title={t} className="rounded bg-brand-sky/10 px-1.5 py-0.5 text-xs text-brand-sky">
                {DcatVocabularies.label(DcatVocabularies.themes, t)}
              </span>
            ))}
            {dataset.keywords.slice(0, 5).map((k) => (
              <span key={k} className="rounded bg-surface-2 px-1.5 py-0.5 text-xs text-foreground-300">
                {k}
              </span>
            ))}
          </div>
        )}
        <div className="flex flex-wrap items-center gap-2">
          <Badge variant={policies.length > 0 ? "secondary" : "outline"}>
            <ShieldCheck className="h-3 w-3" />
            {policies.length} {policies.length === 1 ? "Policy" : "Policies"}
          </Badge>
          <Badge variant="outline">
            <Layers className="h-3 w-3" />
            {distributions.length} {distributions.length === 1 ? "Distribution" : "Distributions"}
          </Badge>
          {(policies.length > 0 || distributions.length > 0) && (
            <button
              type="button"
              aria-controls={panelId}
              aria-expanded={open}
              onClick={() => setOpen((v) => !v)}
              className="ml-auto inline-flex min-h-7 items-center gap-0.5 text-xs font-medium text-muted-foreground transition-colors hover:text-foreground"
            >
              <span>{open ? "Less" : "Details"}</span>
              <DisclosureArrow open={open} />
            </button>
          )}
        </div>

        <DisclosurePanel id={panelId} open={open}>
          <div className="flex flex-col gap-2 border-t border-line pt-2">
            {policies.length > 0 && (
              <div className="flex flex-col gap-1">
                <span className="font-mono text-xs uppercase text-muted-foreground">Policies</span>
                <div className="flex flex-wrap gap-1">
                  {policies.map((p, i) => (
                    <Badge key={i} variant="detail" className="px-1.5 py-0.5 text-xs" title={idOf(p)}>
                      {[...new Set(["permission", "prohibition", "obligation"].flatMap((k) =>
                        (Array.isArray(p[k]) ? p[k] : p[k] ? [p[k]] : []).map((r: { action?: unknown }) =>
                          Odrl.label(r.action),
                        ),
                      ))].join(", ") || `Policy #${i + 1}`}
                    </Badge>
                  ))}
                </div>
              </div>
            )}
            {distributions.length > 0 && (
              <div className="flex flex-col gap-1">
                <span className="font-mono text-xs uppercase text-muted-foreground">Distributions</span>
                <div className="flex flex-wrap gap-1">
                  {distributions.map((d, i) => (
                    <Badge key={i} variant="detail" className="px-1.5 py-0.5 text-xs">
                      {dspTitle(d) || String(d.format ?? `Distribution #${i + 1}`)}
                    </Badge>
                  ))}
                </div>
              </div>
            )}
          </div>
        </DisclosurePanel>
      </CardContent>

      <CardFooter className="flex items-center justify-between rounded-b-xl border-t border-line bg-surface-2 px-4 py-2 text-xs">
        <span className="max-w-[140px] truncate font-mono text-foreground-300">
          {dataset.id ? `#${dataset.id.slice(-8)}` : ""}
        </span>
        <div className="flex items-center gap-1 text-muted-foreground">
          <Calendar className="h-3 w-3 opacity-60" />
          <FormatDate date={dataset.issued} />
        </div>
      </CardFooter>
    </Card>
  );
}
