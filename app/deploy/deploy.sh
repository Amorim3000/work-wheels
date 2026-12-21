#!/usr/bin/env bash
# shellcheck disable=SC1090,SC1091
# Deploys one release manifest to one environment by digest: preflight, backup, pull, start, smoke, record. On failure it keeps
# the failure visible (exit 1) and restores the last QUALIFIED release only when that is provably compatible with the database.
# State (outside Git), per environment, in $WW_STATE_DIR (default /var/lib/work-wheels/<env>):
#   deployed.json   last release that started and passed smoke      qualified.json  last release recorded as qualified (qualify.sh)
#   backups/        pg_dump of the database taken before each deploy failed.json    last failed attempt (with the reason)
# Usage: deploy.sh <stage|demo> <env-file> <release-manifest.json> <https-url> [other-env-file]
set -uo pipefail
here=$(cd "$(dirname "$0")" && pwd)
env_name=${1:?stage|demo}; env_file=${2:?env file}; manifest=${3:?manifest}; url=${4:?url}; other=${5:-}
docker=${WW_DOCKER:-docker}; smoke=${WW_SMOKE:-$here/smoke.sh}
state=${WW_STATE_DIR:-/var/lib/work-wheels/$env_name}
project=work-wheels-$env_name
monitoring_enabled=false
compose() {
  local files=(-f "$here/../compose.yml" -f "$here/../compose.deploy.yml")
  if [ "$monitoring_enabled" = "true" ]; then
    files+=(-f "$here/../compose.monitoring.yml")
  fi
  "$docker" compose -p "$project" "${files[@]}" "$@"
}
use_manifest() { # export the three image refs and the release id safely (no shell eval)
  WW_BACKEND_IMAGE="$(jq -r '.images.backend.image + "@" + .images.backend.digest' "$1")"
  WW_FRONTEND_IMAGE="$(jq -r '.images.frontend.image + "@" + .images.frontend.digest' "$1")"
  WW_SIMULATOR_IMAGE="$(jq -r '.images.simulator.image + "@" + .images.simulator.digest' "$1")"
  WW_RELEASE="$(jq -r '.source_sha[0:12]' "$1")"
  export WW_BACKEND_IMAGE WW_FRONTEND_IMAGE WW_SIMULATOR_IMAGE WW_RELEASE
}
"$here/preflight.sh" "$env_name" "$env_file" "$manifest" "$url" "$other" || exit 1
mkdir -p "$state/backups"; chmod 0700 "$state"
exec 9>"$state/lock"; flock -n 9 || { echo "another deployment of $env_name is running (serialised per environment, never cancelled)" >&2; exit 1; }
set -a; . "$env_file"; set +a
if [ "${WW_MONITORING_ENABLED:-false}" = "true" ]; then monitoring_enabled=true; fi

# Load manifest image vars BEFORE calling compose (otherwise required ${WW_*_IMAGE:?} interpolation fails db inspection).
use_manifest "$manifest"

# Isolate GHCR credentials in a temporary DOCKER_CONFIG cleaned up on every exit path.
tmp_docker_config=$(mktemp -d)
cleanup_docker_config() {
  if [ -n "${DOCKER_CONFIG:-}" ] && [ -d "$DOCKER_CONFIG" ]; then
    "$docker" logout ghcr.io >/dev/null 2>&1 || true
    rm -rf "$DOCKER_CONFIG"
  fi
}
export DOCKER_CONFIG="$tmp_docker_config"
trap cleanup_docker_config EXIT

