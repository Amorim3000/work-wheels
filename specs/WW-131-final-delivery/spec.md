# WW-131 — Final delivery on the DETI VM

**Owner** Francisco Correia (DevOps) · **Branch** `WW-131-final-delivery` → `main` · **One PR**
**Prepared** 2026-12-21 · **Status** Proposed technical scope. VM unavailable. No approval or deployment claimed.

## Outcome

Make a trusted push to main produce a verifiable release even when there is no VM. Prepare the same release for automatic deployment to staging through a GitHub Actions self-hosted runner, controlled qualification and human promotion to demo. Produce evidence usable by QA without rewriting the team's reports. Implement the repository side in this PR. No VM access, remote rollout or policy change is required to finish that work.

### Read first

- [WW-131](https://work-wheels-tqs.atlassian.net/browse/WW-131) including Implementation details. The issue text was unavailable when drafting. Reconcile scope before implementation. This document proposes acceptance tests, it does not represent a Jira export. Record access gaps and isolate disagreements. Continue independent technical work.
- [Product Specification](https://docs.google.com/document/d/18p4Uql2_2QI4oAJW3QtpVEb1s9XcJhCKSQe9QsCZ5wk/edit) §4.2 and Appendix C.4 (20 December), [QA Manual I5](https://docs.google.com/document/d/1pk6avKXwXixY2oFsnq31O88akmcvGH-KMkrFohSYmrk/edit) §§1, 4, 5 and 6 (19 December), assignment §§5–8, TP07 slides on self-hosted delivery and smoke tests.
- [Agent rules](../../AGENTS.md), [contribution rules](../../CONTRIBUTING.md), [ownership](../../doc/content/development/information-ownership.md), [contracts C1–C5](../../ENGINEERING-INTEGRATION.md), [WW-77](../WW-77-delivery-seed/spec.md), [deployment runbook](../../doc/content/development/delivery-rollback.md), [load evidence](../../doc/content/qa/slo-and-load.md) and ADRs 0015, 0017 and 0019.
- [Execution plan](plan.md), [acceptance tests](acceptance.md), [ordered work](tasks.md) and [repository labels](../../.github/labels/README.md).

### Baseline to recheck

At [7f5dd3ae](https://github.com/Amorim3000/work-wheels/commit/7f5dd3ae6160335fc8876b7c0f3f5d21e53407ed), [CI 50705648917](https://github.com/Amorim3000/work-wheels/actions/runs/50705648917) passed the aggregate gate. E2E was explicitly inapplicable on push. The entire Delivery call was skipped, as in [50677078718](https://github.com/Amorim3000/work-wheels/actions/runs/50677078718). The staging variable only guards the stage job inside the callable workflow. Turning it on cannot explain or repair a skipped caller. Confirm the cause, including implicit status checks on transitive dependencies. Do not equate that observation with a confirmed root cause.

## Scope and priorities

| ID | Priority | Required outcome | Evidence |
| --- | --- | --- | --- |
| FR01 | P0 | A trusted, non-cancelled main push with a successful aggregate gate starts delivery even when E2E is legitimately N/A. PRs, forks, tags, dispatches, other branches and invalid or failed inputs cannot publish. | AC01–02 · D1, D2, D4, Q2 |
| FR02 | P0 | Verify the exact Quality Passport. Build backend, frontend and simulator once each, publish commit-tagged GHCR images, scan by digest, retain SBOMs and a verified release manifest. A failed stage never rewrites validation history. | AC02–03 · Q3, Q6, D4 |
| FR03 | P0 | With the VM off, no self-hosted job is scheduled, no host secret is read and no release is qualified. With staging enabled later, run a trusted deployment by digest on the designated VM only. | AC03–04 · D3, D4 |
| FR04 | P0 | Provide a deterministic preflight, safe first boot, backup, smoke, isolation and schema-aware recovery. Demonstrate using disposable fixtures before any live use. | AC05–06 · D3, D4 |
| FR05 | P0 | Prepare representative synthetic accounts, fleet, MQTT telemetry, test payments and a remote browser journey. Distinguish the demo inventory, search workload and telemetry workload. | AC07–08 · D4, T4 |
| FR06 | P0 | Supply reproducible qualification commands and evidence for all eight agreed SLOs. Focus on the search-to-book flow. Preserve the QA-owned scripts and thresholds. | AC09 · T5, T10 |
| FR07 | P1 | Make Prometheus, Grafana, Loki, Alloy, Alertmanager and probes usable with the deployed release. Validate SLO alerts and their resolution using synthetic series. | AC10 · D6 |
| FR08 | P1 | Support a human promotion of the exact qualified staging candidate to an isolated demo environment. Recheck identity at promotion time. | AC11 · D5 |
| FR09 | P1 | Give QA a small, sanitised, revision-specific evidence index. Link existing results and identify missing proof, including Sonar, Xray and AI review records. | AC12 · Q1–Q6, PM5, AI3, AI5 |
| FR10 | P2 | Provide labels for GitHub PRs/issues, separately from runner routing. Provide accurate bookmarks, a VM activation checklist and a short demonstration script. | AC13–14 · reporting |

## Boundaries

1. Work only on this branch in an isolated worktree. No edits to teammates' branches, open PRs, worktrees, Docker projects, stash, Jira, Xray, Google Docs, PDFs, human decision logs or business code. Do not integrate WW-31 from its temporary base. Never pull pending product branches into this PR.
2. Respect ownership in C1–C5. Limit changes in `ci.yml` to the delivery caller and strictly necessary delivery-specific checks. Preserve required job names, risk selection, the aggregate gate, branch protection, thresholds, scan policy, existing script interfaces and the Passport producer. No new required checks without owner agreement.
3. Reuse WW-77/WW-104 instead of duplicating pipelines. Prefer deployment-side adapters, configuration and contract tests. WW-84 owns wider monitoring/load work. Check its current scope, reuse existing resources and leave a precise handoff for overlapping changes. If a necessary edit is owned elsewhere, propose the smallest patch in the handoff and continue unblocked tasks.
4. Refresh the list of open PRs before editing shared paths. At drafting, #176 changes README and QA projections, #178 changes the AI log, #177/#180/#181 change product and tests. Protect their paths. Link the final evidence via a dedicated page. Only add an isolated README hunk when clear of active edits and allowed by its owner.
5. The public repository makes a persistent privileged runner unsafe without enforced isolation. Labels and environment reviewers alone are insufficient. Keep the runner offline until the operator verifies trusted-workflow restrictions and isolation. See [GitHub runner guidance](https://docs.github.com/en/actions/reference/security/secure-use#hardening-for-self-hosted-runners).
6. The agent may prepare code, run disposable tests and open or update this one PR. No registration of a live runner, edits to remote settings, live label writes, deployment, promotion, remote load, fault injection, approval, merge or tag creation. A human owns these actions. Follow D05/D16 if scope expands into a business feature. Never invent sign-off.

## Two completion milestones

**Ready for human review, without VM.** FR01–10 have repository changes or verified existing coverage, tests and a reproducible procedure. The PR reports actual local and hosted results, scope gaps and the pending live checklist. Keep it draft if required checks fail or critical design issues are unresolved. Missing VM access alone does not block review of offline readiness.

**Operationally demonstrated, after human integration and host access.** Only real successful artifacts count. A trusted main run produces the three images and manifest. The VM deploys the same digests, smoke and remote checks pass, and evidence is linked to that revision. Only a qualified candidate can be promoted. Record late evidence in run artifacts and handoff links for the report owner without a second WW-131 PR. A missing measurement remains NOT_RUN. Do not award D4, D5, D6 or T5 from configuration alone.
