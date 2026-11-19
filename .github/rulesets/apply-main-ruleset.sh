#!/usr/bin/env bash
# Repository ADMIN only (WW-58). Creates or updates the `main` ruleset and turns off auto-merge.
# Dry run by default: prints what it would send. `--apply` performs the writes.
# Needs: gh authenticated with admin on the repository, jq.
# INCLUDE_SONAR=false drops the SonarQube check ONLY until Sonar is provisioned; record that as an explicit exception.
set -euo pipefail

REPO="${REPO:-Amorim3000/work-wheels}"
FILE="$(dirname "$0")/main.json"
BODY="$(jq --arg inc "${INCLUDE_SONAR:-true}" \
  '(.rules[] | select(.type=="required_status_checks").parameters.required_status_checks) |=
   (if $inc == "false" then map(select(.context != "SonarQube quality gate")) else . end)' "$FILE")"
NAME="$(jq -r .name "$FILE")"
ID="$(gh api "repos/$REPO/rulesets" --jq ".[] | select(.name==\"$NAME\") | .id")"

if [ "${1:-}" != "--apply" ]; then
  echo "DRY RUN (nothing sent). Would $([ -n "$ID" ] && echo "PUT ruleset $ID" || echo "POST a new ruleset") on $REPO with:"
  echo "$BODY"
  echo "and: gh api -X PATCH repos/$REPO -F allow_auto_merge=false"
  exit 0
fi

if [ -n "$ID" ]; then
  echo "$BODY" | gh api -X PUT "repos/$REPO/rulesets/$ID" --input -
else
  echo "$BODY" | gh api -X POST "repos/$REPO/rulesets" --input -
fi
gh api -X PATCH "repos/$REPO" -F allow_auto_merge=false --silent

echo "--- verification (paste into the evidence record)"
gh api "repos/$REPO/rules/branches/main" --jq '.[] | [.type, .ruleset_source] | @tsv'
gh api "repos/$REPO/rulesets" --jq '.[] | [.id, .name, .enforcement] | @tsv'
gh api "repos/$REPO" --jq '{allow_auto_merge, default_branch}'
