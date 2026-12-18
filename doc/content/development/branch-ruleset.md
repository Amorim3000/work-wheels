# Branch ruleset for `main`

!!! warning "Status on 2026-11-19: not configured"
    `GET /repos/Amorim3000/work-wheels/rulesets` returned `[]`, `GET .../branches/main/protection` returned 404 and `branches/main` reports `protected: false`. Direct pushes to `main` are currently possible. The account used to prepare this change has push but **not admin** (`permissions.admin=false`), so the ruleset could not and was not applied. Applying it is a human admin action.

## What the ruleset enforces

Definition: `.github/rulesets/main.json` (targets the default branch, no bypass actors).

- Pull request required; no direct pushes.
- At least 1 approving review, stale approvals dismissed on new pushes, the person who pushed last cannot be the approver (independent human review), conversations resolved.
- Required status checks, strict (branch up to date), exact name: `SonarQube quality gate`, the single aggregate job that fails closed unless every other required job (unit, integration, frontend, docs, security, workflow lint) succeeded. Bound to the GitHub Actions app (id 15368) so another app cannot satisfy them.
- No force push (`non_fast_forward`) and no branch deletion.
- No auto-merge: this is a repository setting, switched off by the apply script (`allow_auto_merge=false`; it is already `false` today).
- Agent or Codex review findings are **advisory**: they are not required checks and do not count as the approving review. Only a human approval does.

A skipped required check counts as passing on GitHub, so the aggregate job `if: always()` is what turns a skipped upstream job into a failure; keep it that way. The Sonar job skips only on non-`main` pushes (which no longer trigger CI), never on pull requests.

## Admin commands

```bash
# 1. read-only check of the current state
gh api repos/Amorim3000/work-wheels/rulesets
# 2. dry run (default): prints the JSON it would send
.github/rulesets/apply-main-ruleset.sh
# 3. apply (admin only). Until SonarQube exists you may drop its check as a recorded exception:
#    INCLUDE_SONAR=false .github/rulesets/apply-main-ruleset.sh --apply
.github/rulesets/apply-main-ruleset.sh --apply
```

The raw equivalents are `gh api -X POST repos/Amorim3000/work-wheels/rulesets --input .github/rulesets/main.json` (create) or `-X PUT .../rulesets/<id>` (update), then `gh api -X PATCH repos/Amorim3000/work-wheels -F allow_auto_merge=false`.

The check names only exist in the picker after each workflow has run once on the repository; they match the job names in `ci.yml`. Rulesets on a private repository can need a paid plan for the owner; if the API answers 403 "Upgrade to GitHub Pro", that is the blocker, the same one that affects GitHub Pages.

## Evidence still to be captured by a human

| Item | Value |
| --- | --- |
| Admin who applied the ruleset | _pending_ |
| Date and ruleset id | _pending_ |
| Output of `gh api repos/Amorim3000/work-wheels/rules/branches/main` | _pending_ |
| Attempted direct push to `main` rejected (screenshot or log) | _pending_ |
| Human approval of the first PR merged under the ruleset | _pending_ |
