import { Link } from "@tanstack/react-router";
import { ArrowUpRight, Calendar, Database } from "lucide-react";
import { Avatar, Badge, Card, CardFooter, CardHeader, FormatDate, Heading } from "@eunomia/ui";
import type { FederatedParticipant } from "../data/federation";

/** A participant's catalog in the browser, as the ds-protocol console's catalog card. */
export function ParticipantCard({ participant: p }: { participant: FederatedParticipant }) {
  const crawled = !!p.catalog;
  const heading = (
    <div className="group/title flex items-center justify-between gap-2">
      <Heading
        level="h4"
        className="!mb-0 text-base font-semibold capitalize underline-offset-2 group-hover/title:underline"
      >
        {p.catalogTitle || `${p.nick}'s Catalog`}
      </Heading>
      <ArrowUpRight className="h-4 w-4 flex-shrink-0 text-muted-foreground transition-colors group-hover/title:text-brand-sky" />
    </div>
  );

  return (
    <Card
      variant="interactive"
      className={`flex h-full flex-col justify-between transition-all duration-200 ${
        crawled ? "border-emerald-500/30 hover:border-emerald-500/60" : ""
      }`}
    >
      <CardHeader className="space-y-2.5 p-4 pb-3">
        <div className="flex items-center justify-between gap-2">
          <div className="flex min-w-0 items-center gap-2">
            <Avatar />
            <span className="truncate text-sm font-semibold capitalize text-foreground">{p.nick}</span>
          </div>
          {crawled ? (
            <Badge variant="status" state="success" className="text-xs">
              Crawled
            </Badge>
          ) : p.crawl.state === "failed" ? (
            <Badge variant="status" state="error" className="text-xs">
              Crawl failed
            </Badge>
          ) : (
            <Badge variant="status" state="pending" className="text-xs">
              Not crawled yet
            </Badge>
          )}
        </div>
        <Link to="/catalog/participant/$participantId" params={{ participantId: p.id }}>
          {heading}
        </Link>
        <p className="truncate font-mono text-2xs text-muted-foreground" title={p.dspUrl}>
          {p.dspUrl ?? "No DSP endpoint"}
        </p>
        {p.crawl.state === "failed" && (
          <p className="truncate text-xs text-warn-700 dark:text-warn-300" title={p.crawl.error}>
            {p.crawl.error ?? "The last crawl failed"}
          </p>
        )}
      </CardHeader>

      <CardFooter className="flex items-center justify-between gap-3 rounded-b-xl border-t border-line bg-surface-2 px-4 py-2 text-xs">
        <div className="flex items-center gap-1 text-xs text-muted-foreground">
          <Calendar className="h-3 w-3 opacity-60" />
          <FormatDate date={p.issued ?? p.enrolledAt} />
        </div>
        {crawled && (
          <span className="inline-flex items-center gap-1 whitespace-nowrap rounded-md bg-surface-2 px-2 py-0.5 text-xs text-muted-foreground">
            <Database className="h-3 w-3 text-emerald-700 dark:text-emerald-400" />
            {p.datasets.length} {p.datasets.length === 1 ? "dataset" : "datasets"}
          </span>
        )}
      </CardFooter>
    </Card>
  );
}
