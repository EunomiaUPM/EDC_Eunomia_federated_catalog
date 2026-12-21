import { useState, type ReactNode } from "react";
import { ExternalLink } from "lucide-react";
import { FieldGrid, Identifier } from "@eunomia/ui";
import { DcatVocabularies, type VocabularyTerm } from "../data/dcat";
import { shortIri, text, texts, type DspNode } from "../data/dsp";

// The DCAT metadata of a dataset as the ds-protocol console's DatasetDcatSummary shows it, read from
// the compact JSON-LD a peer publishes (`dct:license`, `dcat:keyword`, plain DSP terms or full IRIs),
// followed by every other property the node carries, so nothing of the metadata is left out.

const NS: Record<string, string> = {
  dct: "http://purl.org/dc/terms/",
  dcat: "http://www.w3.org/ns/dcat#",
  vcard: "http://www.w3.org/2006/vcard/ns#",
  foaf: "http://xmlns.com/foaf/0.1/",
  owl: "http://www.w3.org/2002/07/owl#",
  odrl: "http://www.w3.org/ns/odrl/2/",
  schema: "http://schema.org/",
};

/** Shown elsewhere on the page (header, identity strip, tabs), or JSON-LD keywords. */
const SHOWN_ELSEWHERE = [
  "dct:title",
  "dct:description",
  "dct:issued",
  "dct:modified",
  "odrl:hasPolicy",
  "dcat:distribution",
];

/** Reads properties under any of their written forms and remembers which keys it used. */
class NodeReader {
  private readonly used = new Set<string>(["@id", "@type", "@context"]);
  constructor(private readonly node: DspNode) {}

  private keysOf(curie: string): string[] {
    const [prefix, name] = curie.split(":");
    return [curie, name, `${NS[prefix]}${name}`];
  }

  get(curie: string): unknown {
    for (const key of this.keysOf(curie)) {
      if (this.node[key] !== undefined) {
        this.used.add(key);
        return this.node[key];
      }
    }
    return undefined;
  }

  /** Properties nothing has read. */
  rest(): [string, unknown][] {
    SHOWN_ELSEWHERE.forEach((k) => this.get(k));
    return Object.entries(this.node).filter(([k]) => !this.used.has(k));
  }
}

/** A sub-property of a nested node (`startDate` of `dct:temporal`, `fn` of a contact). */
const sub = (node: unknown, curie: string): unknown => {
  if (!node || typeof node !== "object" || Array.isArray(node)) return undefined;
  const [prefix, name] = curie.split(":");
  const o = node as DspNode;
  return o[curie] ?? o[name] ?? o[`${NS[prefix]}${name}`];
};
const firstNode = (v: unknown): unknown => (Array.isArray(v) ? v[0] : v);

// Each returns null when there is nothing, so the grid shows its dash.
const chips = (values: string[], vocabulary: VocabularyTerm[] = []) =>
  values.length === 0 ? null : (
    <span className="flex flex-wrap gap-1">
      {values.map((v) => (
        <span key={v} title={v} className="rounded bg-surface-2 px-1.5 py-0.5 text-xs">
          {DcatVocabularies.label(vocabulary, v)}
        </span>
      ))}
    </span>
  );

const term = (value: string, vocabulary: VocabularyTerm[]) =>
  value ? <span title={value}>{DcatVocabularies.label(vocabulary, value)}</span> : null;

const link = (href: string) =>
  href ? (
    <a
      href={href}
      target="_blank"
      rel="noreferrer"
      className="inline-flex max-w-full items-center gap-1 break-all text-brand-sky hover:underline"
    >
      {href}
      <ExternalLink className="h-3 w-3 shrink-0" />
    </a>
  ) : null;

const iri = (value: string) => (value ? <span className="break-all font-mono text-xs">{value}</span> : null);

