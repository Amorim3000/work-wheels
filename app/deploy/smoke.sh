#!/usr/bin/env bash
# shellcheck disable=SC1090,SC1091
# Non-destructive smoke test of a deployed environment through its single public origin (C1: `make smoke SMOKE_URL=...`
# delegates here once WW-103 wires it). Checks the status API, the frontend, the same-origin proxy and OIDC discovery.
# Usage: smoke.sh https://host   (an absolute URL is required: no localhost default for a deployed check)
set -uo pipefail
url=${1:-}
[[ $url =~ ^https?://[A-Za-z0-9.-]+(:[0-9]+)?$ ]] || { echo "usage: smoke.sh https://host (absolute URL, no path, no trailing slash)" >&2; exit 2; }
fail=0
for path in /api/v1/status / /application/o/work-wheels/.well-known/openid-configuration /v3/api-docs; do
  if curl -fsS -o /dev/null --max-time 10 "$url$path"; then echo "ok    $url$path"; else echo "FAIL  $url$path"; fail=1; fi
done
exit $fail
