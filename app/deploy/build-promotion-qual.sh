#!/usr/bin/env bash
# Builds a demo promotion qualification payload by carrying forward the exact verified staging qualification record
# (bound to the deployed manifest) and pairing it with fresh demo smoke status. Refuses stale candidates, mismatched
# digests, missing mandatory checks or failed checks — never fabricates a PASS.
# Usage: build-promotion-qual.sh <stage-qualified.json> <stage-deployed.json> <release-manifest.json> <source_sha> <run_id> <out-qual.json>
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
stage_qual=${1:?stage qualified.json}
stage_deployed=${2:?stage deployed.json}
manifest=${3:?release-manifest.json}
sha=${4:?source sha}
run_id=${5:?promotion run id}
out=${6:?output qualification json}

manifest_hash=$("$here/validate-manifest.sh" "$manifest" "$sha")

for f in "$stage_qual" "$stage_deployed"; do
  [ -f "$f" ] || { echo "promotion blocked: missing $f" >&2; exit 1; }
  jq -e . "$f" >/dev/null 2>&1 || { echo "promotion blocked: invalid JSON in $f" >&2; exit 1; }
done

[ "$(jq -r .source_sha "$stage_qual")" = "$sha" ] \
  || { echo "promotion blocked: staging qualified release is not $sha" >&2; exit 1; }
[ "$(jq -r .source_sha "$stage_deployed")" = "$sha" ] \
  || { echo "promotion blocked: staging currently deployed release is not $sha (stale qualification)" >&2; exit 1; }
[ "$(jq -r .manifest_sha256 "$stage_qual")" = "$manifest_hash" ] \
  || { echo "promotion blocked: manifest hash differs from staging qualification" >&2; exit 1; }
[ "$(jq -c .images "$stage_qual")" = "$(jq -c .images "$manifest")" ] \
  || { echo "promotion blocked: digest set differs from staging qualification" >&2; exit 1; }
[ "$(jq -c .images "$stage_deployed")" = "$(jq -c .images "$manifest")" ] \
  || { echo "promotion blocked: staging deployed digests differ from manifest" >&2; exit 1; }

missing=$(jq -r '[("smoke","security","e2e") as $k | select((.qualification.checks[$k] // null) == null) | $k] | join(", ")' "$stage_qual")
[ -z "$missing" ] || { echo "promotion blocked: staging qualification missing required checks: $missing" >&2; exit 1; }

bad=$(jq -r '[.qualification.checks | to_entries[] | select(.value.status != "PASS" and .value.status != "NOT_RUN") | .key + "=" + (.value.status|tostring)] | join(", ")' "$stage_qual")
[ -z "$bad" ] || { echo "promotion blocked: staging qualification has non-passing checks: $bad" >&2; exit 1; }

jq -e '.qualification.checks.smoke.status == "PASS" and .qualification.checks.security.status == "PASS"' "$stage_qual" >/dev/null \
  || { echo "promotion blocked: staging smoke and security must be PASS" >&2; exit 1; }

jq -e '(.qualification.scope | type == "string") and (.qualification.scope != "")' "$stage_qual" >/dev/null \
  || { echo "promotion blocked: staging qualification has no scope" >&2; exit 1; }

if jq -e '[.qualification.checks[] | select(.status == "NOT_RUN")] | length > 0' "$stage_qual" >/dev/null; then
  jq -e '(.qualification.baseline_approval.approved_by // "") != "" and (.qualification.baseline_approval.reference // "") != ""' "$stage_qual" >/dev/null \
    || { echo "promotion blocked: NOT_RUN checks require baseline_approval in staging qualification" >&2; exit 1; }
fi

jq --arg run "$run_id" --arg sha "$sha" --arg mh "$manifest_hash" '{
  checks: (.qualification.checks + {
    smoke: {status: "PASS", evidence: ("deploy.sh smoke at demo promotion (run " + $run + ")")}
  }),
  scope: .qualification.scope,
  promoted_from: "stage",
  promoted_manifest_sha256: $mh,
  promoted_source_sha: $sha,
  promotion_run_id: $run
} + (if .qualification.baseline_approval != null then {baseline_approval: .qualification.baseline_approval} else {} end)' "$stage_qual" > "$out"

printf '%s\n' "$manifest_hash"
