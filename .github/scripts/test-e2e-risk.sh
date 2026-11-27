#!/usr/bin/env bash
# Positive and negative controls for e2e-risk.sh. Run: .github/scripts/test-e2e-risk.sh
set -u
r="$(dirname "$0")/e2e-risk.sh"; bad=0
expect() { local want=$1; shift; local got; got=$(printf '%s\n' "$@" | "$r" | sed -n 's/^e2e=//p'); [[ "$got" == "$want" ]] || { echo "FAIL want e2e=$want got '$got': $*"; bad=1; }; }
expect false doc/content/a.md README.md specs/WW-1/spec.md qa/x.md
expect true  app/backend/src/Main.java
expect true  doc/a.md app/frontend/src/App.tsx
expect true  Makefile
expect true  .github/workflows/ci.yml
expect true  .github/scripts/quality-gate.sh
expect true  app/frontend/package-lock.json
got=$("$r" </dev/null | sed -n 's/^e2e=//p'); [[ "$got" == true ]] || { echo "FAIL empty input must run E2E"; bad=1; }
(( bad == 0 )) && echo "e2e-risk checks passed"
exit $bad
