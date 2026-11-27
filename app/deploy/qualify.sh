#!/usr/bin/env bash
# shellcheck disable=SC1090,SC1091
# Records that the release currently deployed to an environment passed its qualification checks. Deployed and qualified are
# different facts: rollback only ever targets a qualified release. Refuses when the deployed manifest differs from the one
# being qualified, or when any mandatory check did not PASS.
# Usage: qualify.sh <stage|demo> <release-manifest.json> <qualification.json>
#   qualification.json: {"checks": {"smoke": {"status": "PASS", "evidence": "<url>"}, "e2e": {...}, ...}, "scope": "baseline"}
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
env_name=${1:?env}; manifest=${2:?manifest}; qual=${3:?qualification}
state=${WW_STATE_DIR:-/var/lib/work-wheels/$env_name}
sha=$("$here/validate-manifest.sh" "$manifest")
[ -f "$state/deployed.json" ] || { echo "nothing deployed to $env_name" >&2; exit 1; }
[ "$(jq -c .images "$state/deployed.json")" = "$(jq -c .images "$manifest")" ] || { echo "deployed digests differ from the manifest being qualified" >&2; exit 1; }
# Required evidence: smoke, the release scan (security) and the deployed-candidate E2E must be present. smoke and security must PASS.
# E2E (and any other applicable check, e.g. slo) may be NOT_RUN only with a reason AND an explicit baseline approval
# {approved_by, reference} from PO/QA: absence of a check is never a pass, and approval is a recorded human decision, not inferred.
bad=$(jq -r '[.checks // {} | to_entries[] | select(.value.status != "PASS" and .value.status != "NOT_RUN") | .key + "=" + (.value.status|tostring)] | join(", ")' "$qual")
[ -z "$bad" ] || { echo "qualification refused, failing checks: $bad" >&2; exit 1; }
missing=$(jq -r '[("smoke","security","e2e") as $k | select((.checks[$k] // null) == null) | $k] | join(", ")' "$qual")
[ -z "$missing" ] || { echo "qualification refused, required checks absent: $missing" >&2; exit 1; }
jq -e '.checks.smoke.status == "PASS" and .checks.security.status == "PASS"' "$qual" >/dev/null || { echo "smoke and security must PASS" >&2; exit 1; }
jq -e '(.scope|type == "string") and (.scope != "")' "$qual" >/dev/null || { echo "a scope must be stated" >&2; exit 1; }
jq -e '[.checks[] | select(.status == "NOT_RUN" and ((.reason // "") == ""))] | length == 0' "$qual" >/dev/null || { echo "every NOT_RUN check needs a reason" >&2; exit 1; }
if jq -e '[.checks[] | select(.status == "NOT_RUN")] | length > 0' "$qual" >/dev/null; then
  jq -e '(.baseline_approval.approved_by // "") != "" and (.baseline_approval.reference // "") != ""' "$qual" >/dev/null \
    || { echo "NOT_RUN checks need baseline_approval {approved_by, reference} from PO/QA" >&2; exit 1; }
fi
jq --arg t "$(date -u +%FT%TZ)" --arg h "$sha" --slurpfile q "$qual" '. + {qualified_at:$t,manifest_sha256:$h,qualification:$q[0]}' "$manifest" > "$state/qualified.json"
echo "qualified $(jq -r .source_sha "$manifest") on $env_name (manifest $sha, scope $(jq -r .scope "$qual"))"
