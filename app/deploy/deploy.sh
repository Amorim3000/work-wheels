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
compose() { "$docker" compose -p "$project" -f "$here/../compose.yml" -f "$here/../compose.deploy.yml" "$@"; }
use_manifest() { # export the three image refs and the release id of a manifest
  eval "$(jq -r '.images | to_entries[] | "export WW_\(.key|ascii_upcase)_IMAGE=\(.value.image)@\(.value.digest)"' "$1")"
  WW_RELEASE=$(jq -r '.source_sha[0:12]' "$1"); export WW_RELEASE
}
"$here/preflight.sh" "$env_name" "$env_file" "$manifest" "$url" "$other" || exit 1
mkdir -p "$state/backups"; chmod 0700 "$state"
exec 9>"$state/lock"; flock -n 9 || { echo "another deployment of $env_name is running (serialised per environment, never cancelled)" >&2; exit 1; }
set -a; . "$env_file"; set +a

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

# Backup before touching anything (skipped, and said so, only when no database container exists yet: first deploy).
if compose ps -q db 2>/dev/null | grep -q .; then
  # shellcheck disable=SC2015  # any failure of dump, non-empty or restore listing means "unverified": one refusal path
  dump="$state/backups/$(date -u +%Y%m%dT%H%M%SZ)-$(jq -r '.source_sha[0:12]' "$manifest").dump"
  compose exec -T db pg_dump -U workwheels -Fc workwheels > "$dump" && [ -s "$dump" ] \
    && compose exec -T db pg_restore --list < "$dump" > /dev/null \
    || { rm -f "$dump"; echo "backup could not be verified: refusing to deploy" >&2; exit 1; }
  echo "backup verified: $dump"
  find "$state/backups" -name '*.dump' -printf '%T@ %p\n' | sort -rn | awk 'NR>7{print $2}' | xargs -r rm -f
else
  echo "first deploy of $env_name: no database to back up, no rollback target"
fi
cp -f "$state/deployed.json" "$state/previous-deployed.json" 2>/dev/null || true

use_manifest "$manifest"
# The workflow passes GHCR_TOKEN/GHCR_USER on the runner; a host already logged in needs neither.
[ -z "${GHCR_TOKEN:-}" ] || echo "$GHCR_TOKEN" | "$docker" login ghcr.io -u "${GHCR_USER:-token}" --password-stdin >/dev/null 2>&1 || true
compose pull || fail_with "image pull failed"
compose up -d --wait --no-build || fail_with "services did not become healthy"
"$smoke" "$url" || fail_with "smoke test failed against $url"
# Images are pulled and started by digest (WW_*_IMAGE=repo@sha256:...), so what runs is what the manifest names.
jq --arg t "$(date -u +%FT%TZ)" --arg env "$env_name" --arg u "$url" '. + {deployed_at:$t,environment:$env,url:$u}' "$manifest" > "$state/deployed.json"
rm -f "$state/failed.json"
"$docker" logout ghcr.io >/dev/null 2>&1 || true
echo "deployed $(jq -r .source_sha "$manifest") to $env_name (deployed, not yet qualified)"
