# Tasks: WW-77 — Continuous Delivery & Observability

**Input:** [spec](spec.md), [plan](plan.md), [integration](../../ENGINEERING-INTEGRATION.md). `[P]` = parallelisable after prerequisites. Reuses PR #50; `(repo-side)` = implemented and tested on the branch, no live environment. T002, T015–T020 stay open: handoffs, WW-103/104 integration, Nuno review and every live-environment task (VM, runner, TLS, secrets, real deploy/rollback/alert/promotion) are HUMAN_BLOCKED or pending, not claimed.

## Phase 1 — Baseline and reconciliation
- [x] T001 (repo-side) Confirm B after #67/#68 resolution; save #50 original head/reference, inspect current diff and merge/rebase safely; inventory preserve/extract/rework per changed file and V8 interactions. No product changes or blind force-push (FR-001).
- [ ] T002 Send #50 Makefile smoke/README/nav patches to WW-103, CI doc/validation sections to WW-104; agree C3 fixture, C4 callable inputs, C1 smoke and release E2E interface; keep only owned scope. Record unresolved shared hunks for final serial integration.

## Phase 2 — US1 immutable delivery
- [x] T003 (repo-side) [US1] Move #50 `delivery-*` jobs into callable `.github/workflows/delivery.yml`; verify trusted main caller and C3 artifact SHA/run/attempt; no privileged PR/dispatch path; preserve pinned actions and scope permissions. Test invalid inputs and gate failure (FR-001).
- [x] T004 (repo-side) [US1] Preserve Buildx GHCR publish, generate C4 release manifest for 3 immutable digests, SBOM, release-by-digest Trivy; validate failed/missing scan blocks, shared ignore policy, rerun and artifact identity; minimise preventive duplicate scans in `image-scan.yml`; attest only if supported (SC-001).
- [x] T005 (repo-side) [US1] Implement staging preflight before host mutations, serial deployment and real smoke with C1 explicit URL; disabled flag NOT_RUN, missing prerequisites fail, preserve no-cancel active delivery. Render overlays, mock negative controls (FR-003).
- [x] T006 (repo-side) [US1] Implement qualification record tied to actual deployed digest, applicable remote E2E/security/SLO/risk evidence and scope; reject stale/mismatched/failing/missing results; no future capability claim (FR-004).
- [x] T007 (repo-side) [US1] Implement same-digest promotion workflow from trusted main with independently approved manifest and verified native environment/authorisation path; no rebuild, no unsafe fallback. Negative tests for missing approval/evidence and newer candidate (FR-004).

## Phase 3 — US2 secure infrastructure and seed
- [x] T008 (repo-side) [P] [US2] Extend deployment overlays/config/scripts for isolated stage/demo, TLS ingress/internal ports, credentials, broker ACL/client IDs, DB role and SMTP; document capacity/ADR 0015 topology discrepancy, require reviewed decision if changed (FR-005).
- [x] T009 (repo-side) [US2] Test Compose rendering and simultaneous environments, no state/secret/port leakage, authorised MQTT works and unauthorised pub/sub fails, RLS non-bypass proof, synthetic SMTP and HTTPS health; no secret disclosure (SC-002).
- [x] T010 (repo-side) [P] [US2] Reconcile `SyntheticDataset`, loader/FleetApi and support tests with B/V8; exact fixture manifest/tenant/active counts, fictional labels, same-seed repeat, mismatch safety, enforce single instance or prove atomic path. Preserve approved registration state/activation semantics (FR-006).
- [x] T011 (repo-side) [US2] Test clean fixture, rerun, different seed/foreign owner/type/attribute mismatch and V8 defaults; distinguish 4 hub labels from actual hubs; document separate telemetry-100/search-60/10k profiles, forbid invalid benchmark PASS (SC-004).
- [x] T012 (repo-side) [US2] Implement last-deployed vs qualified tracking, backup verification and migration-compatible rollback/recovery; test missing prior manifest, incompatible migration and failed deployment remains failed; runbook with safe restore steps (FR-007).

## Phase 4 — US3 monitoring
- [x] T013 (repo-side) [P] [US3] Add Micrometer registry and accurate existing telemetry/health metrics; minimal Prometheus/Grafana/Alertmanager and Alloy/Loki config with protected endpoints, structured redacted logs, resource/retention limits and external probe; no business KPI or tracing stack (FR-008).
- [x] T014 (repo-side) [US3] Test config and alert rules; real-stack local rehearsal of scrape/dashboard/logs, bounded authorised broker outage and recovery; record actual data and missing routing/probe dependencies (SC-006).

## Phase 5 — combined validation / live dependencies
- [ ] T015 Before either dependency merges, prepare initial #50 review-ready owned diff with provisional C3 fixtures and clearly identified pending call-site; Nuno reviews all three prepared PRs together. Then rebase on merged WW-103 and WW-104; resolve POM/format/test-support/Compose overlaps, reapply semantic #50 diff, add C4 sole call-site in `ci.yml`, final nav if needed, update obsolete PR description and WW-77 specs; verify complete graph and C3 consumer against real artifact (SC-001).
- [ ] T016 Run C1 verify, selected E2E, seed IT, actionlint/zizmor, compose configs, manifest/scan/promotion/preflight/recovery negative tests; independent AI review; prepare exact-head evidence and blockers for Nuno review of all three PRs. Human merge only after gate/review (FR-009).
- [ ] T017 [HUMAN] Authorised DevOps provisions VM, restricted runner, GHCR, DNS/TLS/ingress, stage/demo env/secrets, backup/alert routing, verifies capacity and plan capabilities. Confirm scoped baseline qualification approval if future domain SLO NOT_RUN. No secret values in Git/logs.
- [ ] T018 After authorised merge/main run, verify real images/scans, automatic staging deploy and smoke, environment/security checks and actual qualification record (SC-001/002). If disabled/blocked, do not mark delivered.
- [ ] T019 With owner approval, exercise controlled stage failure and compatible rollback/restore; verify new candidate stage qualification, alert notification/clear and log/metric evidence (SC-005/006). Incompatible migration recovery documented/tested isolated, no demo fault injection.
- [ ] T020 Human approves and promotes the same qualified digests; verify demo health/reachability and isolation, record approvals/manifest/digest equality, preserve evidence and prior release. Handoff to Nuno/PO; no Jira transition by agent (SC-003; FR-009).

**Dependencies:** T001→T002; T003→T004→T005→T006→T007; T008→T009, T010→T011, T012, T013→T014 may run in parallel after contract freeze. T015 after WW-103/104 merges, T016 final review, T017 external setup may run concurrently with implementation only with explicit authorisation, T018–T020 after trusted main and actual access. All applicable success criteria require live evidence, not merely checked-in mechanisms.
