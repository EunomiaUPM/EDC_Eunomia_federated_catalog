// Reading RDF properties of a compact JSON-LD node. A peer may write the same property as a compact
// IRI (`dct:license`), as a plain term (`license`) or as a full IRI; everything here treats them alike.

import { shortIri, texts, type DspNode } from "./dsp";

const NAMESPACES: Record<string, string> = {
  dct: "http://purl.org/dc/terms/",
  dcat: "http://www.w3.org/ns/dcat#",
  dcatap: "http://data.europa.eu/r5r/",
  adms: "http://www.w3.org/ns/adms#",
  prov: "http://www.w3.org/ns/prov#",
  vcard: "http://www.w3.org/2006/vcard/ns#",
  foaf: "http://xmlns.com/foaf/0.1/",
  owl: "http://www.w3.org/2002/07/owl#",
  odrl: "http://www.w3.org/ns/odrl/2/",
  schema: "http://schema.org/",
};

/** Every key a node may carry the property `curie` under. */
export const propertyKeys = (curie: string): string[] => {
  const [prefix, name] = curie.split(":");
  return [curie, name, `${NAMESPACES[prefix]}${name}`];
};

/** The value of the property `curie` of a node, however it is written. */
export const property = (node: unknown, curie: string): unknown => {
  if (!node || typeof node !== "object" || Array.isArray(node)) return undefined;
  const object = node as DspNode;
  const key = propertyKeys(curie).find((k) => object[k] !== undefined);
  return key === undefined ? undefined : object[key];
};

/** A full IRI under a known namespace as its compact form; any other key as it is. */
export const compactName = (key: string): string => {
  for (const [prefix, namespace] of Object.entries(NAMESPACES))
    if (key.startsWith(namespace)) return `${prefix}:${key.slice(namespace.length)}`;
  return key;
};

/** A property name for people: `dcat:landingPage` → `Landing page`, `dcat:accessURL` → `Access URL`. */
export const propertyLabel = (key: string): string => {
  const name = /^https?:\/\//.test(key) ? shortIri(key) : (key.split(":").pop() ?? key);
  const words = name
    .replace(/([a-z0-9])([A-Z])/g, "$1 $2")
    .replace(/[_-]+/g, " ")
    .trim()
    .split(" ")
    .map((word) => (/^[A-Z]{2,}$/.test(word) ? word : word.toLowerCase()))
    .join(" ");
  return words ? words[0].toUpperCase() + words.slice(1) : key;
};

/** The name a nested node gives itself (an agent's `foaf:name`, a contact's `vcard:fn`), if any. */
export const nodeName = (node: unknown): string => {
  for (const curie of ["foaf:name", "vcard:fn", "dct:title", "schema:name"]) {
    const name = texts(property(node, curie))[0];
    if (name) return name;
  }
  return "";
};
