// ODRL term labels as the ds-protocol console writes them without a loaded vocabulary
// (gui/shared/src/data/policyVocabulary.ts, static part). The Federated Catalog has no agent to ask
// for its vocabulary profiles, so package terms with an unknown namespace show their last segment.

const NAMESPACES: [string, string][] = [
  ["odrl", "http://www.w3.org/ns/odrl/2/"],
  ["eunomia", "https://w3id.org/eunomia/v1/"],
  ["ovc", "https://w3id.org/gaia-x/ovc/1/"],
];

type Json = Record<string, unknown>;

export const Odrl = {
  /** A list, whatever JSON-LD shape it came in. */
  list<T>(v: unknown): T[] {
    return (v == null ? [] : Array.isArray(v) ? v : [v]) as T[];
  },

  /** A term as a plain string, `{ "@id" }` or `{ "@value" }`. */
  term(v: unknown): string {
    if (v == null) return "—";
    if (Array.isArray(v)) return v.map(Odrl.term).join(", ");
    if (typeof v === "object") {
      const o = v as Json;
      return String(o["@id"] ?? o["@value"] ?? o.id ?? JSON.stringify(v));
    }
    return String(v);
  },

  /** Registry key of a term: `count` → `odrl:count`, an IRI under a known namespace → its CURIE. */
  key(term: string): string {
    for (const [prefix, ns] of NAMESPACES) if (term.startsWith(ns)) return `${prefix}:${term.slice(ns.length)}`;
    return term.includes(":") ? term : `odrl:${term}`;
  },

  /** Compact form of a core key (`odrl:count` → `count`). */
  value(key: string): string {
    return key.startsWith("odrl:") ? key.slice("odrl:".length) : key;
  },

  /** What the rules table shows of a term. */
  label(v: unknown): string {
    if (v == null) return "—";
    if (Array.isArray(v)) return v.map(Odrl.label).join(", ");
    const raw = Odrl.term(v);
    if (!raw || raw.startsWith("$")) return raw;
    const key = Odrl.key(raw);
    if (/^https?:\/\//.test(key)) {
      const cut = Math.max(key.lastIndexOf("/"), key.lastIndexOf("#"));
      return cut >= 0 && cut < key.length - 1 ? key.slice(cut + 1) : key;
    }
    return Odrl.value(key);
  },
};
