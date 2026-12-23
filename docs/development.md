# Development

## Scripts

| Script | |
|---|---|
| `scripts/run.sh` | Runs the catalog as it ships. Details below. `--skip-gui` keeps the console already built; `--stop` stops the catalog |
| `scripts/run-docker.sh` | Runs the catalog in Docker against a dataspace on this host. See [Docker](#docker) |
| `scripts/run-dev.sh` | Runs a dev session. Details below. `--no-stack` skips Heimdall and the agents when they are already up |
| `scripts/dev-stack.sh` | Heimdall on :1500, provider on :1200, consumer on :1100. `--stop` stops the three binaries |
| `scripts/fc-identity.sh` | Creates the catalog's identity in `.run/identity`, once |

`scripts/run.sh` does, in order:

1. builds the console and the jar;
2. starts PostgreSQL with its migrations, Vault and the wallet (:7003);
3. starts the catalog on the host, with the console on :8080/console/ (`EDC_CATALOG_GUI_ENABLED=true`);
4. waits for the runtime and GNAP onboarding to succeed.

`scripts/run-dev.sh` starts `dev-stack.sh`, then `run.sh --skip-gui`, then Vite with hot reload on :5180, in the
foreground. Ctrl-C stops Vite and the catalog. Heimdall, the agents and the containers keep running.

If `JAVA_HOME` is not a JDK 17+, `run.sh` looks for one that is installed.

Logs and the identity are kept in `.run/`, which git ignores.

The bundled `dev-stack.sh` targets older agent layouts. With current dev checkouts, start the agents
separately. The catalog uses new Fafnir 0.6 data and key volumes. The old 0.5 database is not migrated.
Keep the existing `.run/identity` to reuse the same DID.

### Enrolling an agent

A new catalog has no participants. An agent enrolls itself from its console, or through its auth API, which
starts G1 against the catalog's gate. The console needs the catalog in the agent's config:

```yaml
catalog:
  federation:
    url: 'http://127.0.0.1:8383'
    name: 'Eunomia federated catalog'
```

The Catalog Browser then shows the catalog with Enroll, Unenroll, Request read access, the enrollment and the
crawl of the agent's own catalog. Through the auth API, with the catalog's DID from `.run/identity/did`:

```bash
curl -X POST http://127.0.0.1:1200/api/v1/peer-connection/connect -H 'content-type: application/json' -d '{
  "id": "'"$(cat .run/identity/did)"'", "nick": "FederatedCatalog",
  "url": "http://127.0.0.1:8383/api/v1/gate/access",
  "access": [{"type": "https://w3id.org/gnap4ds/enrollment", "locations": ["http://127.0.0.1:8383/api/v1/participants"]}],
  "visibility": "Private", "auto": true, "requested": true}'
```

The agent presents its `DataSpaceParticipant` automatically, because the request object is signed by the DID it was
told to connect to. Its `DELETE /api/v1/peer-connection/request/{id}` withdraws it.

To check the result:

```bash
curl http://127.0.0.1:8181/api/management/v1/participant-registry/enrollments -H 'x-api-key: change-me-management-key'
docker exec fc-db psql -U catalog -d federated_catalog -c 'select peer_id, state, version from edc_gnap_grant'
```

## Tests

```bash
./gradlew test                       # unit tests
./gradlew test -PincludeIntegration  # adds PostgreSQL through Testcontainers
```

The integration tests cover the three SQL stores (`edc_participant_enrollment`, `edc_gnap_gate_grant`,
`edc_gnap_grant`) against PostgreSQL. The gate's unit tests
run the whole G1/G3 interaction, modification included, with a client signing like DS-Agent; the presentation tests
run every case with holder and issuer named by did:jwk and by did:web.

## Web console

`gui/` is a Vite + React app built on `@eunomia/ui`. The library comes from ds-protocol's vendored tarball,
`gui/vendor/eunomia-ui-0.3.1-local.3.tgz`; that version includes `AdminWorkspace` and the compact `admin.css`.

Several parts mirror ds-protocol's Catalog Browser:

- the pages and routes;
- the type scale;
- the ODRL cards.

The accent colour is set by `data-brand="federated-catalog"` in `gui/src/index.css`.

```bash
cd gui && npm install && npm run dev   # http://127.0.0.1:5180/console/
```

Vite proxies `/console/federation.json`, `registry.json`, `grants.json` and `gui-config.json` to a running catalog's console context, `FC_GUI_URL`
(default `http://127.0.0.1:8080`).

To build a jar with the console:

```bash
(cd gui && npm ci && npm run build) && ./gradlew :launchers:federated-catalog:shadowJar
```

Without `gui/dist`, the jar still builds, but has no console.

## Docker

The Dockerfile builds everything itself, in three stages: the console with Node, then the jar with Gradle, then a
JRE image.

```bash
docker build -f launchers/federated-catalog/Dockerfile -t federated-catalog .
docker compose -f deployment/docker-compose.yaml --profile catalog up   # after scripts/fc-identity.sh
```

### With a local dataspace

`scripts/run-docker.sh` builds the image and starts it with its services. `--stop` stops the catalog.

Local agents and Heimdall announce themselves at `http://127.0.0.1:<port>`. Inside a container that address is the
container, and the URL cannot be rewritten because GNAP signatures cover it. The compose file adds `fc-loopback`, a
`socat` that shares the catalog's network and forwards those ports of its `127.0.0.1` to the host. Set
`FC_HOST_PORTS` (default `1500 1100 1200`) if yours are others. On Linux the agents have to listen on an address the
Docker bridge reaches, not only on `127.0.0.1`.

Where agents have real host names none of this is needed: start `federated-catalog` alone.

## CI

| Workflow | When | |
|---|---|---|
| `ci.yml` | Every push and pull request | Builds and type-checks the console, then runs `./gradlew build -PincludeIntegration`. Checks that the jar contains the console and uploads it |
| `container.yml` | Pushes to `main`, `v*` tags, pull requests | Builds the image. Except on pull requests, pushes it to `ghcr.io/eunomiaupm/edc_eunomia_federated_catalog` with branch, `sha-…`, version and `latest` tags |
