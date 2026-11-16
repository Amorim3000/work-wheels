# Contributing

1. Pick a Jira story, confirm its key and acceptance criteria; use `<JIRA-KEY>-short-description` as the branch name. Until Jira is available, use an explicit `chore/` branch and mark the missing association.
2. Branch from the current integration target (currently the architecture branch until it reaches main).
3. Keep commits focused; include the Jira key when assigned. Open a PR with the template; do not push directly to main.
4. Verify unit + integration phases, frontend build and strict MkDocs locally.
5. Add Gherkin acceptance scenarios and test evidence for business features; add Xray Test links when configured.
6. An independent human review and required CI checks are prerequisites for merging.

## Code conventions

- Java 21, constructor injection, layered modules; domain rules live outside controllers.
- Time-dependent code uses an injected `Clock`.
- Prefer small files and predictable error contracts.
- Do not weaken tests, bypass gates, commit real private data or expose credentials.

## Review checklist

- [ ] Jira key / rationale and traceability
- [ ] Acceptance criteria documented and testable
- [ ] Unit, integration and (where needed) Gherkin scenarios updated
- [ ] No new secret, vulnerability or data isolation risk
- [ ] Changes to architecture documented in an ADR when warranted
- [ ] CI and required quality gates green; human approval obtained
- [ ] AI-generated edits reviewed line by line, with their contribution declared in the QA Manual
