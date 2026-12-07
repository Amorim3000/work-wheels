> Status: Draft for review, not approved. Prepared 2026-12-07.

# Specification Quality Checklist: WW-24 — Department usage vs quota

**Purpose:** Validate the specification's completeness and quality before planning
**Created:** 2026-12-07
**Feature:** [spec.md](../spec.md)

## Content quality

- [ ] No implementation details (languages, frameworks, APIs). The spec stays at the level of behaviour, but the Dependencies section names `organization.api`, `booking.api`, table and migration lines, so that consumed contracts are traceable. This was a deliberate choice.
- [x] Focused on user value and business needs
- [x] Written for non-technical stakeholders. The summary and user stories are plain language; the requirement and dependency tables are technical.
- [x] All mandatory sections completed

## Requirement completeness

- [ ] No [NEEDS CLARIFICATION] markers remain. **Fails:** markers remain for Q1, Q2, Q3, Q5, Q6 and Q7. This is intentional: they are unresolved product decisions.
- [ ] Requirements are testable and unambiguous. FR-003, FR-005, FR-007, FR-008 and FR-010 depend on open decisions. The rest are testable.
- [x] Success criteria are measurable. SC-004 cannot be measured until Q2 is decided.
- [x] Success criteria are technology-agnostic. SC-003 names axe/WCAG and SC-005 names the SLO, because the QA Manual requires both.
- [x] All acceptance scenarios are defined, one per Jira AC. AC2's measure is open.
- [x] Edge cases are identified
- [x] Scope is clearly bounded
- [x] Dependencies and assumptions identified

## Feature readiness

- [ ] All functional requirements have clear acceptance criteria. This fails for FR-007 and FR-008 (Q2).
- [x] User scenarios cover primary flows
- [ ] Feature meets measurable outcomes defined in Success Criteria. Not assessable before implementation, and blocked by the dependencies.
- [ ] No implementation details leak into specification. Partly fails, for the same reason as the first item.

## Notes

- Gate result: **not ready for implementation.** The gate failures above come from open product decisions and are recorded, not resolved (instructions override).
- US1 (AC1, AC3, AC4, AC5) is ready for planning once Q1, Q5 and Q6 are decided. US2 (AC2) also needs Q2 and Q3.
