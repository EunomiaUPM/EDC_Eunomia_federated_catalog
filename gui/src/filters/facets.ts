// The fields a dataset can be filtered by: the ones DCAT, ODRL and the crawl define, declared here one
// by one, and any other property the crawled datasets carry, found by reading them.

import { DcatVocabularies, type VocabularyTerm } from "../data/dcat";
import { Dsp, asArray, idOf, text, texts, type DspNode } from "../data/dsp";
import type { CrawlStatus, OwnedDataset } from "../data/federation";
import { compactName, property, propertyKeys, propertyLabel } from "../data/properties";
import type { Facet, FacetGroup, Interval, Term, TermsFacet } from "./model";
import { actionsOf, conditionsOf, operandsOf } from "./policies";
import { daysOf, deepTexts, fold, isIsoDate, termsOf } from "./values";

const CRAWL_LABELS: Record<CrawlStatus["state"], string> = {
  ok: "Up to date",
  failed: "Last crawl failed",
  pending: "Not crawled yet",
  no_access: "Crawl not granted",
};

const MEGABYTE = 1_000_000;
/** From here on a value reads as prose: it is searched, not picked from a list. */
const LONGEST_TERM = 120;

/** A facet over one property of the dataset, and optionally of its distributions. */
const dcatFacet = (
  id: string,
  label: string,
  group: FacetGroup,
  curies: string[],
  { vocabulary, distributions = false }: { vocabulary?: VocabularyTerm[]; distributions?: boolean } = {},
): TermsFacet => ({
  id,
  label,
  group,
  kind: "terms",
  read: (d) =>
    [d.node, ...(distributions ? d.distributions : [])].flatMap((node) =>
      curies.flatMap((curie) => termsOf(property(node, curie), vocabulary)),
    ),
});

/** The days of a date property. */
const days = (node: DspNode, curie: string): Interval<string>[] =>
  texts(property(node, curie)).flatMap((value) => daysOf(value) ?? []);

/** The period a dataset covers, from its `dct:temporal`. */
const coverage = (d: OwnedDataset): Interval<string>[] =>
  asArray(property(d.node, "dct:temporal")).flatMap((period) => {
    const bound = (name: string) =>
      daysOf(text(property(period, `dcat:${name}`) ?? property(period, `schema:${name}`)));
    const [start, end] = [bound("startDate"), bound("endDate")];
    return start || end ? [{ from: start?.from, to: end?.to }] : [];
  });

