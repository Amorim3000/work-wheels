#!/usr/bin/env bash
# shellcheck disable=SC1090,SC1091
# Read-only readiness check for a DETI VM self-hosted deployment host (usable offline with disposable fixtures).
# Checks tools, disk space, optional clock sync, env file permissions/isolation (supports non-secret .meta.json peer files),
# broker passwd visibility, optional official `.runner` registration JSON (which does NOT store labels) and optional
# GitHub API runner JSON (from `gh api repos/<owner>/<repo>/actions/runners`) for label checks.
# Usage: vm-readiness.sh <stage|demo> <env-file> [other-env-or-meta] [runner-dotfile] [gh-api-runner-json]
set -uo pipefail
env_name=${1:-}; env_file=${2:-}; other=${3:-}; runner_json=${4:-}; api_runner_json=${5:-}
errs=()
warns=()
fail() { errs+=("$1"); }
warn() { warns+=("$1"); }

[[ $env_name =~ ^(stage|demo)$ ]] || fail "environment must be stage or demo"

docker_bin=${WW_DOCKER:-docker}
for tool in jq curl flock "$docker_bin"; do
  command -v "$tool" >/dev/null 2>&1 || fail "missing required tool: $tool"
done
if command -v "$docker_bin" >/dev/null 2>&1; then
  "$docker_bin" compose version >/dev/null 2>&1 || fail "docker compose v2 unavailable"
fi

avail_kb=$(df -Pk "${WW_STATE_PARENT:-/var/lib}" 2>/dev/null | awk 'NR==2{print $4}')
[ "${avail_kb:-0}" -ge "${WW_MIN_FREE_KB:-5242880}" ] || fail "less than required free disk space under ${WW_STATE_PARENT:-/var/lib}"

if command -v timedatectl >/dev/null 2>&1; then
  sync_state=$(timedatectl show -p NTPSynchronized --value 2>/dev/null || echo unknown)
  [ "$sync_state" = "yes" ] || warn "NTP clock synchronization is not confirmed (NTPSynchronized=$sync_state)"
fi

if [ ! -f "$env_file" ]; then
  fail "env file $env_file does not exist"
