#!/usr/bin/env bash
# Positive and negative controls for latest-artifact-id.sh. Run: .github/scripts/test-latest-artifact-id.sh
set -u
s="$(dirname "$0")/latest-artifact-id.sh"; bad=0
run() { "$s" o/r 1 "$1" --stdin <<<"$2" 2>/dev/null; }
two='{"artifacts":[{"id":10,"name":"backend-evidence","created_at":"2026-12-11T02:40:57Z","expired":false},
 {"id":12,"name":"backend-evidence","created_at":"2026-12-11T02:46:14Z","expired":false},
 {"id":11,"name":"jacoco-report","created_at":"2026-12-11T02:50:00Z","expired":false}]}'
[[ "$(run backend-evidence "$two")" == 12 ]] || { echo "FAIL a re-run must pick the newest artifact"; bad=1; }
rev='{"artifacts":[{"id":12,"name":"x","created_at":"2026-12-11T02:46:14Z","expired":false},{"id":10,"name":"x","created_at":"2026-12-11T02:40:57Z","expired":false}]}'
[[ "$(run x "$rev")" == 12 ]] || { echo "FAIL the order returned by the API must not matter"; bad=1; }
exp='{"artifacts":[{"id":10,"name":"x","created_at":"2026-12-11T02:40:57Z","expired":false},{"id":12,"name":"x","created_at":"2026-12-11T02:46:14Z","expired":true}]}'
[[ "$(run x "$exp")" == 10 ]] || { echo "FAIL an expired artifact must be skipped"; bad=1; }
run missing "$two" >/dev/null && { echo "FAIL a missing artifact must fail"; bad=1; }
(( bad == 0 )) && echo "latest-artifact-id checks passed"
exit $bad
