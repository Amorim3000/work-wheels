#!/usr/bin/env bash
# shellcheck disable=SC1090,SC1091
# Checks everything that can be checked before a deployment touches a running environment. Any failure exits non-zero with
# one line per problem and nothing has been changed. Secret values are never printed (only variable names).
# Usage: preflight.sh <stage|demo> <env-file> <release-manifest.json> <https-url> [other-env-file]
set -uo pipefail
here=$(cd "$(dirname "$0")" && pwd)
env_name=${1:-}; env_file=${2:-}; manifest=${3:-}; url=${4:-}; other=${5:-}
errs=()
fail() { errs+=("$1"); }
[[ $env_name =~ ^(stage|demo)$ ]] || fail "environment must be stage or demo"
[[ $url =~ ^https://[a-z0-9]([a-z0-9.-]*[a-z0-9])?(:[0-9]+)?$ ]] || fail "URL must be an https origin without path (got an invalid or empty value)"
[[ $url =~ \.invalid|example\.|TBD ]] && fail "URL is a placeholder, not a provisioned host"
digest_ok=$("$here/validate-manifest.sh" "$manifest" 2>&1 >/dev/null) || fail "$digest_ok"
if [ ! -f "$env_file" ]; then fail "env file $env_file does not exist"; else
  mode=$(stat -c '%a' "$env_file"); [[ $mode =~ ^[46]00$ ]] || fail "env file must be mode 600 or 400 (is $mode)"
  [ "$(stat -c '%u' "$env_file")" = "$(id -u)" ] || fail "env file must be owned by the deploying user"
  get() { ( set -a; . "$env_file" >/dev/null 2>&1; printf '%s' "${!1:-}" ); }
  for v in AUTHENTIK_SECRET_KEY AUTHENTIK_POSTGRES_PASSWORD AUTHENTIK_BOOTSTRAP_PASSWORD_HASH WW_BACKEND_AK_TOKEN WW_OIDC_CLIENT_SECRET \
           DB_PASSWORD MQTT_PUB_PASSWORD MQTT_SUB_PASSWORD WW_BROKER_PASSWD_FILE FRONTEND_HOST_PORT WW_PUBLIC_URL WW_ENVIRONMENT; do
    val=$(get "$v"); [ -n "$val" ] || fail "$v is empty or missing in the env file"
    [[ $val =~ ^(replace-with|REPLACE) ]] && fail "$v still holds the template placeholder"
  done
  [ "$(get WW_ENVIRONMENT)" = "$env_name" ] || fail "WW_ENVIRONMENT in the env file is not $env_name"
  [ "$(get WW_PUBLIC_URL)" = "$url" ] || fail "WW_PUBLIC_URL in the env file differs from the URL being deployed"
  [ "$(get MQTT_PUB_PASSWORD)" != "$(get MQTT_SUB_PASSWORD)" ] || fail "MQTT publisher and subscriber share a password"
  [ -f "$(get WW_BROKER_PASSWD_FILE)" ] || fail "broker password file missing (run app/deploy/broker-auth.sh)"
  # Isolation: the two environments must not share ports or credentials.
  if [ -n "$other" ] && [ -f "$other" ]; then
    oget() { ( set -a; . "$other" >/dev/null 2>&1; printf '%s' "${!1:-}" ); }
    for v in FRONTEND_HOST_PORT DB_PASSWORD AUTHENTIK_POSTGRES_PASSWORD MQTT_PUB_PASSWORD MQTT_SUB_PASSWORD WW_OIDC_CLIENT_SECRET; do
      [ "$(get "$v")" != "$(oget "$v")" ] || fail "$v is shared with the other environment"
    done
  fi
fi
avail_kb=$(df -Pk "${WW_STATE_PARENT:-/var/lib}" 2>/dev/null | awk 'NR==2{print $4}')
[ "${avail_kb:-0}" -ge "${WW_MIN_FREE_KB:-5242880}" ] || fail "less than 5 GiB free for images and backups"
if [ ${#errs[@]} -eq 0 ] && command -v "${WW_DOCKER:-docker}" >/dev/null; then
  # shellcheck disable=SC2046
  eval "$(jq -r '.images | to_entries[] | "export WW_\(.key|ascii_upcase)_IMAGE=\(.value.image)@\(.value.digest)"' "$manifest")"
  set -a; . "$env_file"; set +a
  "${WW_DOCKER:-docker}" compose -p "work-wheels-$env_name" -f "$here/../compose.yml" -f "$here/../compose.deploy.yml" config -q 2>/dev/null \
    || fail "docker compose config does not render with this env file and manifest"
fi
if [ ${#errs[@]} -gt 0 ]; then printf 'preflight FAILED (nothing was changed):\n'; printf '  - %s\n' "${errs[@]}"; exit 1; fi
echo "preflight ok for $env_name"
