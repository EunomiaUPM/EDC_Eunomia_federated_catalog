# How it works

The runtime is an EDC 1.0.0 Federated Catalog with three extensions:

- `participant-webhook` keeps the crawler's target directory in sync with Heimdall.
- `gnap-client` gives the catalog an agent identity and the GNAP tokens the agents ask for.
- `catalog-gui` serves the web console.

```
Heimdall ──signed webhook (X-Hub-Signature-256)──► FC :8383/webhook/participants/events
   ▲                                                 │ GET {base_url}/.well-known/dspace-version
   │ GNAP (cert) → OID4VCI                           ▼
   │ at startup                      edc_target_node_directory (PostgreSQL)
   │                                                 │ ParticipantLifecycleListener
   FC ─── Fafnir wallet (did:jwk, VC) ◄── OID4VP ────┤
                                                     ▼
                         GNAP: grant → presentation → callback → token  ──► edc_gnap_grant (PostgreSQL)
                                                     │
                                                     ▼  every edc.catalog.cache.execution.period.seconds
                     CatalogCrawlerManager ──DSP, Authorization: Bearer <GNAP token>──► agents
```

## Heimdall webhook

The webhook has its own web context. It does not use the Management API key: every request must carry an HMAC
signature (`X-Hub-Signature-256`), which is checked in constant time. The secret is read from the Vault.

Heimdall's event format (`ymir-events`) is accepted in two forms: the full envelope, or the bare payload with the
topic in `X-Event-Topic`.

| Topic | Action |
|---|---|
| `participants:registered`, `participants:updated` | Upsert, if `participant_type` is `Agent` |
| `participants:trust_updated` | Upsert if `trust_status` is `active`, remove otherwise |
| `participants:revoked`, `participants:removed` | Remove `participant_id` |
| `heimdall:vc_status:revoke`, `heimdall:vc_status:suspend` | Remove `holder_did` |
| about the catalog itself (its DID is `edc.participant.id`) | Ignored: Heimdall also announces the catalog when it issues its credential |
| anything else | 204 and a log line |

Each node is written with these fields:

- `name = id = counterPartyId = DID`;
- `url`: the DSP 2025-1 endpoint the agent announces at `/.well-known/dspace-version`;
- `participantContextId`: the catalog's own context;
- `supportedProtocols = ["dataspace-protocol-http:2025-1"]`.

After each upsert or removal the `ParticipantLifecycleListener` is notified, and the GNAP client acts on it.

Heimdall retries any response that is not 2xx:

| Status | Case |
|---|---|
| 204 | Applied or ignored |
| 401 | Missing or invalid signature; the directory is not touched |
| 400 | Malformed event |
| 422 | URL is not `https` |
| 502 | The DSP endpoint could not be resolved |
| 503 | The secret is missing from the Vault |

## GNAP client

ds-protocol agents only accept requests to `/dsp/current/catalog/request` that carry `Authorization: Bearer <token>`,
where the agent issued the token itself through GNAP4DS. The catalog obtains these tokens the way any agent does.
Signatures and message formats follow ds-protocol and ymir. The tests check them against a request captured from a
real agent (`agent-signed-request.json`).

1. **Identity.** `scripts/fc-identity.sh` creates the identity once:
   - an RSA key and a self-signed certificate, shaped like the agents' ones;
   - its did:jwk, in `.run/identity/did`.

   The Vault seed stores the key and the certificate as `fc-gnap-private-key` and `fc-gnap-certificate`.
   `edc.participant.id` is that did:jwk.
2. **Wallet.** `fc-wallet` runs the same Fafnir v0.5.0 image as the agents. At startup, if the wallet is empty, the
   catalog registers its key and did:jwk in it (`/keys/new`, `/dids/new`).
3. **Onboarding.** If the wallet holds no valid `DataSpaceParticipant` credential, the catalog requests one:
   - It asks `{authority}/api/v1/gate/access` for it with the certificate only (`start: [""]`).
   - Heimdall approves it at once. This needs `is_cert_allowed`, `auto_approve_cert` and Light trust.
   - The wallet redeems the offer over OID4VCI.
4. **Grant with each agent.** A grant starts in two cases: when the webhook adds the agent, or when the crawler needs
   a token the catalog does not have.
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
5. **Use.** `GnapIdentityService` hands the DSP dispatcher `Bearer <token>` for the audience, which is the agent's
   DID.
   - A token that expires within `edc.catalog.gnap.token.refresh-margin` seconds is renewed with the management
     token.
   - If renewal fails, a new grant starts. That crawl round fails, and the next one has a token.
6. **Removal.** The catalog revokes the token with a signed `DELETE` to the management URI, then deletes the grant.

Grants live in `edc_gnap_grant`. The EDC migrations image does not know this table, so the extension creates it
with `CREATE TABLE IF NOT EXISTS`. Writes are conditional on a `version` column. With several replicas, only one
runs each grant and the others share its token.

## Known limitations

- **Crawl only.** The catalog does not serve DSP, so `verifyJwtToken` rejects everything.
- **No console login.** The web console has no authentication. Keep port 8080 on a private network or behind an
  authenticating proxy.
- **Plain-text tokens.** GNAP tokens are stored unencrypted in `edc_gnap_grant`, as the agents do in their own
  database.
- **Certificate-only onboarding.** It needs `auto_approve_cert`. Under Strict trust a self-signed certificate is not
  enough; a qualified one is needed.
- **Duplicate credentials.** Several replicas starting at once with an empty wallet each request a credential. The
  wallet then holds more than one, which is harmless.
- **No event ordering.** A delayed upsert that arrives after a removal adds the agent back.
- **Reinstated credentials.** `heimdall:vc_status:reinstate` is ignored, because it carries no `base_url`. The agent
  comes back with its next credential issuance.
- **Stale cache.** A removed node's catalog stays in the cache for up to two crawl periods.
- **Docker networking.** The catalog must reach Heimdall and the agents at the exact URLs they announce, because GNAP
  signatures cover the URL. With the local dev stack, run the catalog on the host, not in Docker.
