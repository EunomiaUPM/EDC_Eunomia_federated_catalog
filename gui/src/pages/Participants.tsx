import { useNavigate } from "@tanstack/react-router";
import { Badge, FormatDate, PageHeader, PageLayout, ParticipantLabel, QueryTable } from "@eunomia/ui";
import {
  CRAWL_ACCESS_BADGE,
  ENROLLMENT_BADGE,
  stateLabel,
  useEnrollments,
  type Enrollment,
} from "../data/registry";

/** Every agent that enrolled, whatever its state now, and the catalog's crawl grant with it. */
export function Participants() {
  const enrollments = useEnrollments();
  const navigate = useNavigate();

  return (
    <PageLayout>
      <PageHeader
        title="Participants"
        description="Agents that enrolled in this Federated Catalog (G1), withdrawn ones included, and the grant the catalog holds to crawl each of them (G2)."
      />
      <QueryTable<Enrollment>
        className="text-sm"
        data={enrollments.data}
        pending={enrollments.isPending}
        failed={enrollments.isError && !enrollments.data}
        retry={() => void enrollments.refetch()}
        keyExtractor={(e) => e.participant_id}
        onRowClick={(e) =>
          e.state === "active" &&
          navigate({ to: "/catalog/participant/$participantId", params: { participantId: e.participant_id } })
        }
        emptyMessage="No agent has enrolled yet"
        emptyDescription="An agent enrolls from its console: Catalog Browser, Enroll."
        searchPlaceholder="Search name, DID or URL"
        defaultSortKey="enrolled_at"
        defaultSortDirection="desc"
        filters={[
          {
            id: "state",
            label: "State",
            accessorKey: "state",
            options: (["active", "resolving", "withdrawing", "withdrawn"] as const).map((s) => ({
              label: stateLabel(s),
              value: s,
            })),
          },
        ]}
        columns={[
          {
            header: "Participant",
            searchValue: (e) => `${e.name ?? ""} ${e.participant_id}`,
            cell: (e) => <ParticipantLabel id={e.participant_id} nick={e.name} />,
          },
          {
            header: "Enrollment",
            accessorKey: "state",
            cell: (e) => (
              <div className="space-y-1">
                <Badge variant="status" state={ENROLLMENT_BADGE[e.state]}>
                  {stateLabel(e.state)}
                </Badge>
                {e.reason && <p className="text-xs text-muted-foreground">{e.reason}</p>}
              </div>
            ),
          },
          {
            header: "DSP endpoint",
            accessorKey: "dsp_url",
            cell: (e) => <span className="font-mono text-xs">{e.dsp_url ?? "—"}</span>,
          },
          {
            header: "Crawl grant",
            searchable: false,
            cell: (e) =>
              e.crawl_access ? (
                <div className="space-y-1">
                  <Badge variant="status" state={CRAWL_ACCESS_BADGE[e.crawl_access.state]}>
                    {stateLabel(e.crawl_access.state)}
                  </Badge>
                  {e.crawl_access.error && (
                    <p className="max-w-xs break-words text-xs text-destructive">{e.crawl_access.error}</p>
                  )}
                </div>
              ) : (
                <span className="text-muted-foreground">—</span>
              ),
          },
          {
            header: "Enrolled",
            accessorKey: "enrolled_at",
            sortKey: "enrolled_at",
            sortValue: (e) => e.enrolled_at ?? "",
            searchable: false,
            cell: (e) => (e.enrolled_at ? <FormatDate date={e.enrolled_at} /> : "—"),
          },
          {
            header: "Expires",
            searchable: false,
            cell: (e) => (e.expires_at ? <FormatDate date={e.expires_at} /> : "—"),
          },
        ]}
      />
    </PageLayout>
  );
}
