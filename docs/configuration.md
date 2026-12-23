# Configuration

A complete example is [`deployment/config/federated-catalog.properties`](../deployment/config/federated-catalog.properties).
Any setting can also be passed as an environment variable: `edc.participant.id` becomes `EDC_PARTICIPANT_ID`.

## Settings

| Setting | Default | |
|---|---|---|
| `web.http.gnap.port` / `web.http.gnap.path` | `8383` / `/` | Public GNAP context, without `auth.type`: GNAP grants protect it. Serves the gate, the verifier, the DID document, the federated read and the finish callback |
| `edc.catalog.registry.public.url` | `http://127.0.0.1:8383` | That context as the agents reach it. Signatures, the request object and every URI the gate hands out carry it verbatim |
| `edc.catalog.registry.https.required` | `true` | Refuses http finish URIs, agent origins and DSP endpoints. Set it to `false` only locally |
| `edc.catalog.registry.credential.types` | `DataSpaceParticipant` | Credential types an agent presents to enroll or read, comma-separated |
| `edc.catalog.registry.trusted-issuers` | the `id` of `{edc.catalog.gnap.authority.url}/.well-known/did.json` | DIDs whose credentials are accepted, comma-separated |
| `edc.catalog.registry.holder-binding` | `true` | The presentation must be signed with the key that signed the grant request |
| `edc.catalog.registry.access.lifetime` | `3600` | Seconds an access token lives before it is rotated |
| `edc.catalog.registry.enrollment.lifetime` / `read.lifetime` | `7776000` / `86400` | Seconds a G1 / G3 grant lasts at most; never past the credential's expiry |
| `edc.catalog.registry.status.grace` | `86400` | Seconds a grant survives while its credential's status list cannot be read |
| `edc.catalog.registry.reconcile.period` / `revalidate.period` | `30` / `300` | Seconds between reconciliations of enrollments and directory / revalidations of credentials |
| `edc.catalog.registry.name` | `Federated Catalog` | Name of the catalog in the federated read |
| `edc.participant.id` | | did:jwk of the GNAP key (`scripts/run.sh` sets it) |
| `edc.participant.context.id`, else `edc.participant.id` | | Context of the directory and the cache |
| `edc.catalog.gnap.private-key.alias` / `edc.catalog.gnap.certificate.alias` | (required) | PKCS#8 key and PEM certificate in the Vault |
| `edc.catalog.gnap.wallet.url` | `http://127.0.0.1:7003/api/v1` | The catalog's Fafnir wallet API |
| `edc.catalog.gnap.callback.url` | `http://127.0.0.1:8383/gnap/callback` | Public finish callback of the catalog's own grants, as the agents reach it |
| `edc.catalog.gnap.authority.url` | (no onboarding) | Heimdall. When set, the catalog requests both credentials at startup; until it has them the gate grants nothing |
| `edc.catalog.gnap.authority.vc-configuration` / `vc-type` | `DataSpaceParticipant_jwt_vc_json` / `DataSpaceParticipant` | Credential to request / credential that makes the request unnecessary |
| `edc.catalog.gnap.display-name` | `FederatedCatalog` | Required GNAP `display.name`. The client `class_id` is fixed to `FederatedCatalog` |
| `edc.catalog.gnap.token.refresh-margin` / `edc.catalog.gnap.grant.retry` | `60` / `120` | Seconds before expiry to renew a token / seconds after which an unfinished grant is retried |
| `edc.catalog.gui.enabled` | `false` | Serves the console. It has no login: only on a private network or behind an authenticating proxy |
| `web.http.gui.port` / `web.http.gui.path` | `8080` / `/console` | Web console context. Not `/`: EDC keys contexts by path, and the GNAP context holds `/` for `/.well-known/did.json` |
| `edc.feature.persistence=postgres` | | Required. Without it the directory, enrollments and grants stay in memory |
| `edc.sql.store.enrollment.datasource` / `edc.sql.store.gategrant.datasource` | `default` | Datasources of `edc_participant_enrollment` / `edc_gnap_gate_grant`, created at startup if missing |

## Operator API

On the Management API, with its key:

| Route | |
|---|---|
| `GET /api/management/v1/participant-registry/enrollments` | Every enrollment in every state, with the catalog's crawl grant |
| `DELETE /api/management/v1/participant-registry/enrollments/{did}` | Withdraws the agent and revokes its G1 grant. 202 if the crawl grant revocation is still pending |

## Web console

`extensions/catalog-gui` serves the `gui/` build at the root of the `gui` context when `edc.catalog.gui.enabled` is
true. Gradle packs the build into the jar under `catalog-gui/`. SPA routes fall back to `index.html`.

The console makes these calls, and the same context answers them (`Cache-Control: no-store`, 503 if the store fails):

| Route | |
|---|---|
| `GET /federation.json` | The federated read (as G3, in process, without a grant) |
| `GET /registry.json` | Every enrollment, withdrawn ones included, with the catalog's G2 crawl grant |
| `GET /grants.json` | The latest 200 gate grants (G1 and G3) of this catalog, newest first. No tokens, hashes, nonces or client keys |
| `GET /gui-config.json` | The catalog's DID |

The console's own pages:

| Page | |
|---|---|
| `/catalog` | The enrolled agents with their cached catalogs and crawl state. Search by name, URL or DID |
| `/catalog/participant/{did}` | One agent: datasets (with the filters of `/datasets`), policies, data services, enrollment, last crawl and the raw DSP catalog |
| `/catalog/participant/{did}/dataset/{id}` | One dataset: DCAT metadata, ODRL offers and distributions |
| `/datasets` | Every dataset, as cards or a table, filtered by any field they carry: DCAT metadata, offer policies, distributions, dates and other properties. The filters are in the URL (`?q=rail&participant={did}`) |
| `/participants` | Every enrollment and its state, with the G2 crawl grant. Filter by state |
| `/grants` | The gate grants agents asked for (G1, G3), and the G2 grants the catalog holds. Filter by state and access |
