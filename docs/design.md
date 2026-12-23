# How it works

The runtime is an EDC 1.0.0 Federated Catalog with five extensions. They know each other only through the interfaces
of `spi/catalog-spi`, so each one can be replaced:

| Extension | Does | Offers | Uses |
|---|---|---|---|
| `catalog-identity` | The catalog's did:jwk, its wallet, its credentials from Heimdall, the public web context | `CatalogIdentity`, `CredentialWallet` | |
| `crawl-access` | The grants the catalog asks agents for (G2) and the crawler's tokens | `CrawlAccess`, EDC's `IdentityService` | `CatalogIdentity`, `CredentialWallet` |
| `participant-registry` | Enrollments, the crawler's directory, the federated catalog, the operator API | `EnrollmentLifecycle`, `FederatedCatalogView` | `CrawlAccess` |
| `gnap-gate` | The grants agents ask the catalog for (G1, G3), with an OID4VP verifier | `GateGrantsView` | `CatalogIdentity`, `EnrollmentLifecycle`, `FederatedCatalogView` |
| `catalog-gui` | The web console | | `FederatedCatalogView`, `GateGrantsView`, `CatalogIdentity` |

`gnap-protocol` (GNAP messages, HTTP Message Signatures, JOSE) and `catalog-common` (versioned stores in memory and
SQL, URLs, JSON) are plain libraries. Every module's `package-info.java` says what its classes do.

## The four grants

| Grant | Asks → grants | Allows |
|---|---|---|
| **G1 · Enrollment** | Agent → catalog | Being listed and crawled. The grant holds the consent: revoking the agent's last G1 grant withdraws it |
| **G2 · Crawl** | Catalog → enrolled agent | Reading the agent's DSP catalog as the catalog. The agent's governance decides what it shows |
| **G3 · Federated read** | Any accredited agent → catalog | Reading the enrolled agents and their cached catalogs |
| **G4 · Direct read** | Consumer → provider | Reading the provider's DSP catalog as the consumer; between agents only |

```
Heimdall ◄── GNAP + OID4VCI at startup (DataSpaceCatalog, DataSpaceParticipant) ── FC ── Fafnir wallet (did:jwk)

Agent ──G1: POST :8383/api/v1/gate/access {enrollment} ─► gate ── OID4VP ◄── agent's wallet
                                                           │ continuation approved
                                                           ▼
                         edc_participant_enrollment ── /.well-known/dspace-version of the agent's origin
                                                           │ ACTIVE
                                                           ▼
              TargetNodeDirectory (projection) ── G2: the catalog's grant with the agent (edc_gnap_grant)
                                                           │ every edc.catalog.cache.execution.period.seconds
                                                           ▼
                     CatalogCrawlerManager ──DSP, Authorization: Bearer <G2 token>──► agent
                                                           │
Consumer ──G3: Bearer <token> GET :8383/api/v1/federated-catalog ─► cache, filtered by the current enrollments
```

## The gate

The gate speaks DS-Agent's GNAP4DS dialect (`crates/auth`, ymir), so agents reach it with their `/peer-connection`
API as they reach another agent. It lives on the public `gnap` context, without the Management API key.

