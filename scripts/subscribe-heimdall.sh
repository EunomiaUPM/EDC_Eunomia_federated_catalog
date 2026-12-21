#!/usr/bin/env bash
# Subscribes the Federated Catalog webhook to the Heimdall topics it handles. Idempotent: an existing subscription
# with the same callback and pattern is left as it is.
#   HEIMDALL_WEBHOOK_SECRET=... scripts/subscribe-heimdall.sh
# HEIMDALL_URL (default http://127.0.0.1:1500), CATALOG_WEBHOOK_URL (default the catalog on the host) and
# HEIMDALL_TOKEN (a management token, when Heimdall runs behind OAuth) can be overridden.
set -euo pipefail

HEIMDALL_URL="${HEIMDALL_URL:-http://127.0.0.1:1500}"
CATALOG_WEBHOOK_URL="${CATALOG_WEBHOOK_URL:-http://127.0.0.1:8383/webhook/participants/events}"
: "${HEIMDALL_WEBHOOK_SECRET:?set HEIMDALL_WEBHOOK_SECRET}"
SUBSCRIPTIONS="$HEIMDALL_URL/api/v1/events/subscriptions"
AUTH=()
[ -n "${HEIMDALL_TOKEN:-}" ] && AUTH=(-H "Authorization: Bearer $HEIMDALL_TOKEN")

existing=$(curl -fsS "${AUTH[@]+"${AUTH[@]}"}" "$SUBSCRIPTIONS?limit=100")

for pattern in "participants:*" "heimdall:vc_status:*"; do
    if jq -e --arg cb "$CATALOG_WEBHOOK_URL" --arg p "$pattern" \
        '[.items[]? | select(.callback_address == $cb and .topic_pattern == $p)] | length > 0' <<<"$existing" >/dev/null; then
        echo "already subscribed: $pattern"
        continue
    fi
    body=$(jq -n --arg cb "$CATALOG_WEBHOOK_URL" --arg p "$pattern" --arg s "$HEIMDALL_WEBHOOK_SECRET" \
        '{callback_address: $cb, topic_pattern: $p, secret: $s, delivery_format: "envelope", retry_limit: 10}')
    curl -fsS "${AUTH[@]+"${AUTH[@]}"}" -X POST "$SUBSCRIPTIONS" -H "Content-Type: application/json" -d "$body" \
        | jq -c '{id, topic_pattern, callback_address, active}'
done
