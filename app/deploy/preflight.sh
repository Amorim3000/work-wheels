#!/usr/bin/env bash
# shellcheck disable=SC1090,SC1091
# Checks everything that can be checked before a deployment touches a running environment. Any failure exits non-zero with
# one line per problem and nothing has been changed. Secret values are never printed (only variable names).
# Supports comparing against either a readable peer .env file or a non-secret peer .meta.json (created by export-env-meta.sh)
# so separate Unix users (ww-stage / ww-demo) can verify isolation without sharing 0600 secrets.
# Usage: preflight.sh <stage|demo> <env-file> <release-manifest.json> <https-url> [other-env-or-meta]
set -uo pipefail
here=$(cd "$(dirname "$0")" && pwd)
env_name=${1:-}; env_file=${2:-}; manifest=${3:-}; url=${4:-}; other=${5:-}
errs=()
fail() { errs+=("$1"); }
[[ $env_name =~ ^(stage|demo)$ ]] || fail "environment must be stage or demo"
[[ $url =~ ^https://[a-z0-9]([a-z0-9.-]*[a-z0-9])?(:[0-9]+)?$ ]] || fail "URL must be an https origin without path, credentials or trailing slash (got an invalid or empty value)"
[[ $url =~ \.invalid|example\.|TBD ]] && fail "URL is a placeholder, not a provisioned host"
digest_ok=$("$here/validate-manifest.sh" "$manifest" 2>&1 >/dev/null) || fail "$digest_ok"
monitoring_enabled=false
if [ ! -f "$env_file" ]; then fail "env file $env_file does not exist"; else
  mode=$(stat -c '%a' "$env_file"); [[ $mode =~ ^[46]00$ ]] || fail "env file must be mode 600 or 400 (is $mode)"
  [ "$(stat -c '%u' "$env_file")" = "$(id -u)" ] || fail "env file must be owned by the deploying user"
  get() { ( set -a; . "$env_file" >/dev/null 2>&1; printf '%s' "${!1:-}" ); }
  fp() {
    local name=$1 val
    val=$(get "$name")
    [ -n "$val" ] && printf '%s:%s' "$name" "$val" | sha256sum | cut -d' ' -f1 || printf ''
  }
  for v in AUTHENTIK_SECRET_KEY AUTHENTIK_POSTGRES_PASSWORD AUTHENTIK_BOOTSTRAP_PASSWORD_HASH WW_BACKEND_AK_TOKEN WW_OIDC_CLIENT_SECRET \
           DB_PASSWORD MQTT_PUB_PASSWORD MQTT_SUB_PASSWORD WW_BROKER_PASSWD_FILE FRONTEND_HOST_PORT WW_PUBLIC_URL WW_ENVIRONMENT; do
    val=$(get "$v"); [ -n "$val" ] || fail "$v is empty or missing in the env file"
    [[ $val =~ ^(replace-with|REPLACE) ]] && fail "$v still holds the template placeholder"
  done
  [ "$(get WW_ENVIRONMENT)" = "$env_name" ] || fail "WW_ENVIRONMENT in the env file is not $env_name"
  [ "$(get WW_PUBLIC_URL)" = "$url" ] || fail "WW_PUBLIC_URL in the env file differs from the URL being deployed"
  [ "$(get MQTT_PUB_PASSWORD)" != "$(get MQTT_SUB_PASSWORD)" ] || fail "MQTT publisher and subscriber share a password"
  [ -f "$(get WW_BROKER_PASSWD_FILE)" ] || fail "broker password file missing (run app/deploy/broker-auth.sh)"

  billing_stub=$(get WW_BILLING_STUB)
  if [ "$env_name" = "demo" ] && [ "$billing_stub" = "true" ]; then
    fail "WW_BILLING_STUB=true is not permitted on demo"
  fi
  stripe_key=$(get STRIPE_SECRET_KEY)
  if [ -n "$stripe_key" ]; then
    if [[ ! $stripe_key =~ ^sk_test_ ]]; then
      fail "STRIPE_SECRET_KEY must be a Stripe test key (sk_test_*), never a live key"
    elif [[ $stripe_key =~ (replace-with|REPLACE|placeholder|PLACEHOLDER|example|dummy) ]] || [ "${#stripe_key}" -lt 16 ]; then
      fail "STRIPE_SECRET_KEY holds a placeholder or invalid test key"
    fi
  fi

  if [ "$(get WW_MONITORING_ENABLED)" = "true" ]; then
    monitoring_enabled=true
    for v in GRAFANA_ADMIN_PASSWORD GRAFANA_HOST_PORT WW_ALERTMANAGER_CONFIG; do
      val=$(get "$v"); [ -n "$val" ] || fail "$v is empty or missing (required when WW_MONITORING_ENABLED=true)"
      [[ $val =~ ^(replace-with|REPLACE) ]] && fail "$v still holds the template placeholder"
    done
    am_cfg=$(get WW_ALERTMANAGER_CONFIG)
    [ -r "$am_cfg" ] || fail "WW_ALERTMANAGER_CONFIG file is missing or unreadable (run app/deploy/render-alertmanager.sh)"
  fi

  # Isolation: fail closed if a peer file was passed and cannot be read.
  if [ -n "$other" ]; then
    if [ ! -e "$other" ]; then
      : # Peer environment not provisioned yet (valid first single-environment install)
    elif [ ! -r "$other" ]; then
      fail "peer isolation file $other exists but is unreadable (export non-secret metadata with export-env-meta.sh)"
    elif [[ $other == *.json ]]; then
      jq -e '.schema_version == 1' "$other" >/dev/null 2>&1 || fail "peer metadata file $other is invalid JSON or wrong schema"
      for v in FRONTEND_HOST_PORT WW_BROKER_PASSWD_FILE; do
        oval=$(jq -r --arg k "$v" '.[$k] // ""' "$other")
        [ -z "$oval" ] || [ "$(get "$v")" != "$oval" ] || fail "$v is shared with the other environment"
      done
      for v in DB_PASSWORD AUTHENTIK_POSTGRES_PASSWORD MQTT_PUB_PASSWORD MQTT_SUB_PASSWORD WW_OIDC_CLIENT_SECRET; do
        ofp=$(jq -r --arg k "$v" '.secret_fingerprints[$k] // ""' "$other")
        [ -z "$ofp" ] || [ "$(fp "$v")" != "$ofp" ] || fail "$v is shared with the other environment"
      done
      if [ "$monitoring_enabled" = "true" ]; then
        ogport=$(jq -r '.GRAFANA_HOST_PORT // ""' "$other")
        [ -z "$ogport" ] || [ "$(get GRAFANA_HOST_PORT)" != "$ogport" ] || fail "GRAFANA_HOST_PORT is shared with the other environment"
      fi
    else
      oget() { ( set -a; . "$other" >/dev/null 2>&1; printf '%s' "${!1:-}" ); }
      for v in FRONTEND_HOST_PORT DB_PASSWORD AUTHENTIK_POSTGRES_PASSWORD MQTT_PUB_PASSWORD MQTT_SUB_PASSWORD WW_OIDC_CLIENT_SECRET WW_BROKER_PASSWD_FILE; do
        [ "$(get "$v")" != "$(oget "$v")" ] || fail "$v is shared with the other environment"
      done
      if [ "$monitoring_enabled" = "true" ] && [ -n "$(oget GRAFANA_HOST_PORT)" ]; then
        [ "$(get GRAFANA_HOST_PORT)" != "$(oget GRAFANA_HOST_PORT)" ] || fail "GRAFANA_HOST_PORT is shared with the other environment"
      fi
    fi
  fi
fi
avail_kb=$(df -Pk "${WW_STATE_PARENT:-/var/lib}" 2>/dev/null | awk 'NR==2{print $4}')
[ "${avail_kb:-0}" -ge "${WW_MIN_FREE_KB:-5242880}" ] || fail "less than 5 GiB free for images and backups"
if [ ${#errs[@]} -eq 0 ] && command -v "${WW_DOCKER:-docker}" >/dev/null; then
  WW_BACKEND_IMAGE="$(jq -r '.images.backend.image + "@" + .images.backend.digest' "$manifest")"
  WW_FRONTEND_IMAGE="$(jq -r '.images.frontend.image + "@" + .images.frontend.digest' "$manifest")"
  WW_SIMULATOR_IMAGE="$(jq -r '.images.simulator.image + "@" + .images.simulator.digest' "$manifest")"
  export WW_BACKEND_IMAGE WW_FRONTEND_IMAGE WW_SIMULATOR_IMAGE
  set -a; . "$env_file"; set +a
  compose_files=(-f "$here/../compose.yml" -f "$here/../compose.deploy.yml")
  if [ "$monitoring_enabled" = "true" ]; then
    compose_files+=(-f "$here/../compose.monitoring.yml")
  fi
  "${WW_DOCKER:-docker}" compose -p "work-wheels-$env_name" "${compose_files[@]}" config -q 2>/dev/null \
    || fail "docker compose config does not render with this env file and manifest"
fi
if [ ${#errs[@]} -gt 0 ]; then printf 'preflight FAILED (nothing was changed):\n'; printf '  - %s\n' "${errs[@]}"; exit 1; fi
echo "preflight ok for $env_name"
