> Status: Draft for review, not approved. Prepared 2026-12-07.

# Specification Quality Checklist: WW-91 — Activate, deactivate and retire vehicles

**Purpose:** Validate specification completeness and quality before proceeding to planning
**Created:** 2026-12-07
**Feature:** [spec.md](../spec.md)

These marks are the author's self-assessment. A reviewer re-marks them.

## Content quality

- [ ] No implementation details (languages, frameworks, APIs). *Not met:* the spec cites `FLEET_MANAGER`, `fleet.api` and code paths, because the story is defined against existing code and module boundaries (Jira Design). The REST and Java shapes are kept in plan and contracts.
- [x] Focused on user value and business needs
- [ ] Written for non-technical stakeholders. *Partly:* the user stories are plain, but the FRs cite code and ADRs.
- [x] All mandatory sections completed

## Requirement completeness

- [ ] No [NEEDS CLARIFICATION] markers remain. *Not met:* markers remain for Q1 and Q3–Q11, plus Q15, by design.
- [ ] Requirements are testable and unambiguous. *Partly:* FR-003, FR-004, FR-005 and FR-006 depend on open questions.
- [x] Success criteria are measurable
- [x] Success criteria are technology-agnostic (no implementation details)
- [ ] All acceptance scenarios are defined. *Partly:* AC3 part 2 has no defined outcome for the booking (Q3) or the notice (Q4).
- [x] Edge cases are identified
- [x] Scope is clearly bounded (see Out of scope)
- [x] Dependencies and assumptions identified

## Feature readiness

- [ ] All functional requirements have clear acceptance criteria. *Not met* for FR-004 and FR-005 until Q1 and Q3–Q5 are answered, and D-17 is confirmed (Q2).
- [x] User scenarios cover primary flows
- [ ] Feature meets measurable outcomes defined in Success Criteria. *Not assessable before implementation.*
- [ ] No implementation details leak into specification. *Not met;* see the first item.

## Notes

- The constitution gate fails for AC3's booking side (scope principle 3: booking belongs to WW-30). The failure is recorded in plan.md and not resolved.
- The spec is not ready for implementation until the "spec"-blocking questions in review-questions.md are answered.
