import { useQuery } from "@tanstack/react-query";
import { HttpError } from "./federation";

/** How the catalog's crawl grant (G2) with an enrolled agent stands. */
export interface CrawlAccess {
  state: "pending" | "approved" | "failed";
  error?: string;
  updated_at?: string;
  expires_at?: string;
}

/** An enrollment, whatever its state, as `/registry.json` serves it. */
export interface Enrollment {
  participant_id: string;
  name?: string;
  dsp_url?: string;
  enrolled_at?: string;
  state: "resolving" | "active" | "withdrawing" | "withdrawn";
  reason?: string;
  expires_at?: string;
  crawl_access?: CrawlAccess;
}

export type GateGrantState = "awaiting_presentation" | "presented" | "approved" | "rejected" | "revoked";

/** A grant the gate received (G1 enrollment, G3 read), as `/grants.json` serves it. */
export interface GateGrant {
  id: string;
  state: GateGrantState;
  /** What it grants: `enroll`, `read`. */
  access: string[];
  /** What a modification under way asks for. */
  requested: string[];
  holder_did?: string;
  name?: string;
  reason?: string;
  created_at?: string;
  updated_at?: string;
  access_expires_at?: string;
  expires_at?: string;
  credential_expires_at?: string;
}

const REFRESH_MS = 15_000;

const fetchJson = async <T>(name: string): Promise<T> => {
  const res = await fetch(`${import.meta.env.BASE_URL}${name}`);
  if (!res.ok) throw new HttpError(res.status, "Federated Catalog");
  return (await res.json()) as T;
};

/** Every enrollment with its crawl grant. */
export const useEnrollments = () =>
  useQuery({
    queryKey: ["fc", "registry"],
    queryFn: async () => (await fetchJson<{ enrollments?: Enrollment[] }>("registry.json")).enrollments ?? [],
    refetchInterval: REFRESH_MS,
  });

/** The latest grants the gate received, newest first, up to `limit`. */
export const useGateGrants = () =>
  useQuery({
    queryKey: ["fc", "grants"],
    queryFn: async () => {
      const body = await fetchJson<{ grants?: GateGrant[]; limit?: number }>("grants.json");
      return { grants: body.grants ?? [], limit: body.limit };
    },
    refetchInterval: REFRESH_MS,
  });

/** Badge states of the console for each lifecycle state. */
export const ENROLLMENT_BADGE: Record<Enrollment["state"], string> = {
  resolving: "process",
  active: "success",
  withdrawing: "warn",
  withdrawn: "default",
};

export const CRAWL_ACCESS_BADGE: Record<CrawlAccess["state"], string> = {
  pending: "process",
  approved: "success",
  failed: "danger",
};

export const GATE_GRANT_BADGE: Record<GateGrantState, string> = {
  awaiting_presentation: "process",
  presented: "process",
  approved: "success",
  rejected: "danger",
  revoked: "default",
};

/** `awaiting_presentation` as "Awaiting presentation". */
export const stateLabel = (state: string) => {
  const words = state.replace(/_/g, " ");
  return words.charAt(0).toUpperCase() + words.slice(1);
};
