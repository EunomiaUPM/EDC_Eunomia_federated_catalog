import { useQuery } from "@tanstack/react-query";
import { Dsp, text, dspIssued, dspTitle, type DatasetView, type DspNode } from "./dsp";

/** A participant as the authority (Heimdall) lists it in `/.well-known/federated-catalog`. */
export interface AuthorityParticipant {
  participant_id: string;
  participant_nick?: string | null;
  participant_type?: string;
  base_url?: string | null;
  saved_at?: string;
  last_interaction?: string;
  extra_fields?: { dsp?: { base?: string; checked_at?: string } } | null;
}

/** A participant of the dataspace with what this catalog holds of it. */
export interface FederatedParticipant {
  id: string;
  nick: string;
  baseUrl?: string;
  /** DSP endpoint: the one the catalog was crawled from, else the one the authority announces. */
  dspUrl?: string;
  /** Listed by the authority; a cached catalog whose owner it no longer lists is kept, marked. */
  listed: boolean;
  /** The cached DSP catalog; none until the crawler has read it. */
  catalog?: DspNode;
  catalogTitle: string;
  issued?: string;
  datasets: DatasetView[];
  lastInteraction?: string;
}

/** This catalog's DID, from `/gui-config.json` (the catalog serves it; Vite in development). */
const fetchSelfId = async (): Promise<string> => {
  const res = await fetch("/gui-config.json");
  if (!res.ok) return "";
  const body = (await res.json()) as { participantId?: string };
  return body.participantId ?? "";
};

/** The DID of this catalog: it is a participant too, but has no catalog of its own. */
export const useSelfId = (): string | undefined =>
  useQuery({ queryKey: ["gui-config"], queryFn: fetchSelfId, staleTime: Infinity, retry: 1 }).data;

const REFRESH_MS = 30_000;

/** Every catalog in the cache (`POST /api/management/v4/catalogs/request`). */
const fetchCatalogs = async (): Promise<DspNode[]> => {
  const res = await fetch("/fc/v4/catalogs/request", {
    method: "POST",
    headers: { "content-type": "application/json" },
    body: JSON.stringify({
      "@context": { "@vocab": "https://w3id.org/edc/v0.0.1/ns/" },
      "@type": "QuerySpec",
      offset: 0,
      limit: 1000,
    }),
  });
  if (!res.ok) throw new HttpError(res.status, "Federated Catalog");
  const body = await res.json();
  return Array.isArray(body) ? body : [];
};

const fetchAuthority = async (): Promise<AuthorityParticipant[]> => {
  const res = await fetch("/authority/.well-known/federated-catalog");
  if (!res.ok) throw new HttpError(res.status, "authority");
  const body = await res.json();
  return Array.isArray(body) ? body : [];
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

/** Joins the authority's participants with the cached catalogs, by DID. */
export const joinFederation = (
  catalogs: DspNode[],
  listed: AuthorityParticipant[] | undefined,
  selfId: string,
): FederatedParticipant[] => {
  const byId = new Map<string, FederatedParticipant>();

  for (const p of listed ?? []) {
    if (p.participant_type && p.participant_type !== "Agent") continue;
    if (p.participant_id === selfId) continue;
    byId.set(p.participant_id, {
      id: p.participant_id,
      nick: p.participant_nick || shortDid(p.participant_id),
      baseUrl: p.base_url ?? undefined,
      dspUrl: p.extra_fields?.dsp?.base,
      listed: true,
      catalogTitle: "",
      datasets: [],
      lastInteraction: p.last_interaction,
    });
  }

  for (const catalog of catalogs) {
    const id = text(catalog.participantId ?? catalog["dspace:participantId"]);
    if (!id || id === selfId) continue;
    const known = byId.get(id);
    // One catalog per participant; a second one (nested or stale) keeps the first.
    if (known?.catalog) continue;
    byId.set(id, {
      ...(known ?? {
        id,
        nick: shortDid(id),
        listed: false,
        datasets: [],
      }),
      catalog,
      catalogTitle: dspTitle(catalog),
      issued: dspIssued(catalog),
      dspUrl: text(catalog["edc:originator"] ?? catalog.originator) || known?.dspUrl,
      datasets: Dsp.datasets(catalog),
    } as FederatedParticipant);
  }

  return [...byId.values()].sort(
    (a, b) => Number(!!b.catalog) - Number(!!a.catalog) || a.nick.localeCompare(b.nick),
  );
};

export type Federation =
  | { state: "loading" }
  | { state: "error"; error: unknown; retry: () => void }
  | {
      state: "ok";
      participants: FederatedParticipant[];
      /** The authority could not be read: names are missing, catalogs are shown by DID. */
      authorityFailed: boolean;
      refreshing: boolean;
      updatedAt: number;
      refresh: () => void;
    };

/** The participants of the dataspace and their cached catalogs, refreshed every 30 s. */
export const useFederation = (): Federation => {
  const selfId = useSelfId();
  const catalogs = useQuery({
    queryKey: ["fc", "catalogs"],
    queryFn: fetchCatalogs,
    refetchInterval: REFRESH_MS,
  });
  const authority = useQuery({
    queryKey: ["authority", "participants"],
    queryFn: fetchAuthority,
    refetchInterval: REFRESH_MS,
    retry: 1,
  });

  if (selfId === undefined || catalogs.isPending || (authority.isPending && !authority.isError))
    return { state: "loading" };
  if (catalogs.isError && !catalogs.data)
    return { state: "error", error: catalogs.error, retry: () => void catalogs.refetch() };

  return {
    state: "ok",
    participants: joinFederation(catalogs.data ?? [], authority.data, selfId),
    authorityFailed: authority.isError,
    refreshing: catalogs.isFetching || authority.isFetching,
    updatedAt: catalogs.dataUpdatedAt,
    refresh: () => {
      void catalogs.refetch();
      void authority.refetch();
    },
  };
};

/** One dataset of the federation with its owner, for the cross-participant views. */
export interface OwnedDataset extends DatasetView {
  participant: FederatedParticipant;
}

export const allDatasets = (participants: FederatedParticipant[]): OwnedDataset[] =>
  participants.flatMap((participant) => participant.datasets.map((d) => ({ ...d, participant })));
