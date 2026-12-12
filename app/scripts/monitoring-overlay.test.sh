#!/usr/bin/env bash
# WW-117: with compose.yml + compose.monitoring.yml alone, Prometheus must have something to scrape
# (the backend serves /actuator/prometheus on the port prometheus.yml targets) and that port must
# never be published. Renders the Compose model only; starts nothing.
set -euo pipefail
cd "$(dirname "$0")/.."

# Placeholder values for whatever the two files require; no real secret is read.
placeholders=$(grep -ohE '\$\{[A-Z_]+:\?' compose.yml compose.monitoring.yml | tr -d '${:?' | sort -u | sed 's/$/=1/')
model=$(env $placeholders WW_ALERTMANAGER_CONFIG=/dev/null docker compose --env-file /dev/null \
  -f compose.yml -f compose.monitoring.yml --profile app config --format json)

port=$(grep -oE 'backend:[0-9]+' monitoring/prometheus.yml | head -1 | cut -d: -f2)

python3 - "$port" "$model" <<'PY'
import json, sys
port, model = sys.argv[1], json.loads(sys.argv[2])
backend = model["services"]["backend"]
env = backend["environment"]
assert env.get("MANAGEMENT_SERVER_PORT") == port, f"Prometheus scrapes backend:{port}, the backend does not listen there"
assert "prometheus" in env.get("MANAGEMENT_ENDPOINTS_WEB_EXPOSURE_INCLUDE", ""), "the prometheus endpoint is not exposed"
published = {str(p.get("target")) for p in backend.get("ports", [])}
assert port not in published, f"the management port {port} is published"
assert not model["services"]["prometheus"].get("ports"), "Prometheus is published"
PY
echo "monitoring overlay: ok"
