#!/usr/bin/env bash
# Fail-closed aggregate: every required job must report exactly "success". Usage: quality-gate.sh name=result...
# "skipped" is accepted for a job only when listed in ALLOW_SKIPPED (space separated names).
set -euo pipefail
(( $# > 0 )) || { echo "CI quality gate failed: no job results supplied"; exit 1; }
# Malformed or duplicated arguments are usage errors (exit 2): a typo must never shrink the set of checked jobs.
declare -A seen=()
for pair in "$@"; do
  [[ "$pair" =~ ^[A-Za-z0-9._-]+= ]] || { echo "CI quality gate failed: malformed argument '$pair' (expected name=result)"; exit 2; }
  name=${pair%%=*}
  [[ -z "${seen[$name]:-}" ]] || { echo "CI quality gate failed: duplicate job '$name'"; exit 2; }
  seen[$name]=1
done
rc=0
for pair in "$@"; do
  name=${pair%%=*}; result=${pair#*=}
  if [[ "$result" == "success" ]] || [[ "$result" == "skipped" && " ${ALLOW_SKIPPED:-} " == *" $name "* ]]; then
    echo "ok   $name=$result"
  else
    echo "FAIL $name=${result:-<empty>}"; rc=1
  fi
done
(( rc == 0 )) || echo "CI quality gate failed: a required job did not succeed"
exit $rc
