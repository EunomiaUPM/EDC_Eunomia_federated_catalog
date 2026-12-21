// Reading DSP 2025-1 catalogs as the Federated Catalog caches them: compact JSON-LD where DSP terms
// are plain (`dataset`, `hasPolicy`, `distribution`) and DCAT ones come as `dct:` / `dcat:` IRIs.
// Same rules as the ds-protocol console (gui/shared/src/data/catalog.ts).

/** A DSP node: catalog, dataset, distribution, data service or ODRL offer. */
export type DspNode = Record<string, any>;

/** `value` as a list, whatever JSON-LD shape it came in. */
export const asArray = <T>(value: T | T[] | undefined | null): T[] =>
  value == null ? [] : Array.isArray(value) ? value : [value];

/** Every text of a plain value, a language map or JSON-LD value objects. */
export const texts = (value: unknown): string[] => {
  if (value == null) return [];
  if (typeof value === "string") return [value];
  if (Array.isArray(value)) return value.flatMap(texts);
  if (typeof value === "object") {
    const object = value as Record<string, unknown>;
    if ("@value" in object) return [String(object["@value"])];
    if ("@id" in object) return [String(object["@id"])];
    return Object.values(object).flatMap(texts);
  }
  return [String(value)];
};

/** One text, in `lang` when a language map or tagged values have it. */
export const text = (value: unknown, lang = "en"): string => {
  if (value && typeof value === "object" && !Array.isArray(value) && !("@value" in value)) {
    const map = value as Record<string, unknown>;
    const preferred = map[lang] ?? map["@none"];
    if (preferred !== undefined) return texts(preferred)[0] ?? "";
  }
  if (Array.isArray(value)) {
    const tagged = value.find(
      (v) => v && typeof v === "object" && (v as Record<string, unknown>)["@language"] === lang,
    );
    if (tagged) return texts(tagged)[0] ?? "";
  }
  return texts(value)[0] ?? "";
};

/** A property under its DSP term or any of the IRIs DCAT writes it with. */
export const dspValue = (node: unknown, ...keys: string[]): unknown => {
  if (!node || typeof node !== "object") return undefined;
  const object = node as Record<string, unknown>;
  for (const key of keys) if (object[key] !== undefined) return object[key];
  return undefined;
};

const DCT = "http://purl.org/dc/terms/";
const DCAT = "http://www.w3.org/ns/dcat#";

/** The DCAT property `name` of a node, as `dct:name`, `name` or its full IRI. */
const dct = (node: unknown, name: string) =>
  dspValue(node, `dct:${name}`, name, `${DCT}${name}`);
const dcat = (node: unknown, name: string) =>
  dspValue(node, `dcat:${name}`, name, `${DCAT}${name}`);

export const dspTitle = (node: unknown) => text(dct(node, "title"));
export const dspDescription = (node: unknown) => text(dct(node, "description"));
export const dspIssued = (node: unknown) => text(dct(node, "issued"));
export const dspModified = (node: unknown) => text(dct(node, "modified"));

/** The id of a node or of a reference to it (`"urn:…"` or `{ "@id": "urn:…" }`). */
export const idOf = (ref: unknown): string =>
  typeof ref === "string" ? ref : ref && typeof ref === "object" ? String((ref as DspNode)["@id"] ?? "") : "";

/** The last part of an IRI, for vocabulary values (`…/licence/CC0` → `CC0`). */
export const shortIri = (iri: string): string => {
  const cut = Math.max(iri.lastIndexOf("/"), iri.lastIndexOf("#"));
  return cut >= 0 && cut < iri.length - 1 ? iri.slice(cut + 1) : iri;
};

export interface DatasetView {
  id: string;
  title: string;
  description: string;
  issued: string;
  modified: string;
  keywords: string[];
  themes: string[];
  license: string;
  accessRights: string;
  conformsTo: string;
  policies: DspNode[];
  distributions: DspNode[];
  node: DspNode;
}

export interface DistributionView {
  id: string;
  title: string;
  format: string;
  accessService: string;
  node: DspNode;
}

export interface DataServiceView {
  id: string;
  title: string;
  endpointURL: string;
  node: DspNode;
}

/** A DSP node as the screens read it. */
export const Dsp = {
  /** The datasets of a catalog, nested catalogs left aside. */
  datasets(catalog: DspNode | undefined): DatasetView[] {
    return asArray<DspNode>(catalog?.dataset)
      .filter((d) => d && d["@type"] !== "Catalog")
      .map(Dsp.dataset);
  },
  dataset(node: DspNode): DatasetView {
    return {
      id: idOf(node),
      title: dspTitle(node),
      description: dspDescription(node),
      issued: dspIssued(node),
      modified: dspModified(node),
      keywords: texts(dcat(node, "keyword")),
      themes: texts(dcat(node, "theme")),
      license: texts(dct(node, "license"))[0] ?? "",
      accessRights: texts(dct(node, "accessRights"))[0] ?? "",
      conformsTo: texts(dspValue(node, "conformsTo", "dct:conformsTo", `${DCT}conformsTo`))[0] ?? "",
      policies: asArray<DspNode>(node.hasPolicy),
      distributions: asArray<DspNode>(node.distribution),
      node,
    };
  },
  distribution(node: DspNode, index: number): DistributionView {
    return {
      id: idOf(node) || `#${index + 1}`,
      title: dspTitle(node),
      format: text(dspValue(node, "format", "dct:format")),
      accessService: idOf(node.accessService),
      node,
    };
  },
  services(catalog: DspNode | undefined): DataServiceView[] {
    return asArray<DspNode>(catalog?.service).map((s) => ({
      id: idOf(s),
      title: dspTitle(s),
      endpointURL: text(dspValue(s, "endpointURL", "dcat:endpointURL")),
      node: s,
    }));
  },
  homepage(node: DspNode | undefined): string {
    return text(dspValue(node, "http://xmlns.com/foaf/0.1/homepage", "foaf:homepage", "homepage"));
  },
};
