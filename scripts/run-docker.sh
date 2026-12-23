#!/usr/bin/env bash
# Runs the Federated Catalog in Docker, with its services, against a dataspace on this host.
#
#   scripts/run-docker.sh          builds the image and starts everything
#   scripts/run-docker.sh --stop   stops the catalog (PostgreSQL, Vault and the wallet stay up)
#
# FC_HOST_PORTS   ports of the host that the authority and the agents announce at http://127.0.0.1
#                 (default "1500 1100 1200")
# FC_GUI_ENABLED  serve the console on :8080 (default true here: the port is published on 127.0.0.1 only)
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
COMPOSE=(docker compose -f "$ROOT/deployment/docker-compose.yaml" --profile catalog)
export FC_GUI_ENABLED="${FC_GUI_ENABLED:-true}"

case "${1:-}" in
    "") ;;
    --stop) "${COMPOSE[@]}" rm -sf fc-loopback federated-catalog; exit 0 ;;
    *) echo "Usage: $0 [--stop]" >&2; exit 2 ;;
esac

"$ROOT/scripts/fc-identity.sh"
FC_PARTICIPANT_ID="$(cat "$ROOT/.run/identity/did")"
export FC_PARTICIPANT_ID

"${COMPOSE[@]}" up -d --build federated-catalog fc-loopback

for _ in $(seq 1 90); do
    log=$(docker logs federated-catalog 2>&1)
    if grep -q "Bootstrap gave up" <<<"$log"; then echo "onboarding failed: docker logs federated-catalog" >&2; exit 1; fi
    if grep -q "Runtime .* ready" <<<"$log" && grep -q "Wallet identity .* ready, onboarded with" <<<"$log"; then
        echo "Federated Catalog ready: gate http://127.0.0.1:8383, console http://127.0.0.1:8080/console/"
        exit 0
    fi
    sleep 2
done
echo "timed out: docker logs federated-catalog" >&2
exit 1