fail_with() { # record the failure, then try the safe recovery; the run always ends failed
  local reason=$1
  jq -n --arg r "$reason" --arg t "$(date -u +%FT%TZ)" --slurpfile m "$manifest" '{failed_at:$t,reason:$r,manifest:$m[0]}' > "$state/failed.json"
  echo "DEPLOY FAILED: $reason" >&2
  recover || true
  exit 1
}
db_version() { compose exec -T db psql -U workwheels -d workwheels -tAc "SELECT coalesce(max(version::int),0) FROM flyway_schema_history WHERE success" 2>/dev/null | tr -d '[:space:]'; }
recover() {
  [ -f "$state/qualified.json" ] || { echo "No qualified release recorded for $env_name: manual recovery needed (see delivery-rollback.md); nothing was reset." >&2; return 1; }
  local want have; want=$(jq -r .flyway_latest "$state/qualified.json"); have=$(db_version)
  if [ -z "$have" ] || [ "$have" -gt "$want" ]; then
    echo "Automatic rollback refused: database schema is at V${have:-unknown}, the last qualified release knows V$want. Restore from backup under human control; images were NOT reverted." >&2; return 1
  fi
  use_manifest "$state/qualified.json"
  compose up -d --wait --no-build && "$smoke" "$url" \
    && echo "::warning::$env_name restored to qualified release $(jq -r .source_sha "$state/qualified.json"); the failed release stays failed." \
    || echo "Restoring the qualified release failed too: manual recovery needed." >&2
}

# Inspect DB state strictly: any inspection error blocks deployment (never treated as a first deploy).
db_running=""
if ! db_running=$(compose ps -q db 2>&1); then
  echo "database inspection failed: refusing to deploy ($db_running)" >&2
  exit 1
fi
if [ -n "$db_running" ]; then
  # shellcheck disable=SC2015  # any failure of dump, non-empty or restore listing means "unverified": one refusal path
  dump="$state/backups/$(date -u +%Y%m%dT%H%M%SZ)-$(jq -r '.source_sha[0:12]' "$manifest").dump"
  compose exec -T db pg_dump -U workwheels -Fc workwheels > "$dump" && [ -s "$dump" ] \
    && compose exec -T db pg_restore --list < "$dump" > /dev/null \
    || { rm -f "$dump"; echo "backup could not be verified: refusing to deploy" >&2; exit 1; }
  echo "backup verified: $dump"
  find "$state/backups" -name '*.dump' -printf '%T@ %p\n' | sort -rn | awk 'NR>7{print $2}' | xargs -r rm -f
else
  # Distinguish a true first install from a stopped DB container or persistent DB volume.
  db_stopped=""
  if ! db_stopped=$(compose ps -a -q db 2>&1); then
    echo "database container inspection failed: refusing to deploy ($db_stopped)" >&2
    exit 1
  fi
  if [ -n "$db_stopped" ]; then
    echo "database container exists but is stopped: refusing to treat as first deploy (start/backup db first)" >&2
    exit 1
  fi
  existing_vols=""
  if ! existing_vols=$("$docker" volume ls -q --filter "label=com.docker.compose.project=$project" 2>&1); then
    echo "database volume inspection failed: refusing to deploy ($existing_vols)" >&2
    exit 1
  fi
  if grep -qE '(^|_)(db_data|postgres_data|pgdata)$' <<< "$existing_vols"; then
    echo "persistent database volume already exists for $project without a running db container: refusing to treat as first deploy" >&2
    exit 1
  fi
  echo "first deploy of $env_name: no database to back up, no rollback target"
fi
cp -f "$state/deployed.json" "$state/previous-deployed.json" 2>/dev/null || true

# The workflow passes GHCR_TOKEN/GHCR_USER on the runner; a host already logged in needs neither.
if [ -n "${GHCR_TOKEN:-}" ]; then
  echo "$GHCR_TOKEN" | "$docker" login ghcr.io -u "${GHCR_USER:-token}" --password-stdin >/dev/null 2>&1 \
    || fail_with "registry login failed"
fi
compose pull || fail_with "image pull failed"
compose up -d --wait --no-build || fail_with "services did not become healthy"
"$smoke" "$url" || fail_with "smoke test failed against $url"
# Images are pulled and started by digest (WW_*_IMAGE=repo@sha256:...), so what runs is what the manifest names.
jq --arg t "$(date -u +%FT%TZ)" --arg env "$env_name" --arg u "$url" '. + {deployed_at:$t,environment:$env,url:$u}' "$manifest" > "$state/deployed.json"
rm -f "$state/failed.json"
echo "deployed $(jq -r .source_sha "$manifest") to $env_name (deployed, not yet qualified)"