/** Any JSON-LD value: IRIs as links, ids as identifiers, language-tagged literals, nested nodes. */
function AnyValue({ value }: { value: unknown }): ReactNode {
  if (value == null || value === "") return <span className="text-muted-foreground">—</span>;
  if (Array.isArray(value))
    return (
      <span className="flex flex-col gap-1">
        {value.map((v, i) => (
          <AnyValue key={i} value={v} />
        ))}
      </span>
    );
  if (typeof value === "string") {
    if (/^https?:\/\//.test(value)) return link(value);
    if (/^(urn|did):/.test(value)) return <Identifier value={value} />;
    if (value.startsWith("mailto:")) return <a href={value} className="text-brand-sky hover:underline">{value.slice(7)}</a>;
    return <span className="whitespace-pre-wrap break-words">{value}</span>;
  }
  if (typeof value !== "object") return <span>{String(value)}</span>;

  const o = value as DspNode;
  if ("@value" in o)
    return (
      <span className="inline-flex items-center gap-1.5">
        <AnyValue value={String(o["@value"])} />
        {o["@language"] && <span className="rounded bg-surface-2 px-1 text-2xs uppercase">{o["@language"]}</span>}
      </span>
    );
  const entries = Object.entries(o).filter(([k]) => k !== "@id" && k !== "@type");
  if (entries.length === 0 && o["@id"]) return <AnyValue value={String(o["@id"])} />;
  return (
    <span className="flex flex-col gap-1 border-l-2 border-line pl-2.5">
      {(o["@id"] || o["@type"]) && (
        <span className="flex flex-wrap items-center gap-1.5 text-xs text-muted-foreground">
          {o["@type"] && <span className="font-mono">{texts(o["@type"]).join(", ")}</span>}
          {o["@id"] && <AnyValue value={String(o["@id"])} />}
        </span>
      )}
      {entries.map(([k, v]) => (
        <span key={k} className="flex flex-wrap items-baseline gap-2">
          <PropertyName name={k} />
          <AnyValue value={v} />
        </span>
      ))}
    </span>
  );
}

const PropertyName = ({ name }: { name: string }) => (
  <span className="font-mono text-xs text-muted-foreground" title={name}>
    {/^https?:\/\//.test(name) ? shortIri(name) : name}
  </span>
);

/** The DCAT metadata of a dataset: known fields first, then every other property it carries. */
export function DcatMetadata({ node }: { node: DspNode }) {
  const [showEmpty, setShowEmpty] = useState(false);
  const r = new NodeReader(node);

  const temporal = firstNode(r.get("dct:temporal"));
  const start = text(sub(temporal, "dcat:startDate") ?? sub(temporal, "schema:startDate")).slice(0, 10);
  const end = text(sub(temporal, "dcat:endDate") ?? sub(temporal, "schema:endDate")).slice(0, 10);
  const contact = firstNode(r.get("dcat:contactPoint"));
  const contactText = [text(sub(contact, "vcard:fn")), text(sub(contact, "vcard:hasEmail")).replace(/^mailto:/, "")]
    .filter(Boolean)
    .join(" · ");
  const version = text(r.get("dcat:version") ?? r.get("owl:versionInfo"));

  const fields = [
    { label: "Keywords", value: chips(texts(r.get("dcat:keyword"))) },
    { label: "Themes", value: chips(texts(r.get("dcat:theme")), DcatVocabularies.themes) },
    { label: "License", value: term(texts(r.get("dct:license"))[0] ?? "", DcatVocabularies.licenses) },
    { label: "Access rights", value: term(texts(r.get("dct:accessRights"))[0] ?? "", DcatVocabularies.accessRights) },
    { label: "Spatial coverage", value: chips(texts(r.get("dct:spatial")), DcatVocabularies.countries) },
    { label: "Period", value: start || end ? `${start || "…"} → ${end || "…"}` : null },
    { label: "Languages", value: chips(texts(r.get("dct:language")), DcatVocabularies.languages) },
    {
      label: "Update frequency",
      value: term(texts(r.get("dct:accrualPeriodicity"))[0] ?? "", DcatVocabularies.frequencies),
    },
    { label: "Version", value: version || null },
    { label: "Publisher", value: iri(texts(r.get("dct:publisher"))[0] ?? "") },
    { label: "Creator", value: iri(texts(r.get("dct:creator"))[0] ?? "") },
    { label: "Contact", value: contactText || null },
    { label: "Identifier", value: text(r.get("dct:identifier")) || null },
    { label: "Landing page", value: link(texts(r.get("dcat:landingPage"))[0] ?? ""), span: 2 as const },
    { label: "Conforms to", value: link(texts(r.get("dct:conformsTo"))[0] ?? ""), span: 3 as const },
  ];
  const empty = fields.filter((f) => f.value === null).length;
  const rest = r.rest();

  return (
    <div className="space-y-4">
      <div className="space-y-2">
        {empty > 0 && (
          <div className="flex items-center justify-end">
            <button
              type="button"
              onClick={() => setShowEmpty(!showEmpty)}
              className="text-xs text-muted-foreground hover:text-text"
            >
              {showEmpty ? "Hide empty fields" : `Show ${empty} empty fields`}
            </button>
          </div>
        )}
        {fields.length - empty > 0 || showEmpty ? (
          <FieldGrid columns={3} fields={fields.map((f) => ({ ...f, hidden: !showEmpty && f.value === null }))} />
        ) : (
          <p className="rounded-lg border border-dashed border-line p-4 text-sm text-muted-foreground">
            No DCAT metadata beyond the title and description.
          </p>
        )}
      </div>

      {rest.length > 0 && (
        <section className="space-y-2">
          <h2>Other properties</h2>
          <FieldGrid
            columns={2}
            fields={rest.map(([key, value]) => ({
              label: /^https?:\/\//.test(key) ? shortIri(key) : key,
              value: <AnyValue value={value} />,
            }))}
          />
        </section>
      )}
    </div>
  );
}
