#!/usr/bin/env bash
# Runs the Federated Catalog on the host against deployment/docker-compose.yaml (database, migrations, vault and
# the catalog's Fafnir wallet).
#   HEIMDALL_WEBHOOK_SECRET=... scripts/run-catalog.sh
# The secret goes to the vault; give the same one to the Heimdall subscription (scripts/subscribe-heimdall.sh).
# The GNAP identity (key, certificate, did:jwk) is created once by scripts/fc-identity.sh and seeded into the vault;
# its did:jwk becomes edc.participant.id.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
LOGS="$ROOT/.run"
mkdir -p "$LOGS"
: "${HEIMDALL_WEBHOOK_SECRET:?set HEIMDALL_WEBHOOK_SECRET}"
export HEIMDALL_WEBHOOK_SECRET

"$ROOT/scripts/fc-identity.sh"
(cd "$ROOT" && ./gradlew -q :launchers:federated-catalog:shadowJar)
docker compose -f "$ROOT/deployment/docker-compose.yaml" up -d --wait fc-db fc-vault fc-wallet
docker compose -f "$ROOT/deployment/docker-compose.yaml" run --rm -q fc-migrations >/dev/null
docker compose -f "$ROOT/deployment/docker-compose.yaml" run --rm -q fc-vault-seed >/dev/null

# wait for a running catalog to let its ports go, or the new one fails to bind
pkill -f "federated-catalog.jar" 2>/dev/null || true
for _ in $(seq 1 30); do pgrep -f federated-catalog.jar >/dev/null || break; sleep 1; done
EDC_PARTICIPANT_ID="$(cat "$ROOT/.run/identity/did")" \
EDC_FS_CONFIG="$ROOT/deployment/config/federated-catalog.properties" \
    nohup "${JAVA_HOME:+$JAVA_HOME/bin/}java" -jar "$ROOT/launchers/federated-catalog/build/libs/federated-catalog.jar" >"$LOGS/federated-catalog.log" 2>&1 &

for _ in $(seq 1 60); do
    if grep -q "Runtime .* ready" "$LOGS/federated-catalog.log" 2>/dev/null; then
        echo "Federated Catalog ready, log in $LOGS/federated-catalog.log"
        exit 0
    fi
    if ! pgrep -f federated-catalog.jar >/dev/null; then
        tail -40 "$LOGS/federated-catalog.log" >&2
        exit 1
    fi
    sleep 1
done
echo "Federated Catalog not ready after 60 s, see $LOGS/federated-catalog.log" >&2
exit 1
