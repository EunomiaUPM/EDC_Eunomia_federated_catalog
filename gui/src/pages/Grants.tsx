import { Badge, FormatDate, PageHeader, PageLayout, PageSection, ParticipantLabel, QueryTable } from "@eunomia/ui";
import {
  CRAWL_ACCESS_BADGE,
  GATE_GRANT_BADGE,
  stateLabel,
  useEnrollments,
  useGateGrants,
  type Enrollment,
  type GateGrant,
  type GateGrantState,
} from "../data/registry";

const ACCESS_LABEL: Record<string, string> = { enroll: "Enrollment (G1)", read: "Read (G3)" };

const GRANT_STATES: GateGrantState[] = ["awaiting_presentation", "presented", "approved", "rejected", "revoked"];

const date = (value?: string) => (value ? <FormatDate date={value} /> : "—");

/** The grants around this catalog: those agents asked of it, and those it holds to crawl them. */
export function Grants() {
  const received = useGateGrants();
  const enrollments = useEnrollments();
  const crawl = enrollments.data?.filter((e) => e.crawl_access);
  const limit = received.data?.limit;

  return (
    <PageLayout>
      <PageHeader
        title="Grants"
        description="Access agents asked of this catalog through its GNAP gate, and the access the catalog holds to crawl each enrolled agent."
      />

      <PageSection title="Received · enrollment and read">
        <QueryTable<GateGrant>
          className="text-sm"
          data={received.data?.grants}
          pending={received.isPending}
          failed={received.isError && !received.data}
          retry={() => void received.refetch()}
          keyExtractor={(g) => g.id}
          emptyMessage="No agent has asked for access yet"
          subtitle={
            limit && received.data && received.data.grants.length >= limit
              ? `The latest ${limit} grants`
              : undefined
          }
          searchPlaceholder="Search name or DID"
          defaultSortKey="created_at"
          defaultSortDirection="desc"
          filters={[
            {
              id: "state",
              label: "State",
              accessorKey: "state",
              options: GRANT_STATES.map((s) => ({ label: stateLabel(s), value: s })),
            },
            {
              id: "access",
              label: "Access",
              options: [
                { label: "Enrollment", value: "enroll" },
                { label: "Read", value: "read" },
              ],
              filterFn: (g, value) => value === "all" || [...g.access, ...g.requested].includes(value),
            },
          ]}
          columns={[
            {
              header: "Agent",
              searchValue: (g) => `${g.name ?? ""} ${g.holder_did ?? ""}`,
              cell: (g) =>
                g.holder_did ? (
                  <ParticipantLabel id={g.holder_did} nick={g.name} />
                ) : (
                  <span className="text-muted-foreground">{g.name ?? "—"} · not presented yet</span>
                ),
            },
            {
              header: "Access",
              searchable: false,
              cell: (g) => (
                <div className="flex flex-wrap gap-1">
                  {g.access.map((a) => (
                    <Badge key={a}>
                      {ACCESS_LABEL[a] ?? a}
                    </Badge>
                  ))}
                  {g.requested
                    .filter((a) => !g.access.includes(a))
                    .map((a) => (
                      <Badge key={a} variant="warning">
                        {ACCESS_LABEL[a] ?? a} asked
                      </Badge>
                    ))}
                </div>
              ),
            },
            {
              header: "State",
              accessorKey: "state",
              cell: (g) => (
                <div className="space-y-1">
                  <Badge variant="status" state={GATE_GRANT_BADGE[g.state]}>
                    {stateLabel(g.state)}
                  </Badge>
                  {g.reason && <p className="text-xs text-muted-foreground">{g.reason}</p>}
                </div>
              ),
            },
            {
              header: "Created",
              accessorKey: "created_at",
              sortKey: "created_at",
              sortValue: (g) => g.created_at ?? "",
              searchable: false,
              cell: (g) => date(g.created_at),
            },
            { header: "Expires", searchable: false, cell: (g) => date(g.expires_at) },
            { header: "Credential until", searchable: false, cell: (g) => date(g.credential_expires_at) },
          ]}
        />
      </PageSection>

      <PageSection title="Held · crawl of enrolled agents">
        <QueryTable<Enrollment>
          className="text-sm"
          data={crawl}
          pending={enrollments.isPending}
          failed={enrollments.isError && !enrollments.data}
          retry={() => void enrollments.refetch()}
          keyExtractor={(e) => e.participant_id}
          emptyMessage="The catalog holds no crawl grant yet"
          searchPlaceholder="Search name or DID"
          columns={[
            {
              header: "Agent",
              searchValue: (e) => `${e.name ?? ""} ${e.participant_id}`,
              cell: (e) => <ParticipantLabel id={e.participant_id} nick={e.name} />,
            },
            {
              header: "State",
              searchable: false,
              cell: (e) =>
                e.crawl_access && (
                  <div className="space-y-1">
                    <Badge variant="status" state={CRAWL_ACCESS_BADGE[e.crawl_access.state]}>
                      {stateLabel(e.crawl_access.state)}
                    </Badge>
                    {e.crawl_access.error && (
                      <p className="max-w-xs break-words text-xs text-destructive">{e.crawl_access.error}</p>
                    )}
                  </div>
                ),
            },
            {
              header: "Enrollment",
              searchable: false,
              cell: (e) => stateLabel(e.state),
            },
            { header: "Updated", searchable: false, cell: (e) => date(e.crawl_access?.updated_at) },
            { header: "Token until", searchable: false, cell: (e) => date(e.crawl_access?.expires_at) },
          ]}
        />
      </PageSection>
    </PageLayout>
  );
}
