#!/usr/bin/env bash
# shellcheck disable=SC1090,SC1091
# Non-destructive smoke test of a deployed environment through its single public origin (C1: `make smoke SMOKE_URL=...`
# delegates here). Checks HTTP status (no redirect following), Content-Type and body structure so login redirects or SPA
# HTML fallbacks cannot pass as healthy API responses. Also confirms /actuator/prometheus is not exposed publicly.
# /v3/api-docs is not proxied by app/frontend/nginx.conf; enable with SMOKE_CHECK_OPENAPI=true only when exposed.
# Usage: smoke.sh https://host   (an absolute URL is required: no localhost default for a deployed check)
set -uo pipefail
url=${1:-}
[[ $url =~ ^https?://[A-Za-z0-9.-]+(:[0-9]+)?$ ]] || { echo "usage: smoke.sh https://host (absolute URL, no path, no trailing slash)" >&2; exit 2; }
tmp=$(mktemp -d); trap 'rm -rf "$tmp"' EXIT
fail=0

fetch() {
  local path=$1 body="$tmp/body" hdr="$tmp/hdr"
  rm -f "$body" "$hdr"
  curl -sS --max-time 10 -D "$hdr" -o "$body" -w '%{http_code}' "$url$path" 2>"$tmp/err" || echo "000"
}

check_content_type() {
  local expected=$1
  grep -iqE "^content-type:[[:space:]]*.*${expected}" "$tmp/hdr"
}

check_json_endpoint() {
  local path=$1 jq_expr=$2 code
  code=$(fetch "$path")
  if [ "$code" != "200" ]; then
    echo "FAIL  $url$path (expected HTTP 200, got $code)"
    fail=1; return
  fi
  if ! check_content_type "application/json"; then
    echo "FAIL  $url$path (expected JSON content-type, possible HTML fallback)"
    fail=1; return
  fi
  if ! jq -e "$jq_expr" "$tmp/body" >/dev/null 2>&1; then
    echo "FAIL  $url$path (unexpected JSON payload)"
    fail=1; return
  fi
  echo "ok    $url$path"
}

check_html_root() {
  local code
  code=$(fetch "/")
  if [ "$code" != "200" ]; then
    echo "FAIL  $url/ (expected HTTP 200, got $code)"
    fail=1; return
  fi
  if ! check_content_type "text/html"; then
    echo "FAIL  $url/ (expected text/html content-type)"
    fail=1; return
  fi
  if ! grep -iqE '<!doctype html|<html' "$tmp/body"; then
    echo "FAIL  $url/ (response is not an HTML document)"
    fail=1; return
  fi
  echo "ok    $url/"
}

check_metrics_not_exposed() {
  local code
  code=$(fetch "/actuator/prometheus")
  if [ "$code" = "200" ] && grep -qE '^# (HELP|TYPE) ' "$tmp/body"; then
    echo "FAIL  $url/actuator/prometheus (management metrics endpoint must not be publicly exposed)"
    fail=1; return
  fi
  echo "ok    $url/actuator/prometheus not exposed (HTTP $code)"
}

check_json_endpoint "/api/v1/status" 'type == "object"'
check_html_root
check_json_endpoint "/application/o/work-wheels/.well-known/openid-configuration" "type == \"object\" and (.issuer | type == \"string\") and (.issuer | startswith(\"${url}/\"))"
check_metrics_not_exposed
if [ "${SMOKE_CHECK_OPENAPI:-false}" = "true" ]; then
  check_json_endpoint "/v3/api-docs" 'type == "object" and (.openapi | type == "string")'
fi
exit "$fail"
