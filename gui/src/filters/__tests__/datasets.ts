// A small federation in the shape `/federation.json` serves, with the ways peers write the same thing.

import { allDatasets, toFederation, type EnrolledParticipant, type OwnedDataset } from "../../data/federation";

const EU = "http://publications.europa.eu/resource/authority";

const rail: EnrolledParticipant = {
  participant_id: "did:web:rail.example",
  name: "Rail",
  crawl: { state: "ok" },
  catalog: {
    "@id": "urn:catalog:rail",
    service: [{ "@id": "urn:service:rail", endpointURL: "https://rail.example/dsp" }],
    dataset: [
      {
        "@id": "urn:dataset:tracks",
        "@type": "Dataset",
        "dct:title": { "@value": "Red ferroviaria: predicción de obras", "@language": "es" },
        "dct:issued": { "@value": "2025-03-10", "@type": "xsd:date" },
        "dct:temporal": { "dcat:startDate": { "@value": "2009" }, "dcat:endDate": { "@value": "2026-02" } },
        "dcat:theme": [{ "@id": `${EU}/data-theme/TRAN` }],
        "dcat:keyword": [{ "@value": "Rail", "@language": "en" }, { "@value": "Vías", "@language": "es" }],
        "dct:publisher": { "@id": "urn:org:adif", "foaf:name": "Adif" },
        "adms:status": { "@id": "http://purl.org/adms/status/Completed" },
        "dct:provenance": "x".repeat(200),
        hasPolicy: [
          {
            "@type": "Offer",
            permission: [
              {
                action: "use",
                constraint: [
                  {
                    and: [
                      { leftOperand: "purpose", operator: "eq", rightOperand: "research" },
                      { leftOperand: "count", operator: "lteq", rightOperand: 5 },
                    ],
                  },
                ],
                duty: [{ action: "attribute" }],
              },
            ],
            prohibition: [{ action: { "@id": "http://www.w3.org/ns/odrl/2/distribute" } }],
          },
        ],
        distribution: [
          {
            format: "http+pull",
            accessService: { "@id": "urn:service:rail" },
            "dct:license": { "@id": `${EU}/licence/CC_BY_4_0` },
            "dcat:mediaType": { "@id": "https://www.iana.org/assignments/media-types/text/csv" },
            "dcat:byteSize": 5_000_000,
          },
        ],
      },
      {
        "@id": "urn:dataset:stations",
        "@type": "Dataset",
        "http://purl.org/dc/terms/title": "Stations",
        "http://purl.org/dc/terms/issued": "2026-06-01",
        "http://www.w3.org/ns/dcat#keyword": ["rail"],
        hasPolicy: [{ permission: [{ action: "odrl:use" }] }],
        distribution: [{ format: "http+push", "dcat:mediaType": "text/csv" }],
      },
    ],
  },
};

const weather: EnrolledParticipant = {
  participant_id: "did:web:weather.example",
  name: "Weather",
  crawl: { state: "failed", error: "timeout" },
  catalog: {
    "@id": "urn:catalog:weather",
    dataset: {
      "@id": "urn:dataset:forecast",
      title: "Forecast",
      theme: `${EU}/data-theme/ENVI`,
      issued: "2026-06-15",
      hasPolicy: [],
      distribution: [],
    },
  },
};

export const datasets: OwnedDataset[] = allDatasets(toFederation([rail, weather], "did:web:catalog.example"));
export const THEME = `${EU}/data-theme`;
export const LICENCE = `${EU}/licence`;
