// Turning JSON-LD values into what facets compare: terms, days and searchable text.

import type { VocabularyTerm } from "../data/dcat";
import { asArray, shortIri, texts, type DspNode } from "../data/dsp";
import { nodeName } from "../data/properties";
import type { Interval, Term } from "./model";

/** Text for comparing: lower case and without accents, so `prediccion` finds `Predicción`. */
export const fold = (value: string): string =>
  value
    .normalize("NFD")
    .replace(/\p{Diacritic}/gu, "")
    .toLowerCase()
    .trim();

/** An IRI by its last part when that reads as a name (`…/status/Completed`), else its address (`…/by/4.0`). */
const iriLabel = (iri: string): string => {
  const address = iri.replace(/^(https?:\/\/(www\.)?|mailto:)/, "").replace(/\/$/, "");
  const last = shortIri(address);
  return /^\p{L}[\p{L}\d_-]+$/u.test(last) ? last : address;
};

/** A value as a term, labelled by its vocabulary; any other IRI by what it says. */
const asTerm = (value: string, vocabulary: VocabularyTerm[]): Term => {
  const listed = vocabulary.find((term) => term.value === value);
  return { value, label: listed?.label ?? (/^(https?|mailto):/.test(value) ? iriLabel(value) : value) };
};

/**
 * The values of a property as terms. A nested node with an id or a name counts once, as itself; one
 * without either (a bounding box, a language map) gives each of its own values.
 */
export const termsOf = (value: unknown, vocabulary: VocabularyTerm[] = []): Term[] =>
  asArray(value).flatMap((item) => {
    if (typeof item !== "object" || "@value" in (item as DspNode))
      return texts(item).filter(Boolean).map((literal) => asTerm(literal, vocabulary));
    const node = item as DspNode;
    const name = nodeName(node);
    if (name) return [{ value: String(node["@id"] ?? name), label: name }];
    if (node["@id"]) return [asTerm(String(node["@id"]), vocabulary)];
    return Object.entries(node)
      .filter(([key]) => !key.startsWith("@"))
      .flatMap(([, nested]) => termsOf(nested, vocabulary));
  });

const pad = (n: number) => String(n).padStart(2, "0");
const localDay = (date: Date) => `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}`;

/** Whether a text is an ISO year, month, day or date and time. */
export const isIsoDate = (value: string): boolean =>
  /^\d{4}(-\d{2}(-\d{2}(T\d{2}:\d{2}.*)?)?)?$/.test(value) && !Number.isNaN(Date.parse(value));

/** The days a date covers: a year or a month covers all of its own, a time is on its local day. */
export const daysOf = (value: string): Interval<string> | undefined => {
  if (!isIsoDate(value)) return undefined;
  if (value.includes("T")) {
    const day = localDay(new Date(value));
    return { from: day, to: day };
  }
  const [year, month, day] = value.split("-");
  if (day) return { from: value, to: value };
  if (!month) return { from: `${year}-01-01`, to: `${year}-12-31` };
  return { from: `${value}-01`, to: `${value}-${pad(new Date(Number(year), Number(month), 0).getDate())}` };
};

/** Every text inside a JSON-LD value, with IRIs also by their last part; types and contexts left out. */
export const deepTexts = (value: unknown): string[] => {
  if (value == null) return [];
  if (Array.isArray(value)) return value.flatMap(deepTexts);
  if (typeof value === "object")
    return Object.entries(value)
      .filter(([key]) => !["@type", "@context", "@language"].includes(key))
      .flatMap(([, nested]) => deepTexts(nested));
  const text = String(value);
  return /^https?:/.test(text) ? [text, shortIri(text)] : [text];
};
