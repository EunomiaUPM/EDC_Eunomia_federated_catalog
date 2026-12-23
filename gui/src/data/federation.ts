import { useMemo } from "react";
import { useQuery } from "@tanstack/react-query";
import { Dsp, dspIssued, dspTitle, type DatasetView, type DspNode } from "./dsp";

/** Last crawl of an enrolled agent: ok, failed (with the error), pending (not crawled yet) or not granted. */
export interface CrawlStatus {
  state: "ok" | "failed" | "pending" | "no_access";
  error?: string;
  crawled_at?: string;
}

/** An enrolled agent as the catalog serves it in `/federation.json` (the G3 read). */
export interface EnrolledParticipant {
  participant_id: string;
  name?: string;
  dsp_url?: string;
  enrolled_at?: string;
  crawl: CrawlStatus;
  catalog?: DspNode;
}

/** An agent enrolled in this catalog, with the catalog crawled from it. */
export interface FederatedParticipant {
  id: string;
  nick: string;
  /** DSP endpoint the catalog crawls. */
  dspUrl?: string;
  enrolledAt?: string;
  crawl: CrawlStatus;
  /** The cached DSP catalog; none until the crawler has read it. */
  catalog?: DspNode;
  catalogTitle: string;
  issued?: string;
  datasets: DatasetView[];
}

/** This catalog's DID, from `gui-config.json` (the catalog serves it; Vite in development). */
const fetchSelfId = async (): Promise<string> => {
  const res = await fetch(`${import.meta.env.BASE_URL}gui-config.json`);
  if (!res.ok) return "";
  const body = (await res.json()) as { participantId?: string };
  return body.participantId ?? "";
};

/** The DID of this catalog: it is a participant too, but has no catalog of its own. */
export const useSelfId = (): string | undefined =>
  useQuery({ queryKey: ["gui-config"], queryFn: fetchSelfId, staleTime: Infinity, retry: 1 }).data;

const REFRESH_MS = 30_000;

/** The enrolled agents and their cached catalogs. */
const fetchFederation = async (): Promise<EnrolledParticipant[]> => {
  const res = await fetch(`${import.meta.env.BASE_URL}federation.json`);
  if (!res.ok) throw new HttpError(res.status, "Federated Catalog");
  const body = (await res.json()) as { participants?: EnrolledParticipant[] };
  return Array.isArray(body.participants) ? body.participants : [];
};

export class HttpError extends Error {
  constructor(
    readonly status: number,
    readonly source: string,
  ) {
    super(`${source} answered HTTP ${status}`);
  }
}

const shortDid = (did: string) => (did.length > 24 ? `${did.slice(0, 12)}…${did.slice(-6)}` : did);

/** The enrolled agents, crawled first, then by name; the catalog itself is left out. */
export const toFederation = (enrolled: EnrolledParticipant[], selfId: string): FederatedParticipant[] =>
  enrolled
    .filter((p) => p.participant_id !== selfId)
    .map((p) => ({
      id: p.participant_id,
      nick: p.name || shortDid(p.participant_id),
      dspUrl: p.dsp_url,
      enrolledAt: p.enrolled_at,
      crawl: p.crawl ?? { state: "pending" },
      catalog: p.catalog,
      catalogTitle: p.catalog ? dspTitle(p.catalog) : "",
      issued: p.catalog ? dspIssued(p.catalog) : undefined,
      datasets: p.catalog ? Dsp.datasets(p.catalog) : [],
    }))
    .sort((a, b) => Number(!!b.catalog) - Number(!!a.catalog) || a.nick.localeCompare(b.nick));

export type Federation =
  | { state: "loading" }
  | { state: "error"; error: unknown; retry: () => void }
  | {
      state: "ok";
      participants: FederatedParticipant[];
      refreshing: boolean;
      updatedAt: number;
      refresh: () => void;
    };

/** The enrolled agents and their cached catalogs, refreshed every 30 s. */
export const useFederation = (): Federation => {
  const selfId = useSelfId();
  const federation = useQuery({
    queryKey: ["fc", "federation"],
    queryFn: fetchFederation,
    refetchInterval: REFRESH_MS,
  });

  // The same list until the data changes, so what is computed from it is kept between refreshes.
  const participants = useMemo(() => toFederation(federation.data ?? [], selfId ?? ""), [federation.data, selfId]);

  if (selfId === undefined || federation.isPending) return { state: "loading" };
  if (federation.isError && !federation.data)
    return { state: "error", error: federation.error, retry: () => void federation.refetch() };

  return {
    state: "ok",
    participants,
    refreshing: federation.isFetching,
    updatedAt: federation.dataUpdatedAt,
    refresh: () => void federation.refetch(),
  };
};

/** One dataset of the federation with its owner, for the cross-participant views. */
export interface OwnedDataset extends DatasetView {
  participant: FederatedParticipant;
}

export const allDatasets = (participants: FederatedParticipant[]): OwnedDataset[] =>
  participants.flatMap((participant) => participant.datasets.map((d) => ({ ...d, participant })));
