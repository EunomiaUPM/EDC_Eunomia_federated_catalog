# Configuration

A complete example is [`deployment/config/federated-catalog.properties`](../deployment/config/federated-catalog.properties).
Any setting can also be passed as an environment variable: `edc.participant.id` becomes `EDC_PARTICIPANT_ID`.

## Settings

| Setting | Default | |
|---|---|---|
| `web.http.webhook.port` / `web.http.webhook.path` | `8383` / `/webhook` | Own web context, without `auth.type`, so the Management API key does not apply. Serves the webhook and the GNAP callback |
| `edc.catalog.webhook.secret.alias` | (required) | Vault alias of the HMAC secret shared with the Heimdall subscription |
| `edc.catalog.webhook.dsp.https.required` | `true` | Rejects agents whose base URL or DSP endpoint is not `https`. Set it to `false` only locally |
| `edc.participant.id` | | did:jwk of the GNAP key (`scripts/run.sh` sets it) |
| `edc.participant.context.id`, else `edc.participant.id` | | Context the nodes are written to, the one the crawler reads |
| `edc.catalog.gnap.private-key.alias` / `edc.catalog.gnap.certificate.alias` | (required) | PKCS#8 key and PEM certificate in the Vault |
| `edc.catalog.gnap.wallet.url` | `http://127.0.0.1:7003` | The catalog's Fafnir wallet API |
| `edc.catalog.gnap.callback.url` | `http://127.0.0.1:8383/webhook/gnap/callback` | Public callback URL, as the agents reach it |
| `edc.catalog.gnap.authority.url` | (no onboarding) | Heimdall. When set, the catalog requests its credential at startup |
| `edc.catalog.gnap.authority.vc-configuration` / `vc-type` | `DataSpaceParticipant_jwt_vc_json` / `DataSpaceParticipant` | Credential to request / credential that makes the request unnecessary |
| `edc.catalog.gnap.class-id` | `FederatedCatalog` | GNAP client `class_id`, the nick the agents see |
| `edc.catalog.gnap.token.refresh-margin` / `edc.catalog.gnap.grant.retry` | `60` / `120` | Seconds before expiry to renew a token / seconds after which an unfinished grant is retried |
| `web.http.gui.port` / `web.http.gui.path` | `8080` / `/` | Web console context, without authentication |
| `edc.catalog.gui.management.url` | `http://127.0.0.1:{web.http.management.port}{web.http.management.path}` | Management API the console reads the cache from. Uses `web.http.management.auth.key`, or the Vault alias in `web.http.management.auth.key.alias` |
| `edc.catalog.gui.authority.url` | `edc.catalog.gnap.authority.url` | Heimdall, for participant names |
| `edc.feature.persistence=postgres` | | Required. Without it the BOM's SQL directory is not loaded and grants stay in memory |

## Web console

`extensions/catalog-gui` serves the `gui/` build at the root of the `gui` context. Gradle packs the build into the
jar under `catalog-gui/`. SPA routes fall back to `index.html`.

The console makes only three calls, and the same context answers them:

| Route | |
|---|---|
| `POST /fc/v4/catalogs/request` | Forwarded to the Management API with its key, so the browser never sees the key. This is the only Management API request that is forwarded |
| `GET /authority/.well-known/federated-catalog` | Fetched from Heimdall |
| `GET /gui-config.json` | The catalog's DID, which the console leaves out of the participant list |

The console's own pages:

| Page | |
|---|---|
| `/catalog` | Heimdall's participants with their cached catalogs. Search by name, URL or DID; filter crawled / not crawled |
| `/catalog/participant/{did}` | One participant: datasets, policies, data services and the raw DSP catalog |
| `/catalog/participant/{did}/dataset/{id}` | One dataset: DCAT metadata, ODRL offers and distributions |
| `/datasets?participant={did}` | Every dataset, filtered by participant and text, as cards or a table |
