#!/usr/bin/env bash
# Opt-in wrapper for running app/e2e/tests/remote-candidate.spec.ts against an authorised deployed candidate origin.
# Never echoes credentials; resolves JUnit output path BEFORE changing directory; refuses non-HTTPS or unlisted origins
# unless WW_REMOTE_ALLOW_HTTP=1 is set explicitly for local isolated rehearsal.
# Usage: remote-e2e.sh <https://host> [junit-output-xml]
set -euo pipefail
url=${1:-}
raw_junit=${2:-app/e2e/test-results/remote-candidate-junit.xml}
url=${url%/}
if [ "${WW_REMOTE_ALLOW_HTTP:-0}" = "1" ]; then
  [[ $url =~ ^https?://[A-Za-z0-9.-]+(:[0-9]+)?$ ]] || { echo "invalid URL origin: $url" >&2; exit 2; }
else
  [[ $url =~ ^https://[a-z0-9]([a-z0-9.-]*[a-z0-9])?(:[0-9]+)?$ ]] || { echo "remote-e2e requires an https origin without path or credentials" >&2; exit 2; }
  [[ ! $url =~ \.invalid|example\.|TBD ]] || { echo "refusing placeholder host: $url" >&2; exit 2; }
fi

if [ -n "${WW_REMOTE_ALLOWED_ORIGINS:-}" ]; then
  allowed=false
  IFS=',' read -ra origins <<<"$WW_REMOTE_ALLOWED_ORIGINS"
  for o in "${origins[@]}"; do
    o_trim=${o%/}
    if [ -n "$o_trim" ] && [ "$url" = "$o_trim" ]; then
      allowed=true
      break
    fi
  done
  [ "$allowed" = "true" ] || { echo "origin $url is not listed in WW_REMOTE_ALLOWED_ORIGINS" >&2; exit 2; }
fi

# Resolve relative JUnit path against the caller's cwd BEFORE cd into app/e2e.
if [[ $raw_junit = /* ]]; then
  junit_out="$raw_junit"
else
  junit_out="$PWD/$raw_junit"
fi
mkdir -p "$(dirname "$junit_out")"

here=$(cd "$(dirname "$0")/../.." && pwd)
export WW_REMOTE_CANDIDATE_URL="$url"
export WW_REMOTE_QUALIFY="${WW_REMOTE_QUALIFY:-1}"
export PLAYWRIGHT_JUNIT_OUTPUT_NAME="$junit_out"
cd "$here/app/e2e"
exec npx playwright test tests/remote-candidate.spec.ts --reporter=list,junit
