import { useMemo } from "react";
import { getRouteApi, Link, useNavigate } from "@tanstack/react-router";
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
  JsonViewer,
  PageHeader,
  PageLayout,
  Tabs,
  TabsContent,
  TabsList,
  TabsTrigger,
} from "@eunomia/ui";
import { Dsp, type DataServiceView } from "../data/dsp";
import { allDatasets, type FederatedParticipant } from "../data/federation";
import { FederationGate, findParticipant } from "../components/FederationGate";
import { DatasetCard } from "../components/DatasetCard";
import { DatasetExplorer } from "../components/filters/DatasetExplorer";
import { PolicyCard } from "../components/PolicyCard";
import { filtersFromSearch, searchFromFilters } from "../filters/search";
const participantRoute = getRouteApi("/catalog/participant/$participantId/");

/** Facets with one value for every dataset of a participant. */
const SAME_FOR_ALL = ["participant", "crawl"];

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
  const search = participantRoute.useSearch();
  const navigate = useNavigate({ from: "/catalog/participant/$participantId/" });
  const filters = useMemo(() => filtersFromSearch(search), [search]);
  const datasets = useMemo(() => allDatasets([p]), [p]);
  const services = Dsp.services(p.catalog);
  const homepage = Dsp.homepage(p.catalog);

  const policies = p.datasets.flatMap((d) => d.policies.map((policy) => ({ policy, dataset: d })));

  return (
    <PageLayout>
      <PageHeader
        eyebrow="Participant catalog"
        title={p.catalogTitle || `${p.nick}'s catalog`}
        actions={
          p.catalog && (
            <Button asChild variant="outline" size="sm">
              <Link to="/datasets" search={{ participant: [p.id] }}>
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
            <DatasetExplorer
              datasets={datasets}
              filters={filters}
              onChange={(next) => navigate({ search: searchFromFilters(next), replace: true })}
              hidden={SAME_FOR_ALL}
              empty="This participant offers no datasets in its catalog."
            >
              {(visible) => (
                <div className="grid grid-cols-1 gap-3 xl:grid-cols-2 2xl:grid-cols-3">
                  {visible.map((d) => (
                    <DatasetCard key={d.id} dataset={d} participantId={p.id} />
                  ))}
                </div>
              )}
            </DatasetExplorer>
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