| Route | |
|---|---|
| `POST /api/v1/gate/access` | Grant request, signed (HTTP Message Signatures, `tag="gnap"`) with `client.key` |
| `POST /api/v1/gate/continue/{id}` | Continuation with `interact_ref`, `Authorization: GNAP <continuation token>` |
| `PATCH /api/v1/gate/continue/{id}` | Modification: an approved grant asks for more, with a new presentation |
| `POST`/`DELETE /api/v1/gate/token/{id}` | Token rotation / revocation (revoking the last G1 grant of an agent withdraws it; with another left, the enrollment moves to it) |
| `GET`/`POST /api/v1/verifier/request/{state}` | The signed OID4VP request object (`oauth-authz-req+jwt`, the catalog's did:jwk) |
| `POST /api/v1/verifier/verify/{state}` | The wallet's `direct_post` |
| `GET /api/v1/federated-catalog` | G3 read, `Authorization: Bearer <token>` |
| `GET /.well-known/did.json` | The catalog's DID document: `AuthorizationServer`, `FederatedCatalog`, `ParticipantRegistry` |

Accesses:

- **G1**: `{"type":"https://w3id.org/gnap4ds/enrollment","locations":["{public}/api/v1/participants"]}`.
- **G3**: `catalog` at `{public}/api/v1/federated-catalog`, or `dataset` at `{public}/api/v1/federated-catalog/catalog/datasets`
  (what DS-Agent's `AccessNeed::Catalog` asks for).

A request may hold G1, G3 or both; any other access is refused. DS-Agent keeps one grant per peer and widens it with
a modification, so an enrolled agent that then reads asks for both. A token covers only what was asked for and
presented: a G1 token never reads. A modification needs a new presentation by the same holder, keeps the tokens
already issued working meanwhile and cannot narrow the grant.

The interaction:

1. The request is checked: signature over the gate's public URL (`edc.catalog.registry.public.url`), `display.name`,
   `interact.start` with `oid4vp` and a `push` finish to an https URI. Nothing is granted while the catalog has not
   obtained its own credentials (503).
2. The answer carries the `continue` URI and token and an `openid4vp://` link whose request object the catalog signs
   with its did:jwk. DS-Agent presents automatically when the signer is the DID it was told to connect to.
3. The presentation must answer the DCQL query for `edc.catalog.registry.credential.types` (`DataSpaceParticipant`):
   - the VP is signed by the holder (did:jwk or did:web), addressed to the catalog and bound to the request nonce;
   - each VC is signed by a trusted issuer (`edc.catalog.registry.trusted-issuers`, by default the DID in the
     authority's `did.json`), issued to the holder, valid now, and its `BitstringStatusListEntry` bits are clear;
   - with `edc.catalog.registry.holder-binding` the holder's key is the key that signed the grant request.
4. The outcome is stored, then pushed to `finish.uri` (`interact_ref` and `hash`, or `rejected`), then answered to the
   wallet. The push carries no secret; the agent continues inside its callback.
5. The signed continuation issues the tokens. Tokens are stored as SHA-256 hashes only. For G1 the enrollment is
   recorded in the same transaction.

Lifetimes: the access token lives `edc.catalog.registry.access.lifetime`; the grant (management token) lives the
enrollment or read lifetime, never past the credential's expiry. Every `edc.catalog.registry.revalidate.period` the
status lists are read again: a revoked or suspended credential revokes its grants, and one that cannot be checked
for longer than `edc.catalog.registry.status.grace` too.

## Enrollments

An enrollment is keyed by participant context and the holder's DID. States: `RESOLVING` → `ACTIVE` →
`WITHDRAWING` → `WITHDRAWN`.

- **Origin.** For a did:web the agent's origin is the domain of its DID. A did:jwk names no place, so the origin is
  that of the finish URI the agent received the push on. The DSP endpoint is read from that origin's
  `/.well-known/dspace-version` (DSP 2025-1); redirects or absolute paths to another origin are refused.
- **Activation.** Once resolved the enrollment is `ACTIVE`, the agent is inserted in `TargetNodeDirectory` (node id
  and counter-party id = DID) and the catalog starts G2.
- **Enrolling again.** DS-Agent asks for a new grant on each connect. From the same origin, the enrollment and its
  crawl grant stay as they are, now held by the new grant. From another origin, or if the last crawl failed, the
  enrollment starts over with a new G2 grant. So it does if the first crawl after enrolling again fails: the agent may
  have been reinstalled and know nothing of the grant that was kept.
- **Reconciliation.** Every `edc.catalog.registry.reconcile.period` the directory is rebuilt from the enrollments:
  pending resolutions are retried, expired enrollments withdrawn, unfinished withdrawals completed and nodes nobody
  enrolled removed. The directory is a projection; losing it only delays the crawl.
- **Withdrawal.** The agent revokes its last G1 grant (DS-Agent: `DELETE /request/{id}`; DS-Agent asks for a new grant
  on each connect, so an agent may hold several, and revoking one with another left moves the enrollment to it), the operator calls
  `DELETE /api/management/v1/participant-registry/enrollments/{did}`, the grant expires or its credential is lost.
  The agent is hidden at once; its node and G2 grant go next.
- **Crawl outcome.** Each `TargetNodeCrawled` event records the time of the last good crawl or the error.

## The federated read

`GET /api/v1/federated-catalog` (G3) and the console's `/federation.json` return:

```json
{
  "catalog": {"id": "did:jwk:…", "name": "Federated Catalog"},
  "participants": [{
    "participant_id": "did:web:provider.example", "name": "Provider", "dsp_url": "https://provider.example/dsp/current",
    "enrolled_at": "…", "crawl": {"state": "ok|failed|pending|no_access", "error": "…", "crawled_at": "…"},
    "catalog": { "@id": "…", "dcat:dataset": [ … ] }
  }]
}
```

Only active enrollments are listed, and only the catalog cached from their current DSP endpoint is served: a catalog
cached before a withdrawal or from an earlier endpoint never is. Nor is the catalog of an agent that refused or
revoked G2 (`no_access`). The catalog is the one EDC's Management API would return (`FEDERATED_CATALOG_API:v4`).
A failed crawl keeps the last good copy, marked `failed`.

## The catalog as a GNAP client (identity and G2)

ds-protocol agents only accept requests to `/dsp/current/catalog/request` that carry `Authorization: Bearer <token>`,
where the agent issued the token itself through GNAP4DS. The catalog obtains these tokens the way any agent does.
Signatures and message formats follow ds-protocol and ymir. The tests check them against a request captured from a
real agent (`agent-signed-request.json`).

1. **Identity.** `scripts/fc-identity.sh` creates the identity once:
   - an RSA key and a self-signed certificate, shaped like the agents' ones;
   - its did:jwk, in `.run/identity/did`.

   The Vault seed stores the key and the certificate as `fc-gnap-private-key` and `fc-gnap-certificate`.
   `edc.participant.id` is that did:jwk.
2. **Wallet.** `fc-wallet` runs the same Fafnir v0.6.0 image as the agents. At startup, if the wallet is empty, the
   catalog registers its key and did:jwk in it (`/keys/new`, `/dids/new`).
3. **Onboarding.** The catalog requests `DataSpaceCatalog` first and `DataSpaceParticipant` second,
   skipping credentials that are still valid. The first issuance determines the stored role on Heimdall
   `4e0dff0` with Ymir `88d3c88`. This order cannot repair an existing registration as `Agent`.
   GNAP uses a fixed `class_id` and the configured `display.name`. For each missing credential:
   - It asks `{authority}/api/v1/gate/access` for it with the certificate only (`start: [""]`).
   - Heimdall approves it at once. This needs `is_cert_allowed`, `auto_approve_cert` and Light trust.
   - The wallet redeems the offer over OID4VCI.
4. **Grant with each agent (G2).** A grant starts when an enrollment becomes active, and again on each
   reconciliation while it has none. A grant from before the enrollment, or for another DSP endpoint, is revoked and
   replaced. Only agents in the directory get a token: `CrawlIdentityService` refuses any other audience.
   1. The catalog requests access from `{base}/api/v1/gate/access`, or from the `AuthorizationServer` in the agent's
      DID document.
      - It asks for `https://w3id.org/gnap4ds/dataset` on `{dsp}/catalog/datasets`, like `AccessNeed::Catalog`.
      - It uses `oid4vp` interaction with a `push` finish.
   2. The wallet presents the credential.
   3. The agent sends `interact_ref` and `hash` to the callback.
   4. The catalog then finishes the grant:
      - it checks the hash;
      - it continues the request, signed, with `GNAP <continuation token>`;
      - it stores the access token (1 h) and the management token (7 days).
5. **Use.** `CrawlIdentityService` hands the DSP dispatcher `Bearer <token>` for the audience, which is the agent's
   DID.
   - A token that expires within `edc.catalog.gnap.token.refresh-margin` seconds is renewed with the management
     token.
   - If renewal fails, a new grant starts. That crawl round fails, and the next one has a token.
6. **Removal.** On withdrawal the catalog revokes the token with a signed `DELETE` to the management URI, then
   deletes the grant. If the agent cannot be reached the grant is kept and the revocation retried.

Grants live in `edc_gnap_grant`. The EDC migrations image does not know this table, so the extension creates it
with `CREATE TABLE IF NOT EXISTS`. Writes are conditional on a `version` column. With several replicas, only one
runs each grant and the others share its token.

## Known limitations

- **Generic auth endpoint.** DS-Agent starts G1 with its generic `POST /api/v1/peer-connection/connect`. Anyone who may
  call that endpoint on an agent can enroll it in any catalog, or ask any other access in its name. Restricting it is
  a change to DS-Agent's auth, left out of this work.
- **Enrollment and read in one grant.** Each `/connect` makes a new grant, and DS-Agent presents the latest approved
  one, so its console asks for enrollment and read together once the user holds either. Unenrolling ends that grant,
  and read access with it; the console then offers to ask for read again.
- **Finish push target.** The catalog posts the finish to the `finish.uri` the client chose (https required unless
  `edc.catalog.registry.https.required=false`); it is not checked against the holder's DID.
- **Failed unenroll at the agent.** If the agent's `DELETE` does not reach the catalog, the agent marks its grant
  finalized anyway. The enrollment lasts until its grant expires or the operator withdraws it.
- **Crawl only.** The catalog does not serve DSP, so `verifyJwtToken` rejects everything.
- **No console login.** The web console has no authentication. It shows what G3 shows without a grant, plus every
  enrollment and the latest gate grants (who asked, for what, state and dates, never tokens). It is off unless
  `edc.catalog.gui.enabled=true`.
- **Plain-text client tokens.** The catalog's own G2 tokens are stored unencrypted in `edc_gnap_grant`, as the agents
  do in their own database. The gate keeps only hashes.
- **Certificate-only onboarding.** It needs `auto_approve_cert`. Under Strict trust a self-signed certificate is not
  enough; a qualified one is needed.
- **Duplicate credentials.** Several replicas starting at once with an empty wallet each request a credential. The
  wallet then holds more than one, which is harmless.
- **Stale cache.** A withdrawn agent is hidden at once, but its catalog stays physically in EDC's cache until it
  expires.
- **Duplicate `Content-Type` from Fafnir.** Fafnir 0.6.0 sends `Content-Type` twice when it fetches the request
  object, and Jersey answers 400 to that before any JAX-RS filter. A Jetty customizer on the `gnap` connector
  (`SingleContentTypeCustomizer`) collapses identical values; different ones still get the 400.
- **Published URLs.** The catalog must reach Heimdall and the agents at the exact URLs they announce, because GNAP
  signatures cover the URL. For a dataspace on `127.0.0.1` with the catalog in Docker, see
  [development.md](development.md#docker).
