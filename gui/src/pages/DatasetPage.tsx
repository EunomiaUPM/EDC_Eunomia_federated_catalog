import { getRouteApi, Link } from "@tanstack/react-router";
import { ArrowUpRight } from "lucide-react";
import {
  CountBadge,
  DataTable,
  FieldGrid,
  FormatDate,
  Identifier,
  JsonTable,
  PageHeader,
  PageLayout,
  Tabs,
  TabsContent,
  TabsList,
  TabsTrigger,
} from "@eunomia/ui";
import { Dsp, type DistributionView } from "../data/dsp";
import { DcatMetadata } from "../components/DcatMetadata";
import { FederationGate, findParticipant } from "../components/FederationGate";
import { PolicyCard } from "../components/PolicyCard";
const datasetRoute = getRouteApi("/catalog/participant/$participantId/dataset/$datasetId");

export function DatasetPage() {
  const { participantId, datasetId } = datasetRoute.useParams();
  return (
    <FederationGate title="Dataset">
      {({ participants }) => {
        const participant = findParticipant(participants, participantId);
        const dataset = participant?.datasets.find((d) => d.id === datasetId);
        if (!participant || !dataset)
          return (
            <PageLayout>
              <PageHeader title="Dataset not found" />
              <p className="text-sm">
                The cached catalog has no dataset <Identifier value={datasetId} />. It may have been withdrawn
                since the last crawl.{" "}
                <Link to="/catalog" className="underline">
                  Back to the catalog browser
                </Link>
              </p>
            </PageLayout>
          );

        const services = new Map(Dsp.services(participant.catalog).map((s) => [s.id, s]));
        const distributions = dataset.distributions.map(Dsp.distribution);

        return (
          <PageLayout>
            <PageHeader
              eyebrow="Dataset"
              title={dataset.title || <Identifier value={dataset.id} />}
              description={dataset.description || "No description."}
            />

            <FieldGrid
              columns={4}
              fields={[
                {
                  label: "Participant",
                  value: (
                    <Link
                      to="/catalog/participant/$participantId"
                      params={{ participantId }}
                      className="inline-flex items-center gap-1 capitalize text-brand-sky hover:underline"
                    >
                      {participant.nick}
                      <ArrowUpRight className="h-3.5 w-3.5" />
                    </Link>
                  ),
                },
                { label: "Issued", value: <FormatDate date={dataset.issued} /> },
                { label: "Modified", value: <FormatDate date={dataset.modified} />, hidden: !dataset.modified },
                { label: "Identifier", value: <Identifier value={dataset.id} /> },
              ]}
            />

            <Tabs defaultValue="details">
              <TabsList>
                <TabsTrigger value="details">Details</TabsTrigger>
                <TabsTrigger value="policies">
                  Policies <CountBadge n={dataset.policies.length} showZero />
                </TabsTrigger>
                <TabsTrigger value="distributions">
                  Distributions <CountBadge n={distributions.length} showZero />
                </TabsTrigger>
                <TabsTrigger value="metadata">Metadata</TabsTrigger>
              </TabsList>

              <TabsContent value="details" className="pt-3">
                <DcatMetadata node={dataset.node} />
              </TabsContent>

              <TabsContent value="policies" className="pt-3">
                {dataset.policies.length === 0 ? (
                  <p className="text-sm text-muted-foreground">This dataset has no offer in the catalog.</p>
                ) : (
                  <div className="grid grid-cols-1 gap-4 xl:grid-cols-2">
                    {dataset.policies.map((policy, i) => (
                      <PolicyCard key={i} offer={policy} />
                    ))}
                  </div>
                )}
              </TabsContent>

              <TabsContent value="distributions" className="pt-3">
                <DataTable<DistributionView>
                  data={distributions}
                  keyExtractor={(d) => d.id}
                  hideToolbar
                  emptyMessage="This dataset has no distributions."
                  columns={[
                    {
                      header: "Distribution",
                      cell: (d) => d.title || (d.id.startsWith("#") ? `Distribution ${d.id}` : <Identifier value={d.id} />),
                    },
                    { header: "Format", cell: (d) => d.format || <span className="text-muted-foreground">—</span> },
                    { header: "Data service", cell: (d) => <Identifier value={d.accessService} /> },
                    {
                      header: "Endpoint",
                      cell: (d) => (
                        <span className="break-all font-mono text-xs">
                          {services.get(d.accessService)?.endpointURL ?? "—"}
                        </span>
                      ),
                    },
                  ]}
                />
              </TabsContent>

              <TabsContent value="metadata" className="pt-3">
                <JsonTable value={dataset.node} expandDepth={1} rawToggle />
              </TabsContent>
            </Tabs>
          </PageLayout>
        );
      }}
    </FederationGate>
  );
}
