# Tasks: WW-103 — Repository & Development Foundations

**Input:** [spec](spec.md), [plan](plan.md), [integration](../../ENGINEERING-INTEGRATION.md). `[P]` = may run independently after prerequisites; `[USx]` maps scenario. All unchecked, including historical capabilities until reverified. Evidence required for completion.

## Phase 1 — Setup / common baseline
- [x] T001 Verify common start gate B, #67/#68 decisions and actual tests; record commands, versions, failures, baseline test counts and paths; do not start affected work on unresolved regression.
- [x] T002 Publish C1 command/report interface and exact file/section ownership to WW-104/77; collect #50 smoke/README/nav handoffs; approve any contract deviation before proceeding.

## Phase 2 — Foundational authority (blocks story completion)
- [x] T003 [P] [US1] Inventory `README.md`, `doc/content/`, `docs/`, `specs/README.md` and scripts; classify current/target/historical/authority; retain ADR/PDF history; identify #67/#68 doc deltas (FR-001/002).
- [x] T004 [US1] Create deterministic projection generator under `doc/tools/` and tests; reject wrong schema, missing/duplicate IDs, changed approved parameters without decision, missing references; generate `doc/content/requirements/product-baseline.md` from owner-reviewed export with revision/hash; capture repeatability and invalid fixture results (SC-001).
- [x] T005 [US1] Replace duplicate editorial entry pages with indexes; reconcile telemetry ACK table, architecture/current tests and implementation gaps; preserve original diagram/persona/history, fix MkDocs navigation and links; archive old scripts only after confirming official export; send traceability changes to WW-104 (SC-001).

## Phase 3 — US2 executable standards / isolation
- [x] T006 [P] [US2] Configure Java Spotless, TS ESLint/Prettier and Python Ruff, pinned compatible tools; commit tool/config changes, then mechanical normalization separately; compare tests/semantics, hand POM/package sections to owners (FR-005/007).
- [x] T007 [US2] Implement C1 Makefile targets and existing helper scripts; ensure locked installs, no echo-only success, no duplicate suites; verify `format` repeatability and negative lint/format in each language (SC-003).
- [x] T008 [US2] Parameterise `app/compose.yml`, Makefile, setup/dev scripts and E2E local env/support for independent project/ports/volumes/credentials; preserve V8 setup protections; ensure reset refuses deployment/unknown projects (FR-006).
- [x] T009 [US2] Start two concurrent isolated stacks from different worktrees; exercise auth and smoke, compare resource identities without secrets, reset one and verify other remains healthy; retain output (SC-004).

## Phase 4 — US3 native harness
- [x] T010 [P] [US3] Consolidate CONTRIBUTING DoD, AGENTS, CLAUDE native adapter, constitution, PR template and spec index. Check no contradictory command/policy duplication; references to approved sources (FR-003).
- [x] T011 [US3] Install/validate native Spec Kit and Superpowers in scratch then commit minimal versioned config; support Jira-key feature dirs, per-worktree active feature selection, native analysis; avoid branch changes caused by tool and no global pointer (FR-004).
- [x] T012 [US3] Consolidate `qa/README.md`, `qa/handoff-contract.md`, `qa/skills/` selective native discovery, origin/version/permissions and evidence format; least privilege, no secrets, no duplicate DoD; prove relevant skill discovery (FR-008).
- [x] T013 [US3] Run one bounded actual Claude Code pilot and one Codex pilot; demonstrate selected input, command and output, untrusted instruction rejection/scope boundary, handoff, known limitations; report NOT_RUN if unavailable (SC-002).

## Phase 5 — Polish / independent review
- [x] T014 Run clean-checkout canonical targets, strict docs and link check, compare baseline and post-normalization reports; verify original CI compatibility and no change to core assertions (SC-001/003/005).
- [x] T015 Update README bookmarks/links, docs snapshot index and specs index; retain checkpoint PDFs unchanged. Record PO review of generated projection; no competing source.
- [ ] T016 Prepare WW-103 PR with integration contract, exact SHA, actual evidence, independent AI review and unresolved blockers; Nuno reviews final revision with other PRs ready. Human merges only; revalidate main and transmit C1 final state. No Jira transition or approval by agent.

**Dependencies:** T001→T002; T003→T004→T005; T006→T007→T008→T009; T010→T011→T012→T013. T003/T006/T010 can proceed in parallel with owner coordination. T014–T016 require all applicable results. External export/native agent blockers may permit repo review but cannot satisfy missing success criteria.
