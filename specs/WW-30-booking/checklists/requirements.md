# Specification quality checklist: WW-30

Status: Draft / Pending independent approval; approver: none. Ticked only where the text supports it; nothing was executed.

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
- [ ] Requirements approved: **fails**; RQ-01, RQ-02, RQ-03, RQ-16 and the developer contracts (A1, A5, ports, alternatives) are pending.
- [ ] Official Figure 3.4 transitions confirmed: **fails**; the figure was not readable as text.
- [ ] Contracts with WW-29, WW-31, WW-87, WW-88, WW-91 confirmed: **fails**; ownership is fixed in the texts, but nobody has agreed to them yet (review-questions.md, last section).
- [ ] PostgreSQL assumptions (I1, `btree_gist` privilege) verified: **fails**; spike planned (nothing run).

## Test planning
- [x] Independent test design written; QA approval of the oracles still required before implementation.
- [ ] RED/GREEN for BR1, BR2, BR3, BR22 (QA Manual T6); PICT (T7); axe (T8): **planned only**, nothing written or run.
- [x] Xray mapping WW-108..WW-115 checked against the real Tests; gaps flagged; umbrella Tests to split named (traceability.md).
- [x] Test design exists (`test-design/`, independent, **designed only**); its oracles are **not approved** and some need re-approval (test-design/README.md).
- [ ] Oracles approved by QA: **fails**; pending QA and the `pending_po` items.
