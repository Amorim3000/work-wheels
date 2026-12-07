> Status: Draft — review consolidated 2026-12-07; not approved. Pending: see [spec.md](../spec.md) status line.

# Specification Quality Checklist: WW-23 — Configure quotas and rules of use

**Purpose:** validate specification completeness and quality before planning
**Created:** 2026-12-07 | **Updated:** 2026-12-07 (review consolidated)
**Feature:** [spec.md](../spec.md)

## Content quality

- [ ] No implementation details (languages, frameworks, APIs) — **fails partly**: FR-019/FR-020 name `organization.api` and `SELECT … FOR UPDATE` because the Jira story and ADR 0003 make the published contract and the row lock part of the scope.
- [x] Focused on user value and business needs
- [x] Written for non-technical stakeholders (summary, decision list and user stories); requirements cite rule ids and provenance for reviewers
- [x] All mandatory sections completed

## Requirement completeness

- [x] No [NEEDS CLARIFICATION] markers remain — open items are now labelled *Pending PO approval* with an owner and a concrete question (review-questions.md).
- [ ] Requirements are testable and unambiguous — **fails for** FR-007 product limits (RQ-01..RQ-04) until the PO answers; FR-003, FR-010..FR-012 and FR-016 are testable as written but may change if the PO rejects the reviewer decisions.
- [x] Success criteria are measurable
- [ ] Success criteria are technology-agnostic — **partly**: SC-004 mentions row-level security; SC-006 names axe.
- [x] All acceptance scenarios are defined (one per Jira AC, plus XD-07 quota recovery, RQ-08 deny-list and BR11 occupancy)
- [x] Edge cases are identified
- [x] Scope is clearly bounded (Out of scope section with owners)
- [x] Dependencies and assumptions identified

## Feature readiness

- [ ] All functional requirements have clear acceptance criteria — **fails** for the product limits of the four rules (RQ-01..RQ-04).
- [x] User scenarios cover primary flows
- [ ] Feature meets measurable outcomes defined in Success Criteria — not assessable before implementation.
- [ ] No implementation details leak into specification — see first item.

## Notes

- The constitution gate in plan.md is recorded as FAIL for pending PO decisions and is not resolved here.
- Every decision carries one provenance label (spec.md header) and the XD id when cross-cutting.
- `.specify/feature.json` was not written; the feature is selected with `SPECIFY_FEATURE_DIRECTORY=specs/WW-23-rules-of-use`.
