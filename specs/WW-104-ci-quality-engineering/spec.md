# Feature Specification: WW-104 — Continuous Integration & Quality Engineering

**Feature branch:** `WW-104-ci-quality-engineering`  
**Created:** 2026-11-27 | **Status:** Draft for approval | **Reviewer:** Nuno Costa  
**Input:** [WW-104](https://work-wheels-tqs.atlassian.net/browse/WW-104), [QA Manual](https://docs.google.com/document/d/1HB4ii1TJ6MBImGku_dC5Zhr6fEaaROFM1a77ji38e34/edit) §§2.3, 3, 4.2, 5, 6; A18/A21; B05–B12/B20–B24, H01–H03/H06. [Integration contract](../../ENGINEERING-INTEGRATION.md) C1–C3. No business features.

## User scenarios & testing

### US1 — Efficient trustworthy validation (P1)
As a developer, I can obtain one meaningful validation per revision and know exactly why a candidate passed or failed.

**Independent test:** compare equivalent baseline/candidate runs, exercise gate fixtures and genuine negative checks; inspect reports from actual CI.

1. Given a push/PR/main validation, when mandatory suites execute, then backend unit and integration/Cucumber run once each and Sonar consumes those outputs without rerun; frontend/simulator/tests/build/docs/lint/security run as applicable and retain evidence.
2. Given missing, empty, corrupt, wrong-SHA, skipped, failed or cancelled mandatory evidence, when the aggregate runs, then it cannot return success. Explicitly non-applicable checks have a reason and never appear as PASS.
3. Given a protected-main PR with failing mandatory checks or stale/missing approval, when merge is attempted, then GitHub blocks it; after correction, exact-head validation and independent approval permit merge. No failing commit is merged for demonstration.
4. Given a docs-only change versus a risk-relevant app PR, when E2E selection runs, then the former records N/A and the latter runs required browser tests; full E2E not on every build. Applicable release E2E must actually execute against the deployed candidate before promotion.

### US2 — Traceability and evidence (P1)
As QA reviewer, I can reconcile an approved acceptance criterion to the test, real execution and exact revision without mixing unrelated runs.

**Independent test:** use existing WW-25 AC1–AC8, WW-60–66/101, Test Plan WW-100 and historical execution WW-102; validate fixture negatives and live readback with authorised QA access.

1. Given Cucumber report from a known CI run, when importing, then verify repo/run/attempt/SHA, actual scenario outcomes, stable @REQ/@TEST mapping and existing Test/requirement/plan relation; reject unknown, ambiguous, empty or mismatched mappings before mutation.
2. Given a failed scenario or retry, when importing, then preserve failure outcome, verify per-Test readback and plan association, avoid duplicate Tests/executions through deliberate reconciliation and record uncertainty instead of claiming success.
3. Given a candidate, when viewing the Quality Passport, then all mandatory evidence and exact source identifiers are present; eligibility is deterministic, distinct from human review, story acceptance and release qualification.

### US3 — Demonstrable independent quality engineering (P2)
As QA engineer, I can evaluate test strength and AI contributions without making optional tools universal gates.

**Independent test:** bounded PIT/jqwik experiment on an existing approved invariant, independent AI review and human findings disposition; authorised advisory workflow pilot and matched harness comparison where feasible.

1. Given an approved current domain invariant, when property and mutation tests run, then they detect a genuine injected regression/mutation, produce reproducible seeds and reports, and document survivors/tool limitations without modifying the oracle to pass.
2. Given AI Review or Failure Triage explicitly requested, when the agent receives a sanitized diff/log and evidence, then it returns bounded advisory findings with SHA, reproduction and risk; no merge/gate write, deployment or unapproved secret access. Human dispositions separate.
3. Given actual contributor declarations and historical evidence, when QA reconciles the 34 course practices, then policy, implemented, demonstrated, pending and not applicable remain distinct; metrics are derived from real records with denominator, unknowns preserved.

## Requirements

- **FR-001:** CI on every push/PR, final integrated main separately; one backend Maven lifecycle per run, distinct unit/IT outputs, one scanner invocation for eligible run; preserve Testcontainers, Cucumber, ArchUnit, JaCoCo, locked npm build and simulator suite. Capture comparable timing and runner minutes; no efficiency by dropping tests.
- **FR-002:** Always-running aggregate `quality-gate` / `SonarQube quality gate`, explicit mandatory job set, report validations and no silent bypass; preserve security dependency scan every build, workflow lint, gate self-tests; validate report counts and per-suite coverage of required evidence.
- **FR-003:** Verify actual SonarCloud policy (new-code coverage ≥80%, duplication ≤3%, reliability/security/maintainability A, hotspots 100%, plus stricter active rules), gate wait and analysis identity; maintain fail-closed when credentials missing; overall/critical coverage/mutation goals are improvement targets, not extra universal gates. Verify small-change policy and negative control.
- **FR-004:** Version and verify protected-main ruleset, required aggregate check from correct app, strict up-to-date, one independent approval, stale dismissal, last-push approval, resolved threads, no bypass. Admin-controlled application; prove live enforcement rather than equating red CI with blocked merge.
- **FR-005:** Risk-based E2E (PR, manual/scheduled, release); explicit applicability, actual JUnit retained on success/failure, cleanup always. k6 scripts preserve benchmark guards; no full-domain SLO claim or arbitrary change to thresholds.
- **FR-006:** Deterministic exact-SHA Quality Passport per C3, native artifact/summary, explicit per-check applicability/required-for/status/evidence; preserve raw reports and links. No portal/database or AI-generated verdict; protect integrity across separate runs.
- **FR-007:** Authorised Xray preflight/import/readback with explicit source, existing Test keys and criterion links, Test Plan/Execution identity, outcome reconciliation and safe retries; no auto-create of unmapped tests, no guessed PASS. D07 intermediate merge allowed; story acceptance requires exact-main mandatory passing evidence and Xray readback.
- **FR-008:** Small risk-relevant PIT/jqwik pilot, existing approved domain semantics and independent oracle; retain negative results. Provide reusable method, not an artificial implementation of future stories. A small axe pilot on existing journey where applicable, critical/serious failures must be addressed before qualification. ZAP risk-based authorised isolation, not arbitrary public scanning.
- **FR-009:** Independent AI review required for functional PRs and human teammate approval for every PR; explicit advisory AI Review/Failure Triage pilot if access approved. Least privilege, sanitized inputs, bounded budget, no uncontrolled write/auto-merge; external absence recorded NOT_RUN. Measure matched harness pilot with comparable conditions; no causal claim from a small sample.
- **FR-010:** Produce audit handoff to Nuno for 34-practice matrix, real per-member declarations, review findings dispositions and story traceability; preserve historic WW-55/56/72 evidence. QA Manual remains editorial authority; no invented data or Jira closure. Maintain actual CI/security/Xray/runbook instructions and CI badge/failure notification evidence.

**Key entities:** Validation run (repo, checked SHA, event, attempt); gate requirement; report; Passport; Xray mapping and execution; finding/disposition; risk pilot record.

## Success criteria

- **SC-001:** Actual equivalent run demonstrates unit=1, IT=1, scanner=1 where required; all expected reports exist and suite counts do not regress without justification; capture elapsed/runner cost before/after. FR-001/002.
- **SC-002:** Negative fixtures for omitted job, skipped/cancelled/failed status, zero tests, empty Cucumber, unknown result, absent JaCoCo/report, mismatched SHA and scanner failure all block mandatory eligibility. Positive control passes. Actual live ruleset readback and blocked merge evidence. FR-002–004.
- **SC-003:** App PR E2E passes/blocks as applicable, docs-only explicit N/A; report retained and cleanup proven; release check contract consumable by WW-77. FR-005/006.
- **SC-004:** Passport links real evidence at exact SHA/run/attempt and flags absent Xray/release evidence accurately; WW-25 mapping and individual Test Run/plan association verified live, including failure and retry handling with no duplicate Test. FR-006/007.
- **SC-005:** PIT/jqwik pilot reports seed, mutant detection/survivors, independent test rationale; applicable axe report and actual review/finding evidence; bounded AI review/triage and matched evaluation if authorised. External blocker recorded, not adoption. FR-008/009.
- **SC-006:** Nuno receives evidence matrix gap reconciliation, actual member declarations/dispositions or explicit missing owners, CI docs and review-ready PR. No WW-25 Done claim or fabricated course compliance. FR-010.

## Edge cases / scope

PR head versus tested merge commit; stale rerun attempts; fork/untrusted workflow and absent secrets; cancelled or superseded run; Sonar small-change exclusion; tag mapping scenario outlines and multiple examples to one Test (explicit aggregation, never mask failures); Xray network timeout after import; E2E failure on #68; old WW-102 belongs to another SHA; report artifact expiry. Course PM5/T1–T4/Q1–Q4/Q6/D1–D2/AI3/AI5 and AI7 pilot; T5 business k6 remains story-dependent. No delivery graph ownership other than C2 validation, no business changes, no live admin actions without explicit owner approval. Nuno/PO own acceptance.
