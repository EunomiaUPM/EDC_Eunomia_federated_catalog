// EU vocabularies DCAT-AP recommends, with the labels the ds-protocol console shows
// (copied from gui/shared/src/data/dcat.ts, DcatVocabularies).

/** An IRI of a controlled vocabulary with the label the forms show. */
export interface VocabularyTerm {
  value: string;
  label: string;
}

const EU = "http://publications.europa.eu/resource/authority";
const IANA = "http://www.iana.org/assignments/media-types";

const terms = (base: string, entries: [string, string][]): VocabularyTerm[] =>
  entries.map(([code, label]) => ({ value: `${base}/${code}`, label }));

/** Vocabularies DCAT-AP recommends, trimmed to the terms a dataspace offering needs. */
export const DcatVocabularies = {
  themes: terms(`${EU}/data-theme`, [
    ["AGRI", "Agriculture, fisheries, forestry and food"],
    ["ECON", "Economy and finance"],
    ["EDUC", "Education, culture and sport"],
    ["ENER", "Energy"],
    ["ENVI", "Environment"],
    ["GOVE", "Government and public sector"],
    ["HEAL", "Health"],
    ["INTR", "International issues"],
    ["JUST", "Justice, legal system and public safety"],
    ["REGI", "Regions and cities"],
    ["SOCI", "Population and society"],
    ["TECH", "Science and technology"],
    ["TRAN", "Transport"],
  ]),
  frequencies: terms(`${EU}/frequency`, [
    ["UPDATE_CONT", "Continuously updated"],
    ["HOURLY", "Hourly"],
    ["DAILY", "Daily"],
    ["WEEKLY", "Weekly"],
    ["MONTHLY", "Monthly"],
    ["QUARTERLY", "Quarterly"],
    ["ANNUAL", "Annual"],
    ["IRREG", "Irregular"],
    ["NEVER", "Never"],
    ["UNKNOWN", "Unknown"],
  ]),
  accessRights: terms(`${EU}/access-right`, [
    ["PUBLIC", "Public"],
    ["RESTRICTED", "Restricted"],
    ["NON_PUBLIC", "Non-public"],
  ]),
  licenses: terms(`${EU}/licence`, [
    ["CC_BY_4_0", "CC BY 4.0"],
    ["CC_BYSA_4_0", "CC BY-SA 4.0"],
    ["CC_BYNC_4_0", "CC BY-NC 4.0"],
    ["CC_BYND_4_0", "CC BY-ND 4.0"],
    ["CC0", "CC0 (public domain)"],
    ["ODC_BY", "ODC Attribution"],
    ["ODC_ODBL", "ODC Open Database License"],
    ["ODC_PDDL", "ODC Public Domain Dedication"],
  ]),
  languages: terms(`${EU}/language`, [
    ["ENG", "English"],
    ["SPA", "Spanish"],
    ["FRA", "French"],
    ["DEU", "German"],
    ["ITA", "Italian"],
    ["POR", "Portuguese"],
    ["NLD", "Dutch"],
    ["CAT", "Catalan"],
    ["EUS", "Basque"],
    ["GLG", "Galician"],
  ]),
  countries: terms(`${EU}/country`, [
    ["ESP", "Spain"],
    ["PRT", "Portugal"],
    ["FRA", "France"],
    ["DEU", "Germany"],
    ["ITA", "Italy"],
    ["NLD", "Netherlands"],
    ["BEL", "Belgium"],
    ["AUT", "Austria"],
    ["IRL", "Ireland"],
    ["GRC", "Greece"],
    ["POL", "Poland"],
    ["SWE", "Sweden"],
  ]),
  mediaTypes: terms(IANA, [
    ["application/json", "JSON"],
    ["application/ld+json", "JSON-LD"],
    ["text/csv", "CSV"],
    ["application/vnd.apache.parquet", "Apache Parquet"],
    ["application/xml", "XML"],
    ["text/turtle", "Turtle"],
    ["application/zip", "ZIP"],
    ["application/pdf", "PDF"],
    ["application/octet-stream", "Binary"],
  ]),
  /** `dct:format` values the transfer agent matches a DSP transfer request against. */
  transferFormats: [
    { value: "http+pull", label: "HTTP pull" },
    { value: "http+push", label: "HTTP push" },
  ] as VocabularyTerm[],
  /** The label of `value` in `vocabulary`, or its last IRI segment. */
  label(vocabulary: VocabularyTerm[], value: string): string {
    return (
      vocabulary.find((t) => t.value === value)?.label ??
      value
        .replace(/^mailto:/, "")
        .split(/[/#]/)
        .filter(Boolean)
        .pop() ??
      value
    );
  },
};

