#!/usr/bin/env bash
# Seeds the running instance with varied simulated operations so the dashboard
# has realistic data to display. Simulation only: no real money moves.
#
# Usage: ./scripts/seed-demo.sh [base-url]
set -euo pipefail

BASE="${1:-http://localhost:8080}"
ENDPOINT="$BASE/api/v1/payment-operations"

create() {
  local key="$1" scenario="${2:-}" amount="${3:-1000}"
  local headers=(-H "Content-Type: application/json" -H "Idempotency-Key: $key")
  if [[ -n "$scenario" ]]; then
    headers+=(-H "X-Simulation-Scenario: $scenario")
  fi
  local code
  code=$(curl -sS -o /dev/null -w '%{http_code}' -X POST "$ENDPOINT" \
    "${headers[@]}" \
    -d "{\"amount\":$amount,\"currency\":\"USD\",\"protocol\":\"simulated\"}")
  printf '  %-32s %-24s %s\n' "$key" "${scenario:-SUCCESS}" "$code"
}

stamp="$(date +%s)"

echo "Seeding approvals..."
for i in $(seq 1 28); do
  create "demo-success-$stamp-$i" "" $((500 + RANDOM % 9500))
done

echo "Seeding deterministic declines..."
for i in $(seq 1 8); do
  create "demo-decline-$stamp-$i" "DECLINE" $((500 + RANDOM % 9500))
done

echo "Seeding ambiguous outcomes..."
for i in $(seq 1 4); do
  create "demo-ambiguous-$stamp-$i" "AMBIGUOUS_OUTCOME" $((500 + RANDOM % 9500))
done

echo "Seeding unreadable provider errors..."
for i in $(seq 1 3); do
  create "demo-error-$stamp-$i" "PROVIDER_ERROR" $((500 + RANDOM % 9500))
done

echo "Seeding retryable failures..."
for i in $(seq 1 4); do
  create "demo-transient-$stamp-$i" "TRANSIENT_PRE_SEND" $((500 + RANDOM % 9500))
done
for i in $(seq 1 2); do
  create "demo-ratelimit-$stamp-$i" "RATE_LIMITED" $((500 + RANDOM % 9500))
done

echo "Done. Open $BASE/dashboard/index.html"
