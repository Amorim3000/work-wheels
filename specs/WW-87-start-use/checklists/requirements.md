> Status: **Draft / Pending independent approval. Approver: none.** A ticked box means the document does it, not that anyone approved it.

# Specification Quality Checklist: WW-87 — Start a trip

**Purpose:** validate completeness and quality before planning/implementation. **Created:** 2026-12-13. **Feature:** [spec.md](../spec.md). Honest state: a ticked box means the document does it, not that anyone approved it.

## Content quality
- [x] No implementation detail in spec.md beyond what is a business-visible rule (flows and names of states are labelled [ENG])
- [x] Focused on user value and business need
- [x] Written for reviewers, not only developers (glossary of money words)
- [x] All mandatory sections completed

## Requirement completeness
- [x] No unexplained placeholders; open points are named pending decisions with owners (`review-questions.md`)
- [x] Requirements testable and unambiguous (Given/When/Then for AC1–AC8)
- [x] Success criteria measurable (SC-1..SC-5)
- [x] All acceptance scenarios defined and mapped 1:1 to Jira AC1–AC8
- [x] Edge cases identified (deadline instant, slow Stripe, withdrawal, deactivation, expiry)
- [x] Scope clearly bounded (in / out / not built by decision)
- [x] Dependencies and assumptions identified (cross-story CS-1..CS-7)
- [ ] Jira AC text lacks (unticked: still open): definition of "hasn't been returned yet", refusal HTTP status, `Idempotency-Key` for immediate use, behaviour of a retry after a refusal — added as proposals (Q-13, Q-20, Q-05, research R-04), not changed in Jira
- [ ] D-12, D-15, D-17 text not available (UNKNOWN); relied on quotations in the register
- [ ] Figure 3.4 not readable as text (UNKNOWN beyond named states)

## Feature readiness
- [x] Every FR has acceptance coverage or an engineering test (traceability §3); the 132 designed scenarios are assigned to Tests in traceability §2
- [x] User scenarios cover the primary flows and the failure flows
- [x] Contracts split by owner (booking, billing, fleet) with approval state
- [ ] Approved by an independent reviewer (no; "Draft / Pending independent approval")
- [ ] QA oracles approved (no; required first, QA Manual §2.3)
- [ ] Stripe behaviour verified by a run (no; documentation only, items S4, S14, S20, S21, S23 unverified)
- [ ] Contracts agreed with their other developers (Francisco: fleet, account guard; Nuno: hooks) — pending

## Notes
Money and concurrency rules were designed against the verified Stripe documentation (research A) and the real branch code at the cited SHAs; nothing was executed.
