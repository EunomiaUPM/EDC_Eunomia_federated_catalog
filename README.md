# Eunomia Federated Catalog

[![CI](https://github.com/EunomiaUPM/EDC_Eunomia_federated_catalog/actions/workflows/ci.yml/badge.svg)](https://github.com/EunomiaUPM/EDC_Eunomia_federated_catalog/actions/workflows/ci.yml)
[![Container](https://github.com/EunomiaUPM/EDC_Eunomia_federated_catalog/actions/workflows/container.yml/badge.svg)](https://github.com/EunomiaUPM/EDC_Eunomia_federated_catalog/actions/workflows/container.yml)
[![Image](https://img.shields.io/badge/ghcr.io-edc__eunomia__federated__catalog-2496ED?logo=docker&logoColor=white)](https://github.com/orgs/EunomiaUPM/packages/container/package/edc_eunomia_federated_catalog)
[![EDC](https://img.shields.io/badge/EDC-1.0.0-1f7647)](https://github.com/eclipse-edc/FederatedCatalog)
[![Java](https://img.shields.io/badge/Java-21-ED8B00?logo=openjdk&logoColor=white)](https://adoptium.net/)
[![DSP](https://img.shields.io/badge/DSP-2025--1-4a5568)](https://eclipse-dataspace-protocol-base.github.io/DataspaceProtocol/2025-1/)

An [Eclipse EDC](https://github.com/eclipse-edc/FederatedCatalog) 1.0 Federated Catalog that crawls ds-protocol
agents, with Heimdall as the dataspace authority. It is meant for interoperability testing between EDC and the
Eunomia stack.

- **Voluntary enrollment (G1).** The catalog is a GNAP authorization server with DS-Agent's wire format. An agent
  enrolls itself by asking it for the `https://w3id.org/gnap4ds/enrollment` access and presenting its
  `DataSpaceParticipant` credential over OID4VP. Revoking its last such grant withdraws the agent. Heimdall does not choose
  the participants: a new catalog has none.
- **Automatic crawl (G2).** For each enrolled agent the catalog asks the agent for DSP catalog access, like any other
  agent, and crawls it periodically. The agent's `Draft`/`Published` states and discovery governance decide what the
  catalog sees.
- **Federated read (G3).** Any accredited agent can ask for `catalog` access to `/api/v1/federated-catalog` and read
  the enrolled agents with their cached catalogs.
- **Identity.** At startup the catalog obtains `DataSpaceCatalog` and `DataSpaceParticipant` from Heimdall.
- **Web console.** A catalog browser built on `@eunomia/ui`, embedded in the runtime and off by default.

## Quick start

For the host launcher, use Docker, JDK 21, Node 22, OpenSSL 3 and Python 3. Start Heimdall and the two
agents separately using their matching development configurations. Use a test network only. The host
launcher exposes an unauthenticated console.

```bash
scripts/run.sh          # catalog and embedded console, on the host
scripts/run-docker.sh   # the same, in Docker
```

Set `HEIMDALL_URL` to the authority's published address if different from `http://127.0.0.1:1500`.
The host and the wallet container must both reach the published issuer URL. For a Docker Desktop authority
publishing `host.docker.internal`, ensure that name also resolves on the host.

Onboard the agents with `ds-protocol/scripts/onboarding/auto-onboarding-dev.sh`. An agent then enrolls from its
console, or through its auth API (see [Enrolling an agent](docs/development.md#enrolling-an-agent)).

| Port | |
|---|---|
| `8080` | Web console (read-only, **no authentication**, only with `edc.catalog.gui.enabled=true`) |
| `8181` | Management API (`x-api-key`): the operator's enrollment list and forced withdrawal |
| `8383` | Public GNAP context: gate, OID4VP verifier, DID document, federated read, finish callback |

The container image is `ghcr.io/eunomiaupm/edc_eunomia_federated_catalog`. Running it needs PostgreSQL, Vault and a
Fafnir wallet; see [`deployment/docker-compose.yaml`](deployment/docker-compose.yaml).

## Repository

| Path | |
|---|---|
| `spi/catalog-spi` | The contracts the extensions talk to each other through |
| `extensions/gnap-gate` | The catalog's GNAP authorization server and OID4VP verifier: enrollment (G1) and federated read (G3) |
| `extensions/participant-registry` | Who is in the catalog: enrollments → `TargetNodeDirectory`, the federated catalog, the operator API |
| `extensions/crawl-access` | The catalog's grants with the agents it crawls (G2), and `IdentityService` for the crawler |
| `extensions/catalog-identity` | The catalog's DID and key, its wallet and its onboarding with Heimdall |
| `extensions/catalog-gui` | Serves `gui/` from the jar at `/console` on port 8080 |
| `extensions/gnap-protocol`, `extensions/catalog-common` | Libraries: GNAP messages and signatures; stores, URLs and JSON |
| `launchers/federated-catalog` | Shaded runtime and Dockerfile |
| `gui/` | Web console (React, `@eunomia/ui`) |
| `deployment/`, `scripts/` | Local services, example configuration, run scripts |

## Documentation

- [How it works](docs/design.md): the four grants, the gate, enrollment, crawl and read, and known limitations
- [Configuration](docs/configuration.md): every setting, and the console's routes
- [Development](docs/development.md): scripts, tests, the console in dev mode, Docker and CI
