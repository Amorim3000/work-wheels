#!/usr/bin/env bash
# E2E risk selection (WW-104, C2). Reads changed paths on stdin; prints `e2e=true|false` and `reason=...`.
# Only provably docs-only changes skip the browser suite; anything else, or no information, runs it (uncertainty means run).
set -euo pipefail
docs_only='^(doc/|docs/|specs/|qa/|\.github/pull_request_template\.md$|[^/]*\.md$)'
n=0; risky=""
while IFS= read -r f; do
  [[ -n "$f" ]] || continue
  n=$((n+1))
  [[ "$f" =~ $docs_only ]] || { risky="$f"; break; }
done
if (( n == 0 )); then echo "e2e=true"; echo "reason=no changed paths known: running E2E (uncertainty means run)"
elif [[ -n "$risky" ]]; then echo "e2e=true"; echo "reason=risk-relevant change: $risky"
else echo "e2e=false"; echo "reason=docs-only change ($n file(s)); browser suite not required; release/scheduled E2E still applies"; fi
