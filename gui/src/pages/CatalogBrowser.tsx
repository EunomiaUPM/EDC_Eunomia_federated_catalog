import { useState } from "react";
import { Link } from "@tanstack/react-router";
import { Database, RefreshCw, ShieldCheck, Users, Waypoints } from "lucide-react";
import { Button, Input, PageHeader, PageLayout, RelativeTime, SegmentedControl, StatTile } from "@eunomia/ui";
import { FederationGate } from "../components/FederationGate";
import { ParticipantCard } from "../components/ParticipantCard";

const TITLE = "Catalog Browser";
const DESCRIPTION =
  "The participants of the dataspace, as the authority lists them, and the catalogs this Federated Catalog has crawled from them.";

type Filter = "all" | "crawled" | "pending";

export function CatalogBrowser() {
  const [query, setQuery] = useState("");
  const [filter, setFilter] = useState<Filter>("all");

  return (
    <FederationGate title={TITLE}>
      {({ participants, refreshing, refresh, updatedAt }) => {
        const term = query.trim().toLowerCase();
        const visible = participants.filter(
          (p) =>
            (filter === "all" || (filter === "crawled") === !!p.catalog) &&
            [p.nick, p.id, p.dspUrl, p.baseUrl, p.catalogTitle].some((v) => v?.toLowerCase().includes(term)),
        );
        const crawled = participants.filter((p) => p.catalog);
        const datasets = crawled.reduce((n, p) => n + p.datasets.length, 0);
        const policies = crawled.reduce(
          (n, p) => n + p.datasets.reduce((m, d) => m + d.policies.length, 0),
          0,
        );

        return (
          <PageLayout>
            <PageHeader
              title={TITLE}
              description={DESCRIPTION}
              actions={
                <>
                  <span className="text-xs text-muted-foreground">
                    Updated <RelativeTime date={new Date(updatedAt)} />
                  </span>
                  <Button variant="outline" size="sm" onClick={refresh} disabled={refreshing}>
                    <RefreshCw className={refreshing ? "animate-spin" : ""} /> Refresh
                  </Button>
                  <Button asChild size="sm">
                    <Link to="/datasets">All datasets</Link>
                  </Button>
                </>
              }
            />

            <div className="grid grid-cols-2 gap-3 lg:grid-cols-4">
              <StatTile label="Participants" value={participants.length} icon={Users} />
              <StatTile label="Catalogs crawled" value={crawled.length} icon={Waypoints} />
              <StatTile label="Datasets" value={datasets} icon={Database} to="/datasets" />
              <StatTile label="Policies" value={policies} icon={ShieldCheck} />
            </div>

            {participants.length > 0 && (
              <div className="flex flex-wrap items-center gap-2">
                <Input
                  placeholder="Search name, URL or DID"
                  value={query}
                  onChange={(e) => setQuery(e.target.value)}
                  onClear={() => setQuery("")}
                  containerClassName="w-72 max-w-full"
                />
                <SegmentedControl<Filter>
                  ariaLabel="Crawl state"
                  value={filter}
                  onChange={setFilter}
                  options={[
                    { value: "all", label: "All" },
                    { value: "crawled", label: "Crawled" },
                    { value: "pending", label: "Not crawled yet" },
                  ]}
                />
              </div>
            )}

            {participants.length === 0 ? (
              <div className="rounded-lg border border-dashed border-line px-6 py-10 text-center text-sm text-muted-foreground">
                No participants yet: the authority lists none and the catalog has crawled none.
              </div>
            ) : visible.length === 0 ? (
              <div role="status" className="text-sm">
                No matching participants.{" "}
                <Button
                  variant="link"
                  onClick={() => {
                    setFilter("all");
                    setQuery("");
                  }}
                >
                  Clear filters
                </Button>
              </div>
            ) : (
              <div className="grid grid-cols-1 gap-3 md:grid-cols-2 xl:grid-cols-3">
                {visible.map((p) => (
                  <ParticipantCard key={p.id} participant={p} />
                ))}
              </div>
            )}
          </PageLayout>
        );
      }}
    </FederationGate>
  );
}
