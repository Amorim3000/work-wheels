#!/usr/bin/env bash
# shellcheck disable=SC1090,SC1091
# Exports non-secret isolation metadata and SHA-256 secret fingerprints for cross-runner isolation checks
# between separate Unix users (ww-stage / ww-demo) WITHOUT sharing plaintext secrets or opening 0600 env files.
# Usage: export-env-meta.sh <env-file> <out-meta.json>
set -euo pipefail
env_file=${1:?env file}
out=${2:?output meta json}
[ -f "$env_file" ] || { echo "env file not found: $env_file" >&2; exit 1; }
[ -r "$env_file" ] || { echo "env file unreadable: $env_file" >&2; exit 1; }

get() { ( set -a; . "$env_file" >/dev/null 2>&1; printf '%s' "${!1:-}" ); }
fp() {
  local name=$1 val
  val=$(get "$name")
  if [ -z "$val" ]; then
    printf ''
  else
    printf '%s:%s' "$name" "$val" | sha256sum | cut -d' ' -f1
  fi
}

mkdir -p "$(dirname "$out")"
tmp=$(mktemp "$(dirname "$out")/.meta.XXXXXX")
trap 'rm -f "$tmp"' EXIT

jq -n \
  --arg env "$(get WW_ENVIRONMENT)" \
  --arg url "$(get WW_PUBLIC_URL)" \
  --arg fport "$(get FRONTEND_HOST_PORT)" \
  --arg gport "$(get GRAFANA_HOST_PORT)" \
  --arg bfile "$(get WW_BROKER_PASSWD_FILE)" \
  --arg fp_db "$(fp DB_PASSWORD)" \
  --arg fp_ak_db "$(fp AUTHENTIK_POSTGRES_PASSWORD)" \
  --arg fp_pub "$(fp MQTT_PUB_PASSWORD)" \
  --arg fp_sub "$(fp MQTT_SUB_PASSWORD)" \
  --arg fp_oidc "$(fp WW_OIDC_CLIENT_SECRET)" \
  '{
    schema_version: 1,
    WW_ENVIRONMENT: $env,
    WW_PUBLIC_URL: $url,
    FRONTEND_HOST_PORT: $fport,
    GRAFANA_HOST_PORT: $gport,
    WW_BROKER_PASSWD_FILE: $bfile,
    secret_fingerprints: {
      DB_PASSWORD: $fp_db,
      AUTHENTIK_POSTGRES_PASSWORD: $fp_ak_db,
      MQTT_PUB_PASSWORD: $fp_pub,
      MQTT_SUB_PASSWORD: $fp_sub,
      WW_OIDC_CLIENT_SECRET: $fp_oidc
    }
  }' > "$tmp"
chmod 0640 "$tmp"
mv -f "$tmp" "$out"
echo "wrote non-secret metadata: $out"
