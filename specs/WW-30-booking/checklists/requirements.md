# Specification quality checklist: WW-30

Status: reconciled 2026-12-15. Ticks represent documented input/implementation facts only; execution and independent review remain separate.

## Content quality
- [x] No implementation detail in the requirements beyond what ADR 0003 and the Jira design name (exclusion constraint, locks).
- [x] Written for reviewers, with plain-language decisions first.
- [x] Mandatory sections complete.

## Requirement completeness
- [x] No unexplained placeholders; open items are named pending decisions with owners.
- [x] Requirements are testable and measurable (boundaries given).
- [x] Success criteria are measurable and technology-agnostic where possible (SC-003 names SLO1).
- [x] Acceptance scenarios cover AC1-AC8 and name the extra scenarios not in Jira.
- [x] Edge cases identified.
- [x] Scope bounded; dependencies and owners named.
- [x] Every endpoint states 401/403/404/409/422 behaviour (contracts/rest-bookings.md).

## Quality of the design
- [x] Lock order named lock by lock, with the real implementations cited.
- [x] Concurrency, rollback, idempotency, time zones, tenant isolation covered.
- [x] No second mechanism for availability or quota.
- [x] PO directly confirmed approval of `spec.md` and `plan.md`; RQ-01/RQ-02/RQ-03/RQ-16 decisions are recorded with provenance in `ai-log.md`. WW-33 relocation Q2 is decided in PR #117; downstream code adoption is validated in an isolated composition.
- [ ] Official Figure 3.4 transitions confirmed: **fails**; the figure was not readable as text.
- [ ] Contracts with WW-29, WW-31, WW-87, WW-88, WW-91 confirmed: **fails**; ownership is fixed in the texts, but nobody has agreed to them yet (review-questions.md, last section).
- [x] Local PostgreSQL 18 T003 spike executed; see `postgresql-spike.md`. Production-role privileges still need deployment-specific verification.

## Test planning
- [x] Independent test design written; QA approval was reported by the PO. Scenarios have not been executed or imported to Xray.
- [~] RED/GREEN implementation exists for the core domain rules; full jqwik/PIT, PICT (T7) and axe/E2E (T8) execution status is tracked in `tasks.md`.
- [x] Xray mapping WW-108..WW-115 checked against the real Tests; gaps flagged; umbrella Tests to split named (traceability.md).
- [x] Test design exists and QA approval was reported by the PO; unresolved `pending_po` decisions and Xray corrections are tracked separately.
- [~] QA approval was reported by the PO; open product decisions and Xray oracle corrections remain.
