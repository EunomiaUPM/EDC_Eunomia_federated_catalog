#!/usr/bin/env bash
# Runs the Federated Catalog on the host as it ships: the web console built into the jar and served on :8080.
#
#   scripts/run.sh               builds the console and the jar, starts the FC's Docker services and the FC
#   scripts/run.sh --skip-gui    keeps the console already in gui/dist (or none) and only builds the jar
#   scripts/run.sh --stop        stops the FC (the Docker services stay up)
#
# Docker services from deployment/docker-compose.yaml: PostgreSQL + migrations, Vault and the FC's Fafnir wallet
# (:7003). The GNAP identity is created once by scripts/fc-identity.sh; its did:jwk becomes edc.participant.id.
# HEIMDALL_WEBHOOK_SECRET defaults to the one kept in .run/webhook-secret (created on first run); it is seeded into
# the Vault and, when Heimdall answers on HEIMDALL_URL (default http://127.0.0.1:1500), used to subscribe the webhook.
# JAVA_HOME must hold a JDK >= 17; if not set, the newest one /usr/libexec/java_home knows is used.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
LOGS="$ROOT/.run"
COMPOSE=(docker compose -f "$ROOT/deployment/docker-compose.yaml")
HEIMDALL_URL="${HEIMDALL_URL:-http://127.0.0.1:1500}"
JAR="$ROOT/launchers/federated-catalog/build/libs/federated-catalog.jar"
PID_FILE="$LOGS/federated-catalog.pid"
mkdir -p "$LOGS"

info() { echo -e "\033[0;36m$*\033[0m"; }
fail() { echo -e "\033[0;31m$*\033[0m" >&2; exit 1; }

# the catalog started by this script: its pid file, or a java running this very jar (an older start)
catalog_pids() {
    { [ -s "$PID_FILE" ] && kill -0 "$(cat "$PID_FILE")" 2>/dev/null && cat "$PID_FILE"; pgrep -f "bin/java -jar $JAR" || true; } | sort -u
}

stop_catalog() {
    local pids; pids=$(catalog_pids)
    [ -n "$pids" ] && kill $pids 2>/dev/null || true
    # wait for the ports to be released, or a new catalog fails to bind
    for _ in $(seq 1 30); do
        [ -z "$(catalog_pids)" ] && { rm -f "$PID_FILE"; return 0; }
        sleep 1
    done
    fail "the running Federated Catalog did not stop"
}

BUILD_GUI=true
for arg in "$@"; do
    case "$arg" in
        --stop) stop_catalog; echo "Federated Catalog stopped"; exit 0 ;;
        --skip-gui) BUILD_GUI=false ;;
        *) echo "Usage: $0 [--skip-gui | --stop]" >&2; exit 2 ;;
    esac
done

# major version of the JDK at $1, 0 when there is none ("1.8" counts as 1)
java_major() { local v; v=$("$1/bin/java" -version 2>&1 | sed -n 's/.*version "\([0-9]*\).*/\1/p' | head -1); echo "${v:-0}"; }
if [ "$(java_major "${JAVA_HOME:-/nonexistent}")" -lt 17 ]; then
    for candidate in $(/usr/libexec/java_home -V 2>&1 | awk '/^ +[0-9]/ {print $NF}') /opt/homebrew/opt/openjdk/libexec/openjdk.jdk/Contents/Home; do
        if [ -x "$candidate/bin/java" ] && [ "$(java_major "$candidate")" -ge 17 ]; then JAVA_HOME="$candidate"; break; fi
    done
fi
[ "$(java_major "${JAVA_HOME:-/nonexistent}")" -ge 17 ] || fail "a JDK >= 17 is needed: set JAVA_HOME"
export JAVA_HOME

if [ -z "${HEIMDALL_WEBHOOK_SECRET:-}" ]; then
    [ -s "$LOGS/webhook-secret" ] || (umask 077 && openssl rand -hex 32 > "$LOGS/webhook-secret")
    HEIMDALL_WEBHOOK_SECRET="$(cat "$LOGS/webhook-secret")"
fi
export HEIMDALL_WEBHOOK_SECRET

"$ROOT/scripts/fc-identity.sh"

if $BUILD_GUI; then
    info "Building the web console"
    (cd "$ROOT/gui" && npm ci --no-audit --no-fund && npm run build) >"$LOGS/gui-build.log" 2>&1 \
        || { tail -30 "$LOGS/gui-build.log" >&2; fail "the console did not build, see $LOGS/gui-build.log"; }
fi
info "Building the Federated Catalog"
(cd "$ROOT" && ./gradlew -q :launchers:federated-catalog:shadowJar)

info "Starting PostgreSQL, Vault and the wallet"
"${COMPOSE[@]}" up -d --wait fc-db fc-vault fc-wallet
"${COMPOSE[@]}" run --rm -q fc-migrations >/dev/null
"${COMPOSE[@]}" run --rm -q fc-vault-seed >/dev/null

stop_catalog
info "Starting the Federated Catalog"
: >"$LOGS/federated-catalog.log"   # so the readiness check below never reads the previous run
EDC_PARTICIPANT_ID="$(cat "$LOGS/identity/did")" \
EDC_FS_CONFIG="$ROOT/deployment/config/federated-catalog.properties" \
    nohup "$JAVA_HOME/bin/java" -jar "$JAR" >"$LOGS/federated-catalog.log" 2>&1 &
echo $! >"$PID_FILE"

ready=false
for _ in $(seq 1 60); do
    if grep -q "Runtime .* ready" "$LOGS/federated-catalog.log" 2>/dev/null; then ready=true; break; fi
    kill -0 "$(cat "$PID_FILE")" 2>/dev/null || { tail -40 "$LOGS/federated-catalog.log" >&2; fail "the Federated Catalog exited"; }
    sleep 1
done
$ready || fail "the Federated Catalog is not ready after 60 s, see $LOGS/federated-catalog.log"

if curl -fs -m 2 -o /dev/null "$HEIMDALL_URL/readiness"; then
    HEIMDALL_URL="$HEIMDALL_URL" "$ROOT/scripts/subscribe-heimdall.sh"
else
    echo "Heimdall does not answer on $HEIMDALL_URL: webhook not subscribed (scripts/subscribe-heimdall.sh later)"
fi

echo -e "\033[0;32mFederated Catalog ready\033[0m"
if curl -fs -m 2 -o /dev/null http://127.0.0.1:8080/index.html; then
    echo "  console      http://127.0.0.1:8080/"
else
    echo "  console      not in this jar (run without --skip-gui)"
fi
echo "  management   http://127.0.0.1:8181/api/management"
echo "  log          $LOGS/federated-catalog.log"
