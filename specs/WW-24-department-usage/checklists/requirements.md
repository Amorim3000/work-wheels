> Status: Draft — review consolidated 2026-12-07; not approved. Pending: XD-07, XD-19, XD-22, PO-24-1 to PO-24-4; developer contracts with WW-30, WW-23, WW-22, WW-88.

# Specification Quality Checklist: WW-24 — Department usage vs quota

**Purpose:** Validate the specification's completeness and quality before planning
**Created:** 2026-12-07 | **Updated:** 2026-12-07 (review consolidated)
**Feature:** [spec.md](../spec.md)

## Content quality

- [ ] No implementation details. Partly: Dependencies name `organization.api`, `booking.api` and the producer stories so that consumed contracts are traceable. Deliberate.
- [x] Focused on user value and business needs
- [x] Written for non-technical stakeholders: summary, worked examples and a text mock of the panel come first.
- [x] All mandatory sections completed

## Requirement completeness

- [x] No [NEEDS CLARIFICATION] markers remain. Every question has a reviewer decision; those that add product behaviour are labelled Pending PO approval (PO-24-1 to PO-24-4, XD-19).
- [x] Requirements are testable and unambiguous (FR-001–FR-015, each with provenance).
- [x] Success criteria are measurable (SC-004 uses the hand-calculated values of E6–E8).
- [x] Success criteria are technology-agnostic, except SC-003 (axe/WCAG) and SC-005 (SLO5), required by the QA Manual.
- [x] All acceptance scenarios are defined, one per Jira AC, with Gherkin in test-strategy.md.
- [x] Edge cases are identified
- [x] Scope is clearly bounded
- [x] Dependencies and assumptions identified

## Feature readiness

- [x] All functional requirements have clear acceptance criteria
- [x] User scenarios cover primary flows
- [ ] Feature meets measurable outcomes. Not assessable before implementation.
- [ ] No implementation details leak into specification. Partly, as above.

## Notes

- **Spec readiness:** ready for human review; **not approved**.
- **Implementation gates:** spec approval; PO approval of PO-24-1 (also binds WW-30), PO-24-2/XD-19 (Phase 2), PO-24-3, PO-24-4; developer contracts with WW-30 (usage read, predicate), WW-23 (effective quota), WW-22 (department list with RLS), WW-88 (trip read). Phase 1 needs WW-22/23/30; Phase 2 also WW-87/88.
