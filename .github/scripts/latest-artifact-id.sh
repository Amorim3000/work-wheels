#!/usr/bin/env bash
# Prints the id of the newest unexpired artifact called <name> in a workflow run.
# A run re-run with "Re-run failed jobs" keeps the artifacts of earlier attempts under the same name, and downloading
# by name may return the old one. The newest is the one produced by the last attempt that ran the producing job.
# Usage: latest-artifact-id.sh <owner/repo> <run-id> <name>    (reads the artifacts JSON from stdin with --stdin)
set -euo pipefail
[[ $# -ge 3 ]] || { echo "usage: $0 <owner/repo> <run-id> <name> [--stdin]" >&2; exit 2; }
repo=$1 run=$2 name=$3
if [[ "${4:-}" == --stdin ]]; then json=$(cat); else json=$(gh api --paginate "repos/$repo/actions/runs/$run/artifacts?per_page=100" --jq '.artifacts[]' | jq -s '{artifacts: .}'); fi
id=$(jq -r --arg n "$name" '[.artifacts[] | select(.name == $n and (.expired | not))] | sort_by(.created_at, .id) | last | .id // empty' <<<"$json")
[[ -n "$id" ]] || { echo "::error::no unexpired artifact '$name' in run $run" >&2; exit 1; }
echo "$id"
