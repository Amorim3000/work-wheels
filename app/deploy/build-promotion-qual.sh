#!/usr/bin/env bash
# Validates staging handoff integrity and builds demo promotion qualification payload in TWO explicit phases so
# demo smoke is NEVER marked PASS before `deploy.sh demo` actually succeeds.
# Modes:
#   build-promotion-qual.sh --verify-only <stage-qualified.json> <stage-deployed.json> <manifest.json> <source_sha> <expected-run-attempt>
#   build-promotion-qual.sh --record      <stage-qualified.json> <stage-deployed.json> <demo-deployed.json> <manifest.json> <source_sha> <run_id> <out-qual.json>
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
mode=${1:?--verify-only or --record}
shift

max_age_days=${WW_QUAL_MAX_AGE_DAYS:-7}

verify_stage() {
  local stage_qual=$1 stage_deployed=$2 manifest=$3 sha=$4 expected_attempt=${5:-}
  local manifest_hash handoff_dir
  manifest_hash=$("$here/validate-manifest.sh" "$manifest" "$sha")

  for f in "$stage_qual" "$stage_deployed"; do
    [ -f "$f" ] || { echo "promotion blocked: missing $f" >&2; exit 1; }
    jq -e . "$f" >/dev/null 2>&1 || { echo "promotion blocked: invalid JSON in $f" >&2; exit 1; }
  done

  handoff_dir=$(dirname "$stage_qual")
  if [ -f "$handoff_dir/handoff.sha256" ]; then
    (cd "$handoff_dir" && sha256sum -c handoff.sha256 >/dev/null 2>&1) \
      || { echo "promotion blocked: staging handoff checksum verification failed" >&2; exit 1; }
  fi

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

  if [ -n "$expected_attempt" ]; then
    [ "$(jq -r '.validation.run_attempt | tostring' "$stage_qual")" = "$expected_attempt" ] \
      && [ "$(jq -r '.validation.run_attempt | tostring' "$manifest")" = "$expected_attempt" ] \
      || { echo "promotion blocked: validation.run_attempt mismatch" >&2; exit 1; }
  fi

  # Freshness check on qualified_at
  python3 - "$stage_qual" "$max_age_days" <<'PY'
import datetime, json, sys
q = json.load(open(sys.argv[1], encoding="utf-8"))
max_days = float(sys.argv[2])
ts_raw = q.get("qualified_at")
if not ts_raw:
    print("promotion blocked: staging qualified_at missing", file=sys.stderr)
    sys.exit(1)
ts = datetime.datetime.fromisoformat(ts_raw.replace("Z", "+00:00"))
age_days = (datetime.datetime.now(datetime.UTC) - ts).total_seconds() / 86400.0
if age_days > max_days or age_days < -0.1:
    print(f"promotion blocked: staging qualification expired or invalid age ({age_days:.2f} days > {max_days})", file=sys.stderr)
    sys.exit(1)
PY

  missing=$(jq -r '[("smoke","security","e2e") as $k | select((.qualification.checks[$k] // null) == null) | $k] | join(", ")' "$stage_qual")
  [ -z "$missing" ] || { echo "promotion blocked: staging qualification missing required checks: $missing" >&2; exit 1; }

  bad=$(jq -r '[.qualification.checks | to_entries[] | select(.value.status != "PASS" and .value.status != "NOT_RUN") | .key + "=" + (.value.status|tostring)] | join(", ")' "$stage_qual")
  [ -z "$bad" ] || { echo "promotion blocked: staging qualification has non-passing checks: $bad" >&2; exit 1; }

  jq -e '.qualification.checks.smoke.status == "PASS" and .qualification.checks.security.status == "PASS"' "$stage_qual" >/dev/null \
    || { echo "promotion blocked: staging smoke and security must PASS" >&2; exit 1; }

  jq -e '(.qualification.scope | type == "string") and (.qualification.scope != "")' "$stage_qual" >/dev/null \
    || { echo "promotion blocked: staging qualification has no scope" >&2; exit 1; }

  if jq -e '[.qualification.checks[] | select(.status == "NOT_RUN")] | length > 0' "$stage_qual" >/dev/null; then
    jq -e '(.qualification.baseline_approval.approved_by // "") != "" and (.qualification.baseline_approval.reference // "") != ""' "$stage_qual" >/dev/null \
      || { echo "promotion blocked: NOT_RUN checks require baseline_approval in staging qualification" >&2; exit 1; }
  fi
  printf '%s\n' "$manifest_hash"
}

case "$mode" in
  --verify-only)
    verify_stage "${1:?stage qualified.json}" "${2:?stage deployed.json}" "${3:?manifest.json}" "${4:?source sha}" "${5:-}"
    ;;
  --record)
    stage_qual=${1:?stage qualified.json}
    stage_deployed=${2:?stage deployed.json}
    demo_deployed=${3:?demo deployed.json}
    manifest=${4:?manifest.json}
    sha=${5:?source sha}
    run_id=${6:?promotion run id}
    out=${7:?output qualification json}
    manifest_hash=$(verify_stage "$stage_qual" "$stage_deployed" "$manifest" "$sha")
    [ -f "$demo_deployed" ] || { echo "promotion record blocked: demo deployed.json missing (deploy must run first)" >&2; exit 1; }
    [ "$(jq -r .source_sha "$demo_deployed")" = "$sha" ] \
      || { echo "promotion record blocked: demo deployed source_sha does not match $sha" >&2; exit 1; }
    [ "$(jq -c .images "$demo_deployed")" = "$(jq -c .images "$manifest")" ] \
      || { echo "promotion record blocked: demo deployed digests differ from manifest" >&2; exit 1; }
    now=$(date -u +%FT%TZ)
    jq --arg run "$run_id" --arg sha "$sha" --arg mh "$manifest_hash" --arg now "$now" '{
      source_sha: $sha,
      manifest_sha256: $mh,
      environment: "demo",
      executed_at: $now,
      checks: (.qualification.checks + {
        smoke: {status: "PASS", executed_at: $now, evidence: ("deploy.sh smoke at demo promotion (run " + $run + ")")}
      }),
      scope: .qualification.scope,
      promoted_from: "stage",
      promoted_manifest_sha256: $mh,
      promoted_source_sha: $sha,
      promotion_run_id: $run
    } + (if .qualification.baseline_approval != null then {baseline_approval: .qualification.baseline_approval} else {} end)' "$stage_qual" > "$out"
    printf '%s\n' "$manifest_hash"
    ;;
  *)
    echo "usage: build-promotion-qual.sh --verify-only|--record ..." >&2
    exit 2
    ;;
esac
