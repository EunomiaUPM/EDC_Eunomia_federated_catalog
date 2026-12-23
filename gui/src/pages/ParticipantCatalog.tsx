import { useMemo, useState } from "react";
import { getRouteApi, Link } from "@tanstack/react-router";
import { ExternalLink, Hourglass } from "lucide-react";
import {
  Button,
  Card,
  CardDescription,
  CardTitle,
  CountBadge,
  DataTable,
  FieldGrid,
  FormatDate,
  Identifier,
  Input,
  JsonViewer,
  PageHeader,
  PageLayout,
  Tabs,
  TabsContent,
  TabsList,
  TabsTrigger,
} from "@eunomia/ui";
import { Dsp, type DataServiceView } from "../data/dsp";
import type { FederatedParticipant } from "../data/federation";
import { FederationGate, findParticipant } from "../components/FederationGate";
import { DatasetCard } from "../components/DatasetCard";
import { PolicyCard } from "../components/PolicyCard";
const participantRoute = getRouteApi("/catalog/participant/$participantId/");

export function ParticipantCatalog() {
  const { participantId } = participantRoute.useParams();
  return (
    <FederationGate title="Participant catalog">
      {({ participants }) => {
        const participant = findParticipant(participants, participantId);
        if (!participant)
          return (
            <PageLayout>
              <PageHeader title="Unknown participant" />
              <p className="text-sm">
                This catalog does not know <Identifier value={participantId} />.{" "}
                <Link to="/catalog" className="underline">
                  Back to the catalog browser
                </Link>
              </p>
            </PageLayout>
          );
        return <CatalogView participant={participant} />;
      }}
    </FederationGate>
  );
}

function CatalogView({ participant: p }: { participant: FederatedParticipant }) {
  const [query, setQuery] = useState("");
  const services = Dsp.services(p.catalog);
  const homepage = Dsp.homepage(p.catalog);

  const datasets = useMemo(() => {
    const q = query.trim().toLowerCase();
    if (!q) return p.datasets;
    return p.datasets.filter((d) =>
      [d.title, d.description, d.id, ...d.keywords].some((v) => v.toLowerCase().includes(q)),
    );
  }, [p.datasets, query]);

  const policies = p.datasets.flatMap((d) => d.policies.map((policy) => ({ policy, dataset: d })));

  return (
    <PageLayout>
      <PageHeader
        eyebrow="Participant catalog"
        title={p.catalogTitle || `${p.nick}'s catalog`}
        actions={
          p.catalog && (
            <Button asChild variant="outline" size="sm">
              <Link to="/datasets" search={{ participant: p.id }}>
                Open in all datasets
              </Link>
            </Button>
          )
        }
      />

      <FieldGrid
        columns={4}
        fields={[
          { label: "Participant", value: <span className="capitalize">{p.nick}</span> },
          { label: "Identifier (DID)", value: <Identifier value={p.id} /> },
          { label: "Catalog issued", value: <FormatDate date={p.issued} /> },
          { label: "Enrolled", value: <FormatDate date={p.enrolledAt} /> },
          {
            label: "Last crawl",
            value:
              p.crawl.state === "failed"
                ? `Failed: ${p.crawl.error ?? "unknown error"}`
                : p.crawl.crawled_at
                  ? <FormatDate date={p.crawl.crawled_at} />
                  : "Not crawled yet",
          },
          {
            label: "DSP endpoint",
            span: 2,
            value: p.dspUrl && <span className="break-all font-mono text-xs">{p.dspUrl}</span>,
          },
          {
            label: "Catalog",
            span: 2,
            hidden: !p.catalog,
            value: <Identifier value={String(p.catalog?.["@id"] ?? "")} />,
          },
          {
            label: "Homepage",
            span: 4,
            hidden: !homepage,
            value: (
              <a href={homepage} target="_blank" rel="noreferrer" className="inline-flex items-center gap-1 text-brand-sky hover:underline">
                {homepage}
                <ExternalLink className="h-3 w-3" />
              </a>
            ),
          },
        ]}
      />

      {!p.catalog ? (
        <Card className="max-w-xl p-6">
          <CardTitle className="mb-2 flex items-center gap-2">
            <Hourglass className="h-4 w-4" /> Not crawled yet
          </CardTitle>
          <CardDescription>
            The Federated Catalog has no copy of this catalog. Once the participant is enrolled and grants it crawl
            access, the next crawl brings it here.
          </CardDescription>
        </Card>
      ) : (
        <Tabs defaultValue="datasets">
          <TabsList>
            <TabsTrigger value="datasets">
              Datasets <CountBadge n={p.datasets.length} showZero />
            </TabsTrigger>
            <TabsTrigger value="policies">
              Policies <CountBadge n={policies.length} showZero />
            </TabsTrigger>
            <TabsTrigger value="services">
              Data services <CountBadge n={services.length} showZero />
            </TabsTrigger>
            <TabsTrigger value="raw">DSP catalog</TabsTrigger>
          </TabsList>

          <TabsContent value="datasets" className="flex flex-col gap-3 pt-3">
            <div className="flex justify-end">
              <Input
                placeholder="Filter datasets..."
                value={query}
                onChange={(e) => setQuery(e.target.value)}
                onClear={() => setQuery("")}
                className="h-8 w-full text-xs sm:w-72"
              />
            </div>
            {datasets.length > 0 ? (
              <div className="grid grid-cols-1 gap-3 md:grid-cols-2 2xl:grid-cols-3">
                {datasets.map((d) => (
                  <DatasetCard key={d.id} dataset={d} participantId={p.id} />
                ))}
              </div>
            ) : (
              <p className="rounded-lg border border-dashed border-line py-8 text-center text-sm text-foreground-300">
                {query ? `No dataset matches "${query}".` : "This participant offers no datasets in its catalog."}
              </p>
            )}
          </TabsContent>

          <TabsContent value="policies" className="flex flex-col gap-4 pt-3">
            {policies.length === 0 && (
              <p className="text-sm text-muted-foreground">No dataset of this catalog has an offer.</p>
            )}
            {p.datasets
              .filter((d) => d.policies.length > 0)
              .map((d) => (
                <section key={d.id} className="flex flex-col gap-2">
                  <Link
                    to="/catalog/participant/$participantId/dataset/$datasetId"
                    params={{ participantId: p.id, datasetId: d.id }}
                    className="text-sm font-semibold hover:underline"
                  >
                    {d.title || d.id}
                  </Link>
                  <div className="grid grid-cols-1 gap-4 xl:grid-cols-2">
                    {d.policies.map((policy, i) => (
                      <PolicyCard key={i} offer={policy} />
                    ))}
                  </div>
                </section>
              ))}
          </TabsContent>

          <TabsContent value="services" className="pt-3">
            <DataTable<DataServiceView>
              data={services}
              keyExtractor={(s) => s.id}
              hideToolbar
              emptyMessage="The catalog lists no data service."
              columns={[
                { header: "Data service", cell: (s) => <Identifier value={s.id} /> },
                { header: "Title", cell: (s) => s.title || <span className="text-muted-foreground">—</span> },
                {
                  header: "Endpoint",
                  cell: (s) => <span className="break-all font-mono text-xs">{s.endpointURL}</span>,
                },
              ]}
            />
          </TabsContent>

          <TabsContent value="raw" className="pt-3">
            <JsonViewer value={p.catalog} />
          </TabsContent>
        </Tabs>
      )}
    </PageLayout>
  );
}
