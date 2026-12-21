#!/usr/bin/env bash
# Development session: Heimdall and the two ds-protocol agents (scripts/dev-stack.sh), the Federated Catalog on the
# host (scripts/run.sh, without rebuilding the console) and the console's Vite server with hot reload, in the
# foreground. Ctrl-C stops Vite and the FC; Heimdall, the agents and the containers stay up
# (scripts/dev-stack.sh --stop stops the binaries).
#
#   scripts/run-dev.sh              everything
#   scripts/run-dev.sh --no-stack   Heimdall and the agents are already running
#
# VITE_PORT (default 5180); HEIMDALL_DIR, DS_PROTOCOL_DIR and HEIMDALL_CONFIG as in scripts/dev-stack.sh.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
VITE_PORT="${VITE_PORT:-5180}"

STACK=true
for arg in "$@"; do
    case "$arg" in
        --no-stack) STACK=false ;;
        *) echo "Usage: $0 [--no-stack]" >&2; exit 2 ;;
    esac
done

VITE_PID=
cleanup() {
    trap - EXIT INT TERM
    [ -n "$VITE_PID" ] && kill "$VITE_PID" 2>/dev/null || true
    echo -e "\n\033[0;33mStopping the Federated Catalog\033[0m"
    "$ROOT/scripts/run.sh" --stop >/dev/null || true
}

if $STACK; then
    echo -e "\033[0;36mStarting Heimdall and the ds-protocol agents\033[0m"
    "$ROOT/scripts/dev-stack.sh"
fi

"$ROOT/scripts/run.sh" --skip-gui
trap cleanup EXIT INT TERM

# a Vite left over from an earlier session holds the port
pid=$(lsof -tiTCP:"$VITE_PORT" -sTCP:LISTEN 2>/dev/null || true)
[ -n "$pid" ] && kill $pid 2>/dev/null || true

echo -e "\033[0;36mStarting the console in dev mode on http://127.0.0.1:$VITE_PORT/ (Ctrl-C to stop)\033[0m"
cd "$ROOT/gui"
[ -d node_modules ] || npm ci --no-audit --no-fund --loglevel=error
# in the background, so Ctrl-C or a TERM reaches the trap while Vite runs
./node_modules/.bin/vite --host 127.0.0.1 --port "$VITE_PORT" --strictPort &
VITE_PID=$!
wait "$VITE_PID"
