#!/usr/bin/env bash
# Heimdall (:1500) and two ds-protocol agents, provider (:1200) and consumer (:1100), from their repositories,
# the way their run-dev scripts do it but without the Vite servers or cargo watch.
#
#   scripts/dev-stack.sh          infrastructure in Docker, then setup + start of the three binaries
#   scripts/dev-stack.sh --stop   stops the three binaries (the containers stay up)
#
# HEIMDALL_DIR and DS_PROTOCOL_DIR point at the checkouts; HEIMDALL_CONFIG chooses the authority config.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
HEIMDALL_DIR="${HEIMDALL_DIR:-$HOME/Desktop/heimdall}"
DS_PROTOCOL_DIR="${DS_PROTOCOL_DIR:-$HOME/Desktop/ds-protocol}"
HEIMDALL_CONFIG="${HEIMDALL_CONFIG:-./static/config/dev/eco_authority.yaml}"
LOGS="$ROOT/.run"
mkdir -p "$LOGS"

stop() {
    pkill -f "target/debug/heimdall start" 2>/dev/null || true
    pkill -f "target/debug/monolith start" 2>/dev/null || true
    sleep 2
}

wait_http() {
    local name=$1 url=$2
    for _ in $(seq 1 90); do
        curl -fs -m 2 -o /dev/null "$url" && { echo "$name up"; return 0; }
        sleep 2
    done
    echo "$name did not answer on $url, see $LOGS/$name.log" >&2
    exit 1
}

if [ "${1:-}" = "--stop" ]; then
    stop
    exit 0
fi

echo "Building heimdall and monolith (incremental)"
(cd "$HEIMDALL_DIR" && cargo build -q)
(cd "$DS_PROTOCOL_DIR" && cargo build -q -p monolith)

docker compose -f "$HEIMDALL_DIR/deployment/docker-compose.dev.yaml" up -d --wait
export DS_PROTOCOL_DIR
# the wallets get a writable copy of the agent key (see deployment/dev-overrides/fafnir-agent-key.yaml)
export AGENT_KEYS_DIR="$LOGS/agent-keys"
for agent in provider consumer; do
    mkdir -p "$AGENT_KEYS_DIR/$agent"
    cp "$DS_PROTOCOL_DIR/static/vault/$agent/secrets/private_key.json.example" "$AGENT_KEYS_DIR/$agent/"
    AGENT=$agent docker compose -f "$DS_PROTOCOL_DIR/deployment/dev/docker-compose.mini.dev.$agent.yaml" \
        -f "$ROOT/deployment/dev-overrides/fafnir-agent-key.yaml" up -d --wait
done

stop

(
    cd "$HEIMDALL_DIR"
    export VAULT_PATH="./vault/secrets" VAULT_APP_DB="db.json.example" VAULT_APP_WALLET="wallet.json.example" \
        VAULT_APP_PRIV_KEY="private_key.json.example" VAULT_APP_PUB_PKEY="public_key.json.example" \
        VAULT_APP_CERT="cert.json.example" RUST_BACKTRACE=1
    target/debug/heimdall setup -e "$HEIMDALL_CONFIG" >"$LOGS/heimdall-setup.log" 2>&1
    nohup target/debug/heimdall start -e "$HEIMDALL_CONFIG" >"$LOGS/heimdall.log" 2>&1 &
)

for agent in provider consumer; do
    (
        cd "$DS_PROTOCOL_DIR/crates/monolith"
        export VAULT_PATH="./../../static/vault/$agent/secrets" VAULT_APP_DB="db.json.example" \
            VAULT_APP_WALLET="wallet.json.example" VAULT_APP_PRIV_KEY="private_key.json.example" \
            VAULT_APP_PUB_PKEY="public_key.json.example" VAULT_APP_CERT="cert.json.example" RUST_BACKTRACE=1
        config="../../static/environment/config/dev/dev.$agent.yaml"
        ../../target/debug/monolith setup -e "$config" >"$LOGS/$agent-setup.log" 2>&1
        nohup ../../target/debug/monolith start -e "$config" >"$LOGS/$agent.log" 2>&1 &
    )
done

wait_http heimdall http://127.0.0.1:1500/readiness
wait_http provider http://127.0.0.1:1200/.well-known/dspace-version
wait_http consumer http://127.0.0.1:1100/.well-known/dspace-version
echo "Logs in $LOGS"