else
  mode=$(stat -c '%a' "$env_file")
  [[ $mode =~ ^[46]00$ ]] || fail "env file must be mode 600 or 400 (is $mode)"
  [ "$(stat -c '%u' "$env_file")" = "$(id -u)" ] || fail "env file must be owned by the current user"
  get() { ( set -a; . "$env_file" >/dev/null 2>&1; printf '%s' "${!1:-}" ); }
  fp() {
    local name=$1 val
    val=$(get "$name")
    [ -n "$val" ] && printf '%s:%s' "$name" "$val" | sha256sum | cut -d' ' -f1 || printf ''
  }
  for v in WW_ENVIRONMENT WW_PUBLIC_URL FRONTEND_HOST_PORT DB_PASSWORD AUTHENTIK_SECRET_KEY WW_OIDC_CLIENT_SECRET MQTT_PUB_PASSWORD MQTT_SUB_PASSWORD WW_BROKER_PASSWD_FILE; do
    val=$(get "$v")
    [ -n "$val" ] || fail "$v is empty or missing in env file"
    [[ $val =~ ^(replace-with|REPLACE) ]] && fail "$v still holds a template placeholder"
  done
  [ "$(get WW_ENVIRONMENT)" = "$env_name" ] || fail "WW_ENVIRONMENT is not $env_name"
  [ -f "$(get WW_BROKER_PASSWD_FILE)" ] || fail "broker password file missing or parent dir untraversable (check /etc/work-wheels/$env_name permissions and run broker-auth.sh)"
  pub=$(get WW_PUBLIC_URL)
  [[ $pub =~ ^https://[a-z0-9]([a-z0-9.-]*[a-z0-9])?(:[0-9]+)?$ ]] || fail "WW_PUBLIC_URL must be an https origin without path or credentials"
  [[ $pub =~ \.invalid|example\.|TBD ]] && fail "WW_PUBLIC_URL is a placeholder"
  if [ "$env_name" = "demo" ] && [ "$(get WW_BILLING_STUB)" = "true" ]; then
    fail "WW_BILLING_STUB=true is not permitted on demo"
  fi
  stripe_key=$(get STRIPE_SECRET_KEY)
  if [ -n "$stripe_key" ]; then
    if [[ ! $stripe_key =~ ^sk_test_ ]]; then
      fail "STRIPE_SECRET_KEY must be a test key (sk_test_*)"
    elif [[ $stripe_key =~ (replace-with|REPLACE|placeholder|PLACEHOLDER|example|dummy) ]] || [ "${#stripe_key}" -lt 16 ]; then
      fail "STRIPE_SECRET_KEY holds a placeholder or invalid test key"
    fi
  fi
  if [ "$(get WW_MONITORING_ENABLED)" = "true" ]; then
    for v in GRAFANA_ADMIN_PASSWORD GRAFANA_HOST_PORT WW_ALERTMANAGER_CONFIG; do
      val=$(get "$v")
      [ -n "$val" ] || fail "$v is empty or missing (WW_MONITORING_ENABLED=true)"
    done
    [ -r "$(get WW_ALERTMANAGER_CONFIG)" ] || fail "WW_ALERTMANAGER_CONFIG is missing or unreadable"
  fi
  if [ -n "$other" ]; then
    if [ ! -e "$other" ]; then
      :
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
      if [ "$(get WW_MONITORING_ENABLED)" = "true" ]; then
        ogport=$(jq -r '.GRAFANA_HOST_PORT // ""' "$other")
        [ -z "$ogport" ] || [ "$(get GRAFANA_HOST_PORT)" != "$ogport" ] || fail "GRAFANA_HOST_PORT is shared with the other environment"
      fi
    else
      oget() { ( set -a; . "$other" >/dev/null 2>&1; printf '%s' "${!1:-}" ); }
      for v in FRONTEND_HOST_PORT DB_PASSWORD AUTHENTIK_POSTGRES_PASSWORD MQTT_PUB_PASSWORD MQTT_SUB_PASSWORD WW_OIDC_CLIENT_SECRET WW_BROKER_PASSWD_FILE; do
        [ "$(get "$v")" != "$(oget "$v")" ] || fail "$v is shared with the other environment"
      done
      if [ "$(get WW_MONITORING_ENABLED)" = "true" ] && [ -n "$(oget GRAFANA_HOST_PORT)" ]; then
        [ "$(get GRAFANA_HOST_PORT)" != "$(oget GRAFANA_HOST_PORT)" ] || fail "GRAFANA_HOST_PORT is shared with the other environment"
      fi
    fi
  fi
fi

if [ -n "$runner_json" ]; then
  if [ ! -f "$runner_json" ] || ! jq -e . "$runner_json" >/dev/null 2>&1; then
    fail "runner dotfile $runner_json is missing or invalid JSON"
  else
    jq -e '((.agentName // "") | length > 0) and ((.gitHubUrl // "") | length > 0)' "$runner_json" >/dev/null \
      || fail "runner dotfile $runner_json is missing expected actions/runner fields (agentName, gitHubUrl)"
    echo "NOTE: actions/runner .runner does not store labels; verify [self-hosted, linux, deti-vm, $([ "$env_name" = "demo" ] && echo demo || echo staging)] in GitHub UI or via gh api repos/<owner>/<repo>/actions/runners"
  fi
fi

if [ -n "$api_runner_json" ]; then
  if [ ! -f "$api_runner_json" ] || ! jq -e . "$api_runner_json" >/dev/null 2>&1; then
    fail "GitHub API runner JSON $api_runner_json is missing or invalid JSON"
  else
    runner_env_label="staging"
    [ "$env_name" = "demo" ] && runner_env_label="demo"
    for req in self-hosted linux deti-vm "$runner_env_label"; do
      jq -e --arg r "$req" '
        (if has("runners") then .runners else [.] end)
        | map((.labels // []) | map(if type=="object" then .name else . end))
        | any(index($r) != null)
      ' "$api_runner_json" >/dev/null \
        || fail "GitHub API runner JSON is missing required label: $req"
    done
  fi
fi

for w in "${warns[@]}"; do
  printf 'WARN: %s\n' "$w"
done
if [ ${#errs[@]} -gt 0 ]; then
  printf 'vm-readiness FAILED for %s:\n' "$env_name"
  printf '  - %s\n' "${errs[@]}"
  exit 1
fi
echo "vm-readiness ok for $env_name"
