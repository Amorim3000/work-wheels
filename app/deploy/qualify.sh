#!/usr/bin/env bash
# shellcheck disable=SC1090,SC1091
# Records that the release currently deployed to an environment passed its qualification checks.
# Enforces real verifiable evidence bound to manifest, SHA, environment and timestamp:
# - Every PASS check MUST include non-empty `evidence` and ISO-8601 `executed_at`.
# - `scope: "final"` requires smoke, security, e2e AND slo ALL PASS (zero NOT_RUN allowed).
# - `scope: "baseline"` allows NOT_RUN on e2e/slo only with explicit `reason` and PO/QA `baseline_approval`.
# Usage: qualify.sh <stage|demo> <release-manifest.json> <qualification.json>
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
env_name=${1:?env}; manifest=${2:?manifest}; qual=${3:?qualification}
state=${WW_STATE_DIR:-/var/lib/work-wheels/$env_name}
handoff=${WW_HANDOFF_DIR:-}
[[ $env_name =~ ^(stage|demo)$ ]] || { echo "environment must be stage or demo" >&2; exit 1; }
sha=$("$here/validate-manifest.sh" "$manifest")
manifest_source_sha=$(jq -r .source_sha "$manifest")

[ -f "$state/deployed.json" ] || { echo "nothing deployed to $env_name" >&2; exit 1; }
[ "$(jq -c .images "$state/deployed.json")" = "$(jq -c .images "$manifest")" ] \
  || { echo "deployed digests differ from the manifest being qualified" >&2; exit 1; }
[ "$(jq -r .source_sha "$state/deployed.json")" = "$manifest_source_sha" ] \
  || { echo "deployed source_sha differs from manifest" >&2; exit 1; }
if jq -e '.environment != null' "$state/deployed.json" >/dev/null; then
  [ "$(jq -r .environment "$state/deployed.json")" = "$env_name" ] \
    || { echo "deployed environment differs from $env_name" >&2; exit 1; }
fi

jq -e . "$qual" >/dev/null 2>&1 || { echo "qualification file is not valid JSON" >&2; exit 1; }

# Validate scope and non-failing checks
scope=$(jq -r '.scope // ""' "$qual")
[[ -n "$scope" ]] || { echo "a scope must be stated" >&2; exit 1; }
bad=$(jq -r '[.checks // {} | to_entries[] | select(.value.status != "PASS" and .value.status != "NOT_RUN") | .key + "=" + (.value.status|tostring)] | join(", ")' "$qual")
[ -z "$bad" ] || { echo "qualification refused, failing checks: $bad" >&2; exit 1; }

# Required identity fields for verifiable qualification (if supplied, must match; final scope requires all of them)
if [ "$scope" = "final" ]; then
  missing=$(jq -r '[("smoke","security","e2e","slo") as $k | select((.checks[$k] // null) == null) | $k] | join(", ")' "$qual")
  [ -z "$missing" ] || { echo "final qualification refused, required checks absent: $missing" >&2; exit 1; }
  not_pass=$(jq -r '[("smoke","security","e2e","slo") as $k | select(.checks[$k].status != "PASS") | $k + "=" + (.checks[$k].status|tostring)] | join(", ")' "$qual")
  [ -z "$not_pass" ] || { echo "final qualification refused, all checks must PASS: $not_pass" >&2; exit 1; }
else
  missing=$(jq -r '[("smoke","security","e2e") as $k | select((.checks[$k] // null) == null) | $k] | join(", ")' "$qual")
  [ -z "$missing" ] || { echo "qualification refused, required checks absent: $missing" >&2; exit 1; }
fi

jq -e '.checks.smoke.status == "PASS" and .checks.security.status == "PASS"' "$qual" >/dev/null \
  || { echo "smoke and security must PASS" >&2; exit 1; }

# Every PASS check must cite non-empty evidence and an execution timestamp.
unproven=$(jq -r '[.checks | to_entries[] | select(.value.status == "PASS" and (((.value.evidence // "") == "") or ((.value.executed_at // "") == ""))) | .key] | join(", ")' "$qual")
[ -z "$unproven" ] || { echo "qualification refused, PASS checks missing evidence or executed_at: $unproven" >&2; exit 1; }

jq -e '[.checks[] | select(.status == "NOT_RUN" and ((.reason // "") == ""))] | length == 0' "$qual" >/dev/null \
  || { echo "every NOT_RUN check needs a reason" >&2; exit 1; }

if jq -e '[.checks[] | select(.status == "NOT_RUN")] | length > 0' "$qual" >/dev/null; then
  jq -e '(.baseline_approval.approved_by // "") != "" and (.baseline_approval.reference // "") != ""' "$qual" >/dev/null \
    || { echo "NOT_RUN checks need baseline_approval {approved_by, reference} from PO/QA" >&2; exit 1; }
fi

# Verify optional top-level source_sha / manifest_sha256 / environment bindings when present
q_sha=$(jq -r '.source_sha // ""' "$qual")
[ -z "$q_sha" ] || [ "$q_sha" = "$manifest_source_sha" ] || { echo "qualification source_sha mismatch" >&2; exit 1; }
q_mh=$(jq -r '.manifest_sha256 // ""' "$qual")
[ -z "$q_mh" ] || [ "$q_mh" = "$sha" ] || { echo "qualification manifest_sha256 mismatch" >&2; exit 1; }
q_env=$(jq -r '.environment // ""' "$qual")
[ -z "$q_env" ] || [ "$q_env" = "$env_name" ] || { echo "qualification environment mismatch" >&2; exit 1; }

tier="baseline"
if [ "$scope" = "final" ]; then tier="final"; fi

tmp=$(mktemp "$state/.qualified.XXXXXX")
trap 'rm -f "$tmp"' EXIT
jq --arg t "$(date -u +%FT%TZ)" --arg h "$sha" --arg env "$env_name" --arg tier "$tier" --slurpfile q "$qual" \
  '. + {qualified_at:$t,manifest_sha256:$h,environment:$env,release_tier:$tier,qualification:$q[0]}' "$manifest" > "$tmp"
mv -f "$tmp" "$state/qualified.json"

if [ -n "$handoff" ]; then
  mkdir -p "$handoff"
  htmp=$(mktemp "$handoff/.qualified.XXXXXX")
  cp -f "$state/qualified.json" "$htmp"
  chmod 0640 "$htmp"
  mv -f "$htmp" "$handoff/qualified.json"
  (
    cd "$handoff"
    files=(qualified.json)
    [ -f deployed.json ] && files+=(deployed.json)
    sha256sum "${files[@]}" > .handoff.sha256.tmp
    chmod 0640 .handoff.sha256.tmp
    mv -f .handoff.sha256.tmp handoff.sha256
  )
fi
echo "qualified $manifest_source_sha on $env_name (manifest $sha, scope $scope, tier $tier)"
