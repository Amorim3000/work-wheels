#!/usr/bin/env bash
# shellcheck disable=SC1090,SC1091
# Checks a Quality Passport (contract C3, schema_version 1) before delivery: it must describe this exact main push (repo, SHA,
# run id and attempt) and every check required for merge must have passed or be explicitly not applicable with a reason.
# Failure, cancellation, NOT_RUN or MISSING are never a pass. Does not decide release eligibility: delivery records that itself.
# Usage: verify-passport.sh quality-passport.json <repository> <source_sha> <run_id> <run_attempt>
set -euo pipefail
f=${1:?passport file}; repo=${2:?repository}; sha=${3:?source sha}; run=${4:?run id}; attempt=${5:?run attempt}
jq -e . "$f" >/dev/null 2>&1 || { echo "passport is not valid JSON" >&2; exit 1; }
errors=$(jq -r --arg repo "$repo" --arg sha "$sha" --arg run "$run" --arg attempt "$attempt" '
  [ (if .schema_version != 1 then "schema_version must be 1" else empty end),
    (if .repository != $repo then "repository " + (.repository|tostring) + " is not " + $repo else empty end),
    (if .source_sha != $sha then "source_sha is not the delivered commit" else empty end),
    (if (.run_id|tostring) != $run then "run_id mismatch" else empty end),
    (if (.run_attempt|tostring) != $attempt then "run_attempt mismatch" else empty end),
    (if .event != "push" or .ref != "refs/heads/main" then "passport is not from a push to main" else empty end),
    (if .eligibility.merge != true then "eligibility.merge is not true" else empty end),
    (if ((.checks // {}) | length) == 0 then "passport has no checks" else empty end),
    ((.checks // {}) | to_entries[]
      | select((.value.required_for // []) | index("merge"))
      | if .value.applicable == false
        then (if .value.status != "N/A" or ((.value.reason // "") == "") then "check " + .key + " is not applicable without an explicit N/A reason" else empty end)
        elif .value.status != "PASS" then "check " + .key + " is " + (.value.status|tostring) + ", not PASS" else empty end)
  ] | .[]' "$f")
if [ -n "$errors" ]; then printf 'passport rejected: %s\n' "$errors" >&2; exit 1; fi
echo "passport ok for $sha (run $run attempt $attempt)"
