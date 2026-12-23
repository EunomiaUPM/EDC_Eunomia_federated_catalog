import { useMemo, useState } from "react";
import { getRouteApi, useNavigate } from "@tanstack/react-router";
import { Badge, DataTable, FormatDate, PageHeader, PageLayout, SegmentedControl } from "@eunomia/ui";
import { allDatasets, type FederatedParticipant, type OwnedDataset } from "../data/federation";
import { FederationGate } from "../components/FederationGate";
import { DatasetCard } from "../components/DatasetCard";
import { DatasetExplorer } from "../components/filters/DatasetExplorer";
import { filtersFromSearch, searchFromFilters } from "../filters/search";
const datasetsRoute = getRouteApi("/datasets");

type View = "cards" | "table";

/** Every dataset of every crawled catalog, filtered by any of their fields. */
export function AllDatasets() {
  return (
    <FederationGate title="All datasets">
      {({ participants }) => <DatasetList participants={participants} />}
    </FederationGate>
  );
}

function DatasetList({ participants }: { participants: FederatedParticipant[] }) {
  const search = datasetsRoute.useSearch();
  const navigate = useNavigate({ from: "/datasets" });
  const [view, setView] = useState<View>("cards");
  const datasets = useMemo(() => allDatasets(participants), [participants]);
  const filters = useMemo(() => filtersFromSearch(search), [search]);

  return (
    <PageLayout>
      <PageHeader
        title="All datasets"
        description="The datasets of every catalog this Federated Catalog has crawled. Filter them by any of their fields."
      />
      <DatasetExplorer
        datasets={datasets}
        filters={filters}
        onChange={(next) => navigate({ search: searchFromFilters(next), replace: true })}
        empty="No crawled catalog has datasets yet."
        toolbar={
          <SegmentedControl<View>
            ariaLabel="View"
            value={view}
            onChange={setView}
            options={[
              { value: "cards", label: "Cards" },
              { value: "table", label: "Table" },
            ]}
          />
        }
      >
        {(visible) =>
          view === "cards" ? (
            <div className="grid grid-cols-1 gap-3 xl:grid-cols-2 2xl:grid-cols-3">
              {visible.map((d) => (
                <DatasetCard
                  key={`${d.participant.id}|${d.id}`}
                  dataset={d}
                  participantId={d.participant.id}
                  owner={d.participant.nick}
                  fromAllDatasets
                />
              ))}
            </div>
          ) : (
            <DataTable<OwnedDataset>
              data={visible}
              keyExtractor={(d) => `${d.participant.id}|${d.id}`}
              hideToolbar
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
          )
        }
      </DatasetExplorer>
    </PageLayout>
  );
}
