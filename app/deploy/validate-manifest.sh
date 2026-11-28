#!/usr/bin/env bash
# shellcheck disable=SC1090,SC1091
# Validates a release manifest (contract C4, schema_version 1). Exit 1 and one line per problem on stderr; prints the SHA-256
# of the file on success so a later step can bind a qualification record to exactly this manifest.
# Usage: validate-manifest.sh release-manifest.json [expected-source-sha]
set -euo pipefail
f=${1:?manifest file}; want_sha=${2:-}
jq -e . "$f" >/dev/null 2>&1 || { echo "manifest is not valid JSON" >&2; exit 1; }
errors=$(jq -r --arg want "$want_sha" '
  def digest: type == "string" and test("^sha256:[0-9a-f]{64}$");
  [ (if .schema_version != 1 then "schema_version must be 1" else empty end),
    (if (.repository|type) != "string" or (.repository|test("^[A-Za-z0-9._-]+/[A-Za-z0-9._-]+$")|not) then "repository must be owner/name" else empty end),
    (if (.source_sha|type) != "string" or (.source_sha|test("^[0-9a-f]{40}$")|not) then "source_sha must be 40 hex characters" else empty end),
    (if $want != "" and .source_sha != $want then "source_sha does not match the expected " + $want else empty end),
    (if (.validation.run_id|tostring|test("^[0-9]+$")|not) then "validation.run_id must be numeric" else empty end),
    (if (.validation.run_attempt|tostring|test("^[0-9]+$")|not) then "validation.run_attempt must be numeric" else empty end),
    (if (.flyway_latest|type) != "number" then "flyway_latest must be a number" else empty end),
    (if .scan.result != "PASS" then "scan.result must be PASS (failed or missing scans never reach a manifest)" else empty end),
    (["backend","frontend","simulator"][] as $s
      | (.images[$s] // null) as $i
      | if $i == null then "images." + $s + " missing"
        else (if ($i.digest|digest|not) then "images." + $s + ".digest must be sha256:<64 hex>" else empty end),
             (if ($i.image|type) != "string" or ($i.image|test("^ghcr\\.io/[a-z0-9._-]+/work-wheels-" + $s + "$")|not)
                then "images." + $s + ".image must be ghcr.io/<owner>/work-wheels-" + $s + " (no tag, no path tricks)" else empty end) end),
    (if (.images|keys|sort) != ["backend","frontend","simulator"] then "images must hold exactly backend, frontend, simulator" else empty end)
  ] | .[]' "$f")
if [ -n "$errors" ]; then printf 'manifest rejected: %s\n' "$errors" >&2; exit 1; fi
sha256sum "$f" | cut -d' ' -f1
