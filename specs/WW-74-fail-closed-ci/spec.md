# WW-74 P0-C Fail-closed CI

Jira: WW-74. Stacked on PR #43 (WW-25). Out of scope: ruleset/protected main (WW-73), Spotless/ESLint (WW-75).

## Acceptance criteria

1. Given any required CI job ended `failure`, `cancelled` or `skipped` (or reported nothing), When `SonarQube quality gate` runs, Then it exits 1. Given a malformed or duplicated `name=result` argument, Then it exits 2.
   Evidence: `.github/scripts/test-quality-gate.sh` (also CI job `Quality gate self-test`); the gate reads every job in `needs` from `toJSON(needs)`.
2. Given a workflow file under `.github/workflows/`, When `Workflow lint (actionlint + zizmor)` runs, Then any actionlint or zizmor finding fails the job and the gate (`needs`).
3. Given any `uses:` of a third-party action, Then it is pinned to a 40-char commit SHA with a `# vX.Y.Z` comment (zizmor `unpinned-uses` enforces it), and Dependabot `github-actions` keeps the pins updated.
4. Given any workflow, Then top-level `permissions` is `contents: read`; wider scopes only at job level where required (Pages deploy), checkouts use `persist-credentials: false`.
5. Given the README, Then the CI badge shows the `main` branch status.
6. Given a HIGH or CRITICAL vulnerability without a fixed version, When `Security scan` runs, Then it fails unless accepted with a reason and expiry in `.trivyignore.yaml` (QA Manual §3.4; `ignore-unfixed` removed).
7. Given open Dependabot PRs #42, #44-#47, Then the PR description holds a triage table; none merged or closed.

## Plan and tasks

- [x] Pin actions to SHAs, resolved and verified with `gh api`; `persist-credentials: false`.
- [x] Move gate logic to `.github/scripts/quality-gate.sh` plus self-test.
- [x] Add `workflow-lint` and `quality-gate-selftest` jobs to the gate `needs`.
- [x] README badge, `doc/content/development/ci.md`.
- [x] Human review findings: argument validation, `toJSON(needs)`, Trivy policy, Sonar concurrency per PR (see PR and AI log).
- [ ] Triage table in PR; confirm green CI on the PR.
- Follow-up (Jira): avoid running backend unit/integration tests up to three times per PR (needs Sonar to reuse the integration job's compiled classes and JaCoCo report).
