# WW-29 — implementation and closeout tasks

Status: implementation is prepared locally for human review. Checkboxes represent completed work or executed evidence only. Independent approval, Xray, Jira changes, the WW-84 performance run and merge remain external. The implementation reuses the shared WW-30 availability and quota logic at dependency SHA `14ca32b6986d1dd5384eeb7d38910f9a7179ff0a` and adds no second availability algorithm.

## Requirements, decisions and dependencies

- [x] Reconcile the local spec with the PO decisions recorded on PR #122, including no per-department vehicle-type eligibility in the MVP.
- [x] Record unresolved provisional choices in [autonomous-decisions.md](autonomous-decisions.md).
- [x] Build and validate against an isolated dependency composition without changing the WW-30 checkout or branch.
- [ ] Independent human approval of the spec, plan and QA oracle package.
- [ ] PO review each provisional decision AD-29-01 through AD-29-04; Francisco/IAM and QA validate the fleet read and role gate (RQ-09/RQ-10).
- [ ] XD-14 owners approve the `MAX_DURATION` amendment (RQ-07); PO corrects AC5's "end before start" wording (RQ-06).
- [ ] Reconcile the stale WW-29 acceptance wording and dependency direction in Jira; this session is not authorized to mutate Jira.

## Availability rules, reads and agreement

The rules and booking-time recheck are WW-30-owned and remain implemented once in its shared API.

- [x] Run the shared availability unit suite and property checks: interval/buffer, battery boundaries, freshness, selection and eligibility.
- [x] Generate pairwise and 3-way PICT suites with the recorded Microsoft PICT revision; execute their rows against an independent oracle and the shared evaluator.
- [x] Execute ten jqwik properties over overlap, time translation, monotonicity, buffer boundary, duration shrink, tenant invariance, order independence, battery semantics and read repeatability (4,900 generated checks total).
- [x] Exercise search/booking agreement, sound next-start and other-hub alternatives, quota precedence and no-write behavior in the isolated integration composition.
- [x] Exercise an application-role negative RLS control with no tenant scope; confirm the role has neither superuser nor `BYPASSRLS` privileges and the availability fleet read returns no rows.
- [x] Exercise cross-organization vehicle/alternative non-disclosure and identical 404 bodies for foreign and unknown hubs.

## HTTP contract, validation and inventory regression

- [x] Implement the read-only `GET /api/v1/availability` route, `Cache-Control: no-store`, safe Problem Details and low-cardinality outcome metrics.
- [x] Verify validation for malformed/missing values, unknown type, duration 0/120/121, past start, the 30-day horizon, offset requirements and aggregated field errors before hub lookup.
- [x] Verify employee access and negative controls for anonymous, technician, client-manager and no-active-membership callers.
- [x] Restore the inventory regression test with a valid client-manager membership fixture; verify `/api/v1/vehicles` returns the same body when availability search parameters are supplied.
- [x] Verify stale telemetry handling, turnaround boundary, same-organization alternatives and that search creates no booking.
- [ ] QA approves the corrected characterization and creates the real WW-44/Xray cases.

## Employee page and accessibility

- [x] Implement the employee search form, advisory text, battery status, field errors, empty results and alternative retry.
- [x] Hand off only the exact searched hub/type/start/duration. If inputs change, hide stale actions and ask for a new search.
- [x] Run frontend tests, TypeScript and production build.
- [x] Run the availability Playwright flow with axe, including stale-result invalidation and booking handoff (3/3 WW-29 E2E cases pass in isolated Compose; final full-suite result is recorded in `handoff.md`).
- [ ] QA validates journey length against SLO8 and approves the page/oracles.

## Observability, performance and evidence

- [x] Add low-cardinality search outcome counters and an alternatives timer; verify meters through integration assertions.
- [x] Update the k6 search step and local SLO2 documentation to target `/api/v1/availability`; verify JavaScript syntax.
- [ ] Run `EXPLAIN (ANALYZE, BUFFERS)` against the approved WW-84 10,000-booking dataset and request any evidence-based index change from WW-30.
- [ ] Run the approved SLO2 k6 workload against WW-84's 60-vehicle/10,000-booking dataset and archive raw evidence. No threshold result is claimed here.
- [x] Record only real local executions and separate exact-branch checks from isolated-composition checks in [handoff.md](handoff.md).

## Final verification and handoff

- [x] Run `make format`, `make lint`, `make frontend-build`, `make docs-build`, PICT generator tests and PICT-vector/jqwik unit tests.
- [x] Rerun the expanded WW-29 integration suite (17/17), PICT/jqwik unit tests and PIT after the final coverage changes; record the exact latest mutation result in the handoff.
- [x] Run final `make verify` on the exact branch and an equivalent full verification on a valid composition without WW-29; compare outcomes. The full composition has the same 18 failures and 1 error as the 1,010-test control, with no WW-29 failures.
- [x] Complete an independent AI review, disposition actionable findings locally and rerun their affected tests; human review is still required.
- [x] Maintain this task map, the checkpoint, AI log, autonomous-decision register and QA handoff.
- [ ] QA splits WW-44, creates the Xray Test keys, imports the integrated execution and confirms the corrected oracles.
- [ ] PO/QA accept the story and a human reviewer approves any merge. No push or merge is performed by this task.
