#!/usr/bin/env bash
# Fail-closed aggregate: every required job must report exactly "success". Usage: quality-gate.sh name=result...
# "skipped" is accepted for a job only when listed in ALLOW_SKIPPED (space separated names).
set -euo pipefail
(( $# > 0 )) || { echo "CI quality gate failed: no job results supplied"; exit 1; }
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
