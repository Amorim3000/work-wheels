#!/usr/bin/env bash
# Opt-in wrapper for running app/e2e/tests/remote-candidate.spec.ts against an authorised deployed candidate origin.
# Never echoes credentials; refuses non-HTTPS targets unless WW_REMOTE_ALLOW_HTTP=1 is set explicitly for local rehearsal.
# Usage: remote-e2e.sh <https://host> [junit-output-xml]
set -euo pipefail
url=${1:-}
junit_out=${2:-app/e2e/test-results/remote-candidate-junit.xml}
url=${url%/}
if [ "${WW_REMOTE_ALLOW_HTTP:-0}" = "1" ]; then
  [[ $url =~ ^https?://[A-Za-z0-9.-]+(:[0-9]+)?$ ]] || { echo "invalid URL origin: $url" >&2; exit 2; }
else
  [[ $url =~ ^https://[a-z0-9]([a-z0-9.-]*[a-z0-9])?(:[0-9]+)?$ ]] || { echo "remote-e2e requires an https origin without path or credentials" >&2; exit 2; }
  [[ ! $url =~ \.invalid|example\.|TBD ]] || { echo "refusing placeholder host: $url" >&2; exit 2; }
fi

here=$(cd "$(dirname "$0")/../.." && pwd)
mkdir -p "$(dirname "$junit_out")"
export WW_REMOTE_CANDIDATE_URL="$url"
export PLAYWRIGHT_JUNIT_OUTPUT_NAME="$junit_out"
cd "$here/app/e2e"
exec npx playwright test tests/remote-candidate.spec.ts --reporter=list,junit
