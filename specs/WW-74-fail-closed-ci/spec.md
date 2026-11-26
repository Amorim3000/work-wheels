# WW-74 P0-C Fail-closed CI

Jira: WW-74. Stacked on PR #43 (WW-25). Out of scope: ruleset/protected main (WW-73), Spotless/ESLint (WW-75).

## Acceptance criteria

1. Given any required CI job ended `failure`, `cancelled` or `skipped` (or reported nothing), When `SonarQube quality gate` runs, Then it exits 1.
   Evidence: `.github/scripts/test-quality-gate.sh` (also CI job `Quality gate self-test`).
2. Given a workflow file under `.github/workflows/`, When `Workflow lint (actionlint + zizmor)` runs, Then any actionlint or zizmor finding fails the job and the gate (`needs`).
3. Given any `uses:` of a third-party action, Then it is pinned to a 40-char commit SHA with a `# vX.Y.Z` comment (zizmor `unpinned-uses` enforces it), and Dependabot `github-actions` keeps the pins updated.
4. Given any workflow, Then top-level `permissions` is `contents: read`; wider scopes only at job level where required (Pages deploy), checkouts use `persist-credentials: false`.
5. Given the README, Then the CI badge shows the `main` branch status.
6. Given open Dependabot PRs #42, #44-#47, Then the PR description holds a triage table; none merged or closed.

## Plan and tasks

- [x] Pin actions to SHAs, resolved and verified with `gh api`; `persist-credentials: false`.
- [x] Move gate logic to `.github/scripts/quality-gate.sh` plus self-test.
- [x] Add `workflow-lint` and `quality-gate-selftest` jobs to the gate `needs`.
- [x] README badge, `doc/content/development/ci.md`.
- [ ] Triage table in PR; confirm green CI on the PR.
