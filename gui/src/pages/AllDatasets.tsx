import { useState } from "react";
import { getRouteApi, useNavigate } from "@tanstack/react-router";
import {
  Badge,
  DataTable,
  FormatDate,
  Input,
  PageHeader,
  PageLayout,
  SegmentedControl,
  Select,
  SelectContent,
  SelectItem,
  SelectTrigger,
  SelectValue,
} from "@eunomia/ui";
import { allDatasets, type OwnedDataset } from "../data/federation";
import { FederationGate } from "../components/FederationGate";
import { DatasetCard } from "../components/DatasetCard";
const datasetsRoute = getRouteApi("/datasets");

const ALL = "all";
type View = "cards" | "table";

/** Every dataset of every crawled catalog, filtered by participant and text. */
export function AllDatasets() {
  const { participant = ALL } = datasetsRoute.useSearch();
  const navigate = useNavigate({ from: "/datasets" });
  const [query, setQuery] = useState("");
  const [view, setView] = useState<View>("cards");

  const setParticipant = (value: string) =>
    navigate({ search: value === ALL ? {} : { participant: value }, replace: true });

  return (
    <FederationGate title="All datasets">
      {({ participants }) => {
        const crawled = participants.filter((p) => p.catalog);
        const q = query.trim().toLowerCase();
        const datasets = allDatasets(crawled).filter(
          (d) =>
            (participant === ALL || d.participant.id === participant) &&
            (!q || [d.title, d.description, d.id, ...d.keywords].some((v) => v.toLowerCase().includes(q))),
        );

        return (
          <PageLayout>
            <PageHeader
              title="All datasets"
              description="The datasets of every catalog this Federated Catalog has crawled. Filter them by participant."
            />

            <div className="flex flex-wrap items-center gap-2">
              <Select value={participant} onValueChange={setParticipant}>
                <SelectTrigger className="w-64" aria-label="Participant">
                  <SelectValue placeholder="Participant" />
                </SelectTrigger>
                <SelectContent>
                  <SelectItem value={ALL}>All participants</SelectItem>
                  {crawled.map((p) => (
                    <SelectItem key={p.id} value={p.id}>
                      <span className="capitalize">{p.nick}</span> ({p.datasets.length})
                    </SelectItem>
                  ))}
                </SelectContent>
              </Select>
              <Input
                placeholder="Search title, keyword or id"
                value={query}
                onChange={(e) => setQuery(e.target.value)}
                onClear={() => setQuery("")}
                containerClassName="w-72 max-w-full"
              />
              <span className="ml-auto" />
              <SegmentedControl<View>
                ariaLabel="View"
                value={view}
                onChange={setView}
                options={[
                  { value: "cards", label: "Cards" },
                  { value: "table", label: "Table" },
                ]}
              />
            </div>

            {view === "cards" ? (
              datasets.length > 0 ? (
                <div className="grid grid-cols-1 gap-3 md:grid-cols-2 2xl:grid-cols-3">
                  {datasets.map((d) => (
                    <DatasetCard
                      key={`${d.participant.id}|${d.id}`}
                      dataset={d}
                      participantId={d.participant.id}
                      owner={participant === ALL ? d.participant.nick : undefined}
                      fromAllDatasets
                    />
                  ))}
                </div>
              ) : (
                <p className="rounded-lg border border-dashed border-line py-8 text-center text-sm text-foreground-300">
                  No dataset matches.
                </p>
              )
            ) : (
              <DataTable<OwnedDataset>
                data={datasets}
                keyExtractor={(d) => `${d.participant.id}|${d.id}`}
                hideToolbar
                emptyMessage="No dataset matches."
                onRowClick={(d) =>
                  navigate({
                    to: "/catalog/participant/$participantId/dataset/$datasetId",
                    params: { participantId: d.participant.id, datasetId: d.id },
                    state: { fromAllDatasets: true },
                  })
                }
                columns={[
                  {
                    header: "Dataset",
                    cell: (d) => (
                      <span className="flex flex-col">
                        <span className="font-medium">{d.title || "Untitled dataset"}</span>
                        {d.description && <span className="text-xs text-muted-foreground">{d.description}</span>}
                      </span>
                    ),
                  },
                  { header: "Participant", cell: (d) => <span className="capitalize">{d.participant.nick}</span> },
                  {
                    header: "Policies",
                    cell: (d) => <Badge variant={d.policies.length ? "secondary" : "outline"}>{d.policies.length}</Badge>,
                  },
                  { header: "Distributions", cell: (d) => d.distributions.length },
                  {
                    header: "Issued",
                    className: "whitespace-nowrap",
                    cell: (d) => <FormatDate date={d.issued} format="YYYY-MM-DD" />,
                  },
                ]}
              />
            )}
          </PageLayout>
        );
      }}
    </FederationGate>
  );
}
