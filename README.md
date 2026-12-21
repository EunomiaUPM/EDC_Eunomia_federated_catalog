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

- **Heimdall webhook.** Heimdall's participant events keep the crawler's target directory up to date. An agent is
  added when it gets its credential and removed when that credential is revoked.
- **GNAP client.** ds-protocol agents do not speak DCP, so the catalog onboards with Heimdall as an agent would. It
  then negotiates a GNAP token with every agent and sends it in its DSP catalog requests.
- **Web console.** A catalog browser built on `@eunomia/ui`, embedded in the runtime. It lists the participants and
  shows each one's datasets, ODRL policies, data services and full DCAT metadata.

## Quick start

Requirements:

- Docker, JDK 17+, Node 22, Rust and `jq`;
- checkouts of Heimdall and ds-protocol (`HEIMDALL_DIR` and `DS_PROTOCOL_DIR`, by default under `~/Desktop`).

```bash
scripts/run-dev.sh   # Heimdall + two agents, the catalog, and the console with hot reload
# or
scripts/run.sh       # just the catalog as it ships, console included
```

Then onboard the agents with `ds-protocol/scripts/onboarding/auto-onboarding-dev.sh`. They show up in the console
after the next crawl.

| Port | |
|---|---|
| `8080` | Web console (read-only, **no authentication**) |
| `8181` | Management API (`x-api-key`) |
| `8383` | Heimdall webhook and GNAP callback |

The container image is `ghcr.io/eunomiaupm/edc_eunomia_federated_catalog`. Running it needs PostgreSQL, Vault and a
Fafnir wallet; see [`deployment/docker-compose.yaml`](deployment/docker-compose.yaml).

## Repository

| Path | |
|---|---|
| `extensions/participant-webhook` | Heimdall events → `TargetNodeDirectory` (PostgreSQL) |
| `extensions/gnap-client` | Identity, Heimdall onboarding, GNAP grants, `IdentityService` for the crawler |
| `extensions/catalog-gui` | Serves `gui/` from the jar at `/` on port 8080 |
| `launchers/federated-catalog` | Shaded runtime and Dockerfile |
| `gui/` | Web console (React, `@eunomia/ui`) |
| `deployment/`, `scripts/` | Local services, example configuration, run scripts |

## Documentation

- [How it works](docs/design.md): webhook events, the GNAP flow, and known limitations
- [Configuration](docs/configuration.md): every setting, and the console's routes
- [Development](docs/development.md): scripts, tests, the console in dev mode, Docker and CI
