#!/usr/bin/env bash
# Local proof that quality-gate.sh fails closed. Run: .github/scripts/test-quality-gate.sh
set -u
g="$(dirname "$0")/quality-gate.sh"; bad=0
expect() { local want=$1; shift; "$g" "$@" >/dev/null 2>&1; local got=$?; [[ $got == "$want" ]] || { echo "FAIL expected rc=$want got $got: $*"; bad=1; }; }
expect 0 a=success b=success
for r in failure cancelled skipped ""; do expect 1 a=success "b=$r"; done
expect 1
expect 1 a=success b=Success
# malformed or duplicated arguments: usage error (2), never silently ignored
expect 2 a=success b
expect 2 a=success =success
expect 2 a=success "b c=success"
expect 2 a=success a=success
expect 2 a=failure a=success
expect 2 a=success ""
ALLOW_SKIPPED="b" expect 2 b=skipped b=skipped
ALLOW_SKIPPED="b" expect 0 a=success b=skipped
ALLOW_SKIPPED="b" expect 1 a=skipped b=success
(( bad == 0 )) && echo "quality-gate fail-closed checks passed"
exit $bad
