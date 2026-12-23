import type { ReactNode } from "react";
import { Button, PageHeader, PageLayout, Skeleton } from "@eunomia/ui";
import { HttpError, useFederation, type FederatedParticipant } from "../data/federation";

type Ready = Extract<ReturnType<typeof useFederation>, { state: "ok" }>;

/** Loading and error states shared by every page; `children` gets the federation once read. */
export function FederationGate({
  title,
  children,
}: {
  title: ReactNode;
  children: (federation: Ready) => ReactNode;
}) {
  const federation = useFederation();

  if (federation.state === "loading")
    return (
      <PageLayout>
        <PageHeader title={title} />
        <div className="grid grid-cols-1 gap-3 md:grid-cols-2 xl:grid-cols-3">
          <Skeleton className="h-36 w-full rounded-xl" />
          <Skeleton className="h-36 w-full rounded-xl" />
          <Skeleton className="h-36 w-full rounded-xl" />
        </div>
      </PageLayout>
    );

  if (federation.state === "error") {
    const status = federation.error instanceof HttpError ? federation.error.status : undefined;
    const reason = status
      ? `The Federated Catalog answered HTTP ${status}.`
      : "The Federated Catalog is not reachable. Is it running (scripts/run.sh)?";
    return (
      <PageLayout>
        <PageHeader title={title} />
        <div role="alert" className="flex flex-wrap items-center gap-3 rounded-md border border-line p-4 text-sm">
          <span>{reason}</span>
          <Button size="sm" onClick={federation.retry}>
            Retry
          </Button>
        </div>
      </PageLayout>
    );
  }

  return (
    <>
      {children(federation)}
    </>
  );
}

/** The participant `id` of the federation, if this catalog knows it. */
export const findParticipant = (participants: FederatedParticipant[], id: string) =>
  participants.find((p) => p.id === id);
