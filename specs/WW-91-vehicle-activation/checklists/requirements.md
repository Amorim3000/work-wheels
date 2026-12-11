> Status: Draft — review consolidated 2026-12-07; not approved.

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

- [x] No [NEEDS CLARIFICATION] markers remain. Decisions carry provenance; items needing the PO (P3/A, P4/A, XD-12) are labelled Pending PO approval, not hidden.
- [x] Requirements are testable and unambiguous. FR-004/FR-005 depend on the C4 developer contract for their booking-side shape, not for their behaviour.
- [x] Success criteria are measurable
- [x] Success criteria are technology-agnostic (no implementation details)
- [ ] All acceptance scenarios are defined. *Partly:* AC3 part 2's outcome is defined (P3/A) but pending PO approval.
- [x] Edge cases are identified
- [x] Scope is clearly bounded (see Out of scope)
- [x] Dependencies and assumptions identified

## Feature readiness

- [ ] All functional requirements have clear acceptance criteria. *Partly:* FR-004/FR-005 acceptance needs the C4 contract and WW-30 code; FR-005's outcome needs PO approval of P3/A.
- [x] User scenarios cover primary flows
- [ ] Feature meets measurable outcomes defined in Success Criteria. *Not assessable before implementation.*
- [ ] No implementation details leak into specification. *Not met;* see the first item.

## Notes

- The constitution gate fails for AC3's booking side (scope principle 3: booking belongs to WW-30). The failure is recorded in plan.md and not resolved.
- Review consolidated 2026-12-07. The fleet side can start once the spec is approved; AC3's booking side waits for the C4 developer contract with WW-30 and WW-30 code (no branch on origin on 2026-12-07).
