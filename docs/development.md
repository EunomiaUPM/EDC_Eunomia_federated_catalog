# Development

## Scripts

| Script | |
|---|---|
| `scripts/run.sh` | Runs the catalog as it ships. Details below. `--skip-gui` keeps the console already built; `--stop` stops the catalog |
| `scripts/run-dev.sh` | Runs a dev session. Details below. `--no-stack` skips Heimdall and the agents when they are already up |
| `scripts/dev-stack.sh` | Heimdall on :1500, provider on :1200, consumer on :1100. `--stop` stops the three binaries |
| `scripts/subscribe-heimdall.sh` | Subscribes the webhook to `participants:*` and `heimdall:vc_status:*`. Idempotent |
| `scripts/fc-identity.sh` | Creates the catalog's identity in `.run/identity`, once |

`scripts/run.sh` does, in order:

1. builds the console and the jar;
2. starts PostgreSQL with its migrations, Vault and the wallet (:7003);
3. starts the catalog on the host, with the console on :8080;
4. subscribes the webhook, if Heimdall answers.

`scripts/run-dev.sh` starts `dev-stack.sh`, then `run.sh --skip-gui`, then Vite with hot reload on :5180, in the
foreground. Ctrl-C stops Vite and the catalog. Heimdall, the agents and the containers keep running.

The webhook secret is `HEIMDALL_WEBHOOK_SECRET` if set. Otherwise it is `.run/webhook-secret`, which `run.sh`
creates on first use.

If `JAVA_HOME` is not a JDK 17+, `run.sh` looks for one that is installed.

Logs, the identity and the secret are kept in `.run/`, which git ignores.

`dev-stack.sh` mounts the private key the agents' Fafnir wallets need to request credentials
(`deployment/dev-overrides/fafnir-agent-key.yaml`). ds-protocol's dev compose files do not mount it. A new wallet
writes the key when the agent registers it, so the mount is a writable copy in `.run/agent-keys/<agent>`, not
ds-protocol's own file.

### Re-issuing a credential

If an agent already had a credential, the onboarding script skips it and Heimdall emits no event. To request a new
one, call `POST {agent}/api/v1/vc-request/beg`. Heimdall then emits `participants:updated`, and the catalog adds the
agent and negotiates its grant.

To check the result:

```bash
curl -X POST http://127.0.0.1:8181/api/management/v4/catalogs/request -H 'x-api-key: change-me-management-key' \
  -H 'content-type: application/json' -d '{"@context":{"@vocab":"https://w3id.org/edc/v0.0.1/ns/"},"@type":"QuerySpec"}'
docker exec fc-db psql -U catalog -d federated_catalog -c 'select peer_id, state, version from edc_gnap_grant'
```

## Tests

```bash
./gradlew test                       # unit tests
./gradlew test -PincludeIntegration  # adds PostgreSQL through Testcontainers
```

The integration tests cover two stores:

- the target directory, against the schema of the official migrations image;
- the grant store.

## Web console

`gui/` is a Vite + React app built on `@eunomia/ui`. The library comes from ds-protocol's vendored tarball,
`gui/vendor/eunomia-ui-0.3.1-local.3.tgz`; that version includes `AdminWorkspace` and the compact `admin.css`.

Several parts mirror ds-protocol's Catalog Browser:

- the pages and routes;
- the type scale;
- the ODRL cards.

The accent colour is set by `data-brand="federated-catalog"` in `gui/src/index.css`.

```bash
cd gui && npm install && npm run dev   # http://127.0.0.1:5180
```

Vite proxies the console's three backend calls. These environment variables set where they go:

| Variable | Default |
|---|---|
| `FC_MANAGEMENT_URL` | `http://127.0.0.1:8181` |
| `FC_MANAGEMENT_KEY` | `change-me-management-key` |
| `AUTHORITY_URL` | `http://127.0.0.1:1500` |
| `FC_PARTICIPANT_ID` | read from `.run/identity/did` |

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

See the Docker networking limitation in [design.md](design.md#known-limitations).

## CI

| Workflow | When | |
|---|---|---|
| `ci.yml` | Every push and pull request | Builds and type-checks the console, then runs `./gradlew build -PincludeIntegration`. Checks that the jar contains the console and uploads it |
| `container.yml` | Pushes to `main`, `v*` tags, pull requests | Builds the image. Except on pull requests, pushes it to `ghcr.io/eunomiaupm/edc_eunomia_federated_catalog` with branch, `sha-…`, version and `latest` tags |
