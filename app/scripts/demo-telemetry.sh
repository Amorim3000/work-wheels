#!/usr/bin/env bash
# End-to-end telemetry demo against a running compose stack (WW-59). Needs the integrated tree (fleet module + V1).
#   cd app && cp .env.example .env   # fill the secrets, see .env.example
#   docker compose up -d --build db broker authentik-db authentik-server authentik-worker simulator backend
#   WW_COMPOSE_PROJECT=<project> scripts/demo-telemetry.sh
# Demo faults: set SIM_FAULT_AT=3 in .env and recreate the simulator; the script then shows MAINTENANCE.
set -euo pipefail
cd "$(dirname "$0")/.."
set -a; . ./.env; set +a
PROJECT_ARGS=(); [[ -n "${WW_COMPOSE_PROJECT:-}" ]] && PROJECT_ARGS=(-p "$WW_COMPOSE_PROJECT")
compose() { docker compose "${PROJECT_ARGS[@]}" -f compose.yml "$@"; }
API="http://localhost:${BACKEND_HOST_PORT:-8080}"
# Tokens are minted through the public same-origin URL: its host is the canonical OIDC issuer (ADR 0010).
PUBLIC="http://localhost:${FRONTEND_HOST_PORT:-3000}"
VEHICLE="${DEMO_VEHICLE:-bike-001}"

echo "== waiting for backend"
for _ in $(seq 1 60); do curl -fsS "$API/api/v1/status" >/dev/null 2>&1 && break; sleep 3; done
curl -fsS "$API/actuator/health" | python3 -m json.tool || true   # aggregate status; goes DOWN while the MQTT broker is unreachable

echo "== real Authentik token for ines.duarte (fleet manager)"
TOKEN=$(WW_PUBLIC_URL="$PUBLIC" python3 scripts/authentik_token.py --user ines.duarte)
auth=(-H "Authorization: Bearer $TOKEN")

echo "== registering $VEHICLE (201 created, 409 already registered)"
curl -sS -o /dev/null -w '%{http_code}\n' "${auth[@]}" -H 'Content-Type: application/json' \
  -d "{\"identifier\":\"$VEHICLE\",\"type\":\"ELECTRIC_BIKE\",\"attributes\":{\"model\":\"Demo-E1\"}}" "$API/api/v1/vehicles"

echo "== waiting for simulator messages to be applied"
for _ in $(seq 1 30); do
  rows=$(compose exec -T db psql -U workwheels -d workwheels -Atc \
    "SELECT count(*) FROM vehicle_telemetry_state s JOIN vehicle v ON v.id = s.vehicle_id WHERE v.identifier = '$VEHICLE'")
  [[ "$rows" == "1" ]] && break; sleep 2
done

echo "== latest telemetry row"
compose exec -T db psql -U workwheels -d workwheels -c \
  "SELECT v.identifier, s.battery_percent, s.hub_id, s.locked, s.fault_codes, s.observed_at, s.received_at FROM vehicle_telemetry_state s JOIN vehicle v ON v.id = s.vehicle_id WHERE v.identifier = '$VEHICLE'"
echo "== vehicle as seen through the fleet API (state shows MAINTENANCE once a fault was applied)"
curl -sS "${auth[@]}" "$API/api/v1/vehicles" | python3 -c "import json,sys; print([v for v in json.load(sys.stdin) if v['identifier']=='$VEHICLE'])"
echo "== backend log lines"
compose logs --no-color --tail 200 backend | grep -E "Telemetry|telemetry|MQTT|maintenance" | tail -15
echo "== counters (authenticated): $API/actuator/metrics/telemetry.messages?tag=result:applied"
curl -sS "${auth[@]}" "$API/actuator/metrics/telemetry.messages?tag=result:applied"; echo
