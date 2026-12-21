#!/usr/bin/env bash
# Validates real `docker compose config` rendering for stage and demo with deploy + monitoring overlays using
# disposable synthetic files (never reads real secrets or touches any live stack).
set -euo pipefail
here=$(cd "$(dirname "$0")/.." && pwd)
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT

touch "$T/stage-passwd" "$T/demo-passwd" "$T/stage-am.yml" "$T/demo-am.yml"
mk_env() {
  local env_name=$1 fport=$2 gport=$3 suf=$4 file=$5
  cat > "$file" <<ENVEOF
WW_ENVIRONMENT=$env_name
WW_PUBLIC_URL=https://${env_name}.work-wheels.test
FRONTEND_HOST_PORT=$fport
GRAFANA_HOST_PORT=$gport
AUTHENTIK_SECRET_KEY=ak-secret-$suf
AUTHENTIK_POSTGRES_PASSWORD=ak-db-$suf
AUTHENTIK_BOOTSTRAP_PASSWORD_HASH=ak-hash-$suf
WW_BACKEND_AK_TOKEN=ak-tok-$suf
WW_OIDC_CLIENT_SECRET=oidc-$suf
DB_PASSWORD=db-$suf
MQTT_PUB_PASSWORD=mqtt-pub-$suf
MQTT_SUB_PASSWORD=mqtt-sub-$suf
WW_BROKER_PASSWD_FILE=$T/${env_name}-passwd
WW_MONITORING_ENABLED=true
GRAFANA_ADMIN_PASSWORD=grafana-$suf
WW_ALERTMANAGER_CONFIG=$T/${env_name}-am.yml
WW_SYNTHETIC_DATA_ENABLED=true
WW_DEMO_DATA=demo
WW_SEED_ENABLED=true
SIM_FLEET_COUNT=100
SIM_SEED=77
WW_BILLING_STUB=false
STRIPE_SECRET_KEY=sk_test_disposable_$suf
STRIPE_BASE_URL=https://api.stripe.com
ENVEOF
  chmod 600 "$file"
}

mk_env stage 3101 3201 s1 "$T/stage.env"
mk_env demo 3102 3202 d1 "$T/demo.env"

D_B="sha256:$(printf '1%.0s' {1..64})"
D_F="sha256:$(printf '2%.0s' {1..64})"
D_S="sha256:$(printf '3%.0s' {1..64})"

render_check() {
  local env_name=$1 env_file=$2 expected_fport=$3 expected_gport=$4
  local model
  model=$(WW_BACKEND_IMAGE="ghcr.io/amorim3000/work-wheels-backend@$D_B" \
    WW_FRONTEND_IMAGE="ghcr.io/amorim3000/work-wheels-frontend@$D_F" \
    WW_SIMULATOR_IMAGE="ghcr.io/amorim3000/work-wheels-simulator@$D_S" \
    WW_RELEASE="0123456789ab" \
    docker compose -p "work-wheels-$env_name" \
      -f "$here/../compose.yml" -f "$here/../compose.deploy.yml" -f "$here/../compose.monitoring.yml" \
      --env-file "$env_file" config --format json)
  python3 - "$env_name" "$expected_fport" "$expected_gport" "$D_B" "$D_F" "$D_S" "$model" <<'PY'
import json, sys

env_name, fport, gport, db, df, ds, raw = sys.argv[1:]
m = json.loads(raw)
svcs = m["services"]

# Images pinned by digest, no build sections on app services
for name, digest in [("backend", db), ("frontend", df), ("simulator", ds)]:
    svc = svcs[name]
    assert digest in svc["image"], f"{name} missing digest"
    assert not svc.get("build"), f"{name} must not have build section"

# Only frontend and grafana published, both bound to 127.0.0.1
for name, svc in svcs.items():
    ports = svc.get("ports") or []
    if name == "frontend":
        assert len(ports) == 1 and ports[0]["host_ip"] == "127.0.0.1" and str(ports[0]["published"]) == fport
    elif name == "grafana":
        assert len(ports) == 1 and ports[0]["host_ip"] == "127.0.0.1" and str(ports[0]["published"]) == gport
    else:
        assert not ports, f"private service {name} must not publish ports: {ports}"

# Management port private, Prometheus URL wired, MQTT client id scoped per environment
be_env = svcs["backend"]["environment"]
assert be_env["MANAGEMENT_SERVER_PORT"] == "8081"
assert be_env["WORK_WHEELS_REPORTING_PROMETHEUS_BASE_URL"] == "http://prometheus:9090"
assert be_env["MQTT_CLIENT_ID"] == f"ww-{env_name}-backend"
assert be_env["WW_ENVIRONMENT"] == env_name
assert "prometheus" in be_env["MANAGEMENT_ENDPOINTS_WEB_EXPOSURE_INCLUDE"]
# Stripe billing configuration forwarded explicitly from deploy env to backend
assert be_env["STRIPE_SECRET_KEY"].startswith("sk_test_disposable_")
assert be_env["STRIPE_BASE_URL"] == "https://api.stripe.com"
assert be_env["WW_BILLING_STUB"] == "false"

# Distinct volumes/project
assert m["name"] == f"work-wheels-{env_name}"
print(f"compose-render ok: {env_name}")
PY
}

render_check stage "$T/stage.env" 3101 3201
render_check demo "$T/demo.env" 3102 3202