/** A media type by its name (`text/csv`), whatever IANA address it is published under. */
const mediaType = ({ value }: Term): Term => {
  const name = value.replace(/^https?:\/\/(www\.)?iana\.org\/assignments\/media-types\//, "").toLowerCase();
  return { value: name, label: name };
};

/** The endpoints that serve a dataset; the id of the data service when the catalog has no endpoint. */
const endpoints = (d: OwnedDataset): Term[] => {
  const known = new Map(Dsp.services(d.participant.catalog).map((s) => [s.id, s.endpointURL]));
  return d.distributions.flatMap(({ accessService }) => {
    const id = idOf(accessService);
    const url = text(property(accessService, "dcat:endpointURL")) || known.get(id) || id;
    return url ? [{ value: url, label: url }] : [];
  });
};

/** The fields known beforehand, in the order the panel shows them. */
export const KNOWN_FACETS: Facet[] = [
  {
    id: "participant",
    label: "Participant",
    group: "Source",
    kind: "terms",
    read: ({ participant }) => [{ value: participant.id, label: participant.nick }],
  },
  {
    id: "crawl",
    label: "Copy in this catalog",
    group: "Source",
    kind: "terms",
    read: ({ participant: { crawl } }) => [{ value: crawl.state, label: CRAWL_LABELS[crawl.state] ?? crawl.state }],
  },

  dcatFacet("theme", "Theme", "Subject", ["dcat:theme"], { vocabulary: DcatVocabularies.themes }),
  {
    id: "keyword",
    label: "Keyword",
    group: "Subject",
    kind: "terms",
    // `Weather` and `weather` are the same keyword.
    read: (d) => d.keywords.map((keyword) => ({ value: fold(keyword), label: keyword })),
  },
  dcatFacet("type", "Dataset type", "Subject", ["dct:type"]),
  dcatFacet("spatial", "Spatial coverage", "Subject", ["dct:spatial"], { vocabulary: DcatVocabularies.countries }),
  { id: "temporal", label: "Period covered", group: "Subject", kind: "date", read: coverage },
  dcatFacet("language", "Language", "Subject", ["dct:language"], { vocabulary: DcatVocabularies.languages }),
  dcatFacet("conformsTo", "Conforms to", "Subject", ["dct:conformsTo"], { distributions: true }),

  dcatFacet("license", "License", "Rights", ["dct:license"], {
    vocabulary: DcatVocabularies.licenses,
    distributions: true,
  }),
  dcatFacet("accessRights", "Access rights", "Rights", ["dct:accessRights"], {
    vocabulary: DcatVocabularies.accessRights,
  }),

  {
    id: "offer",
    label: "Offer",
    group: "Offer policies",
    kind: "terms",
    read: (d) => [d.policies.length > 0 ? { value: "yes", label: "Has an offer" } : { value: "no", label: "No offer" }],
  },
  {
    id: "permits",
    label: "Permits",
    group: "Offer policies",
    kind: "terms",
    read: (d) => actionsOf(d.policies, "permission"),
  },
  {
    id: "prohibits",
    label: "Prohibits",
    group: "Offer policies",
    kind: "terms",
    read: (d) => actionsOf(d.policies, "prohibition"),
  },
  {
    id: "obliges",
    label: "Obliges to",
    group: "Offer policies",
    kind: "terms",
    read: (d) => actionsOf(d.policies, "obligation"),
  },
  {
    id: "restrictedBy",
    label: "Restricted by",
    group: "Offer policies",
    kind: "terms",
    read: (d) => operandsOf(d.policies),
  },
  {
    id: "condition",
    label: "Condition",
    group: "Offer policies",
    kind: "terms",
    read: (d) => conditionsOf(d.policies),
  },

  {
    id: "format",
    label: "Format",
    group: "Distributions",
    kind: "terms",
    read: (d) => d.distributions.flatMap((node) => termsOf(property(node, "dct:format"), DcatVocabularies.transferFormats)),
  },
  {
    id: "mediaType",
    label: "Media type",
    group: "Distributions",
    kind: "terms",
    read: (d) => d.distributions.flatMap((node) => termsOf(property(node, "dcat:mediaType")).map(mediaType)),
  },
  { id: "endpoint", label: "Data service", group: "Distributions", kind: "terms", read: endpoints },
  {
    id: "size",
    label: "Size (MB)",
    group: "Distributions",
    kind: "number",
    read: (d) =>
      d.distributions
        .flatMap((node) => texts(property(node, "dcat:byteSize")))
        .map((bytes) => Number(bytes) / MEGABYTE)
        .filter(Number.isFinite),
  },

  { id: "issued", label: "Issued", group: "Dates", kind: "date", read: (d) => days(d.node, "dct:issued") },
  { id: "modified", label: "Modified", group: "Dates", kind: "date", read: (d) => days(d.node, "dct:modified") },

  dcatFacet("publisher", "Publisher", "Responsible parties and upkeep", ["dct:publisher"]),
  dcatFacet("creator", "Creator", "Responsible parties and upkeep", ["dct:creator"]),
  dcatFacet("contact", "Contact", "Responsible parties and upkeep", ["dcat:contactPoint"]),
  dcatFacet("frequency", "Update frequency", "Responsible parties and upkeep", ["dct:accrualPeriodicity"], {
    vocabulary: DcatVocabularies.frequencies,
  }),
  dcatFacet("version", "Version", "Responsible parties and upkeep", ["dcat:version", "owl:versionInfo"]),

  { id: "title", label: "Title", group: "Text", kind: "text", read: (d) => texts(property(d.node, "dct:title")) },
  {
    id: "description",
    label: "Description",
    group: "Text",
    kind: "text",
    read: (d) => texts(property(d.node, "dct:description")),
  },
  {
    id: "identifier",
    label: "Identifier",
    group: "Text",
    kind: "text",
    read: (d) => [d.id, ...texts(property(d.node, "dct:identifier"))],
  },
];

/** What the known facets read already, so it is not offered twice. */
const READ_IN_DATASET = [
  "dcat:theme",
  "dcat:keyword",
  "dct:type",
  "dct:spatial",
  "dct:temporal",
  "dct:language",
  "dct:conformsTo",
  "dct:license",
  "dct:accessRights",
  "dct:issued",
  "dct:modified",
  "dct:publisher",
  "dct:creator",
  "dcat:contactPoint",
  "dct:accrualPeriodicity",
  "dcat:version",
  "owl:versionInfo",
  "dct:title",
  "dct:description",
  "dct:identifier",
  "odrl:hasPolicy",
  "dcat:distribution",
];
const READ_IN_DISTRIBUTION = [
  "dct:format",
  "dcat:mediaType",
  "dcat:accessService",
  "dcat:byteSize",
  "dct:license",
  "dct:conformsTo",
  // The offers are read from the dataset, which is what DSP negotiates.
  "odrl:hasPolicy",
];

/** Ids of the facets found in the data; the prefix keeps them apart from the known ones. */
export const OTHER_PREFIX = "x.";
const DISTRIBUTION_PREFIX = `${OTHER_PREFIX}distribution.`;

/** The name of a found facet, from its id alone: a shared link may name one no dataset has any more. */
export const otherLabel = (id: string): string =>
  id.startsWith(DISTRIBUTION_PREFIX)
    ? `${propertyLabel(id.slice(DISTRIBUTION_PREFIX.length))} (distribution)`
    : propertyLabel(id.slice(OTHER_PREFIX.length));

/** A facet for a property nobody declared; its values decide how it is picked. */
const otherFacet = (id: string, name: string, nodesOf: (d: OwnedDataset) => DspNode[], samples: string[]): Facet => {
  const values = (d: OwnedDataset) =>
    nodesOf(d).flatMap((node) =>
      Object.entries(node)
        .filter(([key]) => compactName(key) === name)
        .map(([, value]) => value),
    );
  const base = { id, label: otherLabel(id), group: "Other properties" as const };
  if (samples.every((sample) => isIsoDate(sample) && sample.includes("-")))
    return { ...base, kind: "date", read: (d) => values(d).flatMap((v) => termsOf(v)).flatMap((t) => daysOf(t.value) ?? []) };
  if (samples.some((sample) => sample.length > LONGEST_TERM))
    return { ...base, kind: "text", read: (d) => values(d).flatMap(deepTexts) };
  return { ...base, kind: "terms", read: (d) => values(d).flatMap((v) => termsOf(v)) };
};

/** Facets for every property of the datasets and their distributions that no known facet reads. */
export const otherFacets = (datasets: OwnedDataset[]): Facet[] => {
  const scopes = [
    { prefix: OTHER_PREFIX, read: READ_IN_DATASET, nodesOf: (d: OwnedDataset) => [d.node] },
    { prefix: DISTRIBUTION_PREFIX, read: READ_IN_DISTRIBUTION, nodesOf: (d: OwnedDataset) => d.distributions },
  ];
  return scopes.flatMap(({ prefix, read, nodesOf }) => {
    const known = new Set(read.flatMap(propertyKeys));
    const samples = new Map<string, string[]>();
    for (const node of datasets.flatMap(nodesOf))
      for (const [key, value] of Object.entries(node)) {
        if (key.startsWith("@") || known.has(key)) continue;
        const name = compactName(key);
        const found = termsOf(value).map((term) => term.value);
        if (found.length > 0) samples.set(name, (samples.get(name) ?? []).concat(found));
      }
    return [...samples]
      .map(([name, values]) => otherFacet(`${prefix}${name}`, name, nodesOf, values))
      .sort((a, b) => a.label.localeCompare(b.label));
  });
};
