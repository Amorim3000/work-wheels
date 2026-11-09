#!/usr/bin/env bash
# Run ONCE, by the DevOps Master, from inside this folder. Needs: git, gh (GitHub CLI, `gh auth login`).
set -euo pipefail

OWNER="${1:?usage: ./setup-github.sh <github-user-or-org> <repo-name>}"
REPO="${2:?usage: ./setup-github.sh <github-user-or-org> <repo-name>}"

git init -b main
git add .
git commit -m "Initial repository skeleton"

gh repo create "$OWNER/$REPO" --private --source=. --push

# Branch protection on main: PR only, 1 approval, CI must pass (D1, D2, Q4)
# NOTE: private repos need GitHub Pro/Team/org for branch protection; classic API below.
gh api -X PUT "repos/$OWNER/$REPO/branches/main/protection" \
  -H "Accept: application/vnd.github+json" \
  --input - <<'JSON'
{
  "required_status_checks": { "strict": true, "contexts": ["backend"] },
  "enforce_admins": false,
  "required_pull_request_reviews": { "required_approving_review_count": 1 },
  "restrictions": null
}
JSON

# Add teammates and teaching staff (fill in usernames):
# gh api -X PUT "repos/$OWNER/$REPO/collaborators/<username>" -f permission=push
# gh api -X PUT "repos/$OWNER/$REPO/collaborators/<teacher-username>" -f permission=pull

# Tag at the end of each iteration: git tag iter1 && git push --tags
echo "Done: https://github.com/$OWNER/$REPO"
