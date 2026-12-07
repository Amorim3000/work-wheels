> Status: Draft for review, not approved. Prepared 2026-12-07.

# Specification Quality Checklist: WW-33 — Relocate vehicles between hubs

**Purpose:** Validate specification completeness and quality before planning
**Created:** 2026-12-07
**Feature:** [spec.md](../spec.md)

Marked honestly by the spec author; a reviewer must confirm.

## Content quality

- [x] No implementation details in spec.md (they are in plan.md; spec names only consumed contracts by owner)
- [x] Focused on user value and business needs
- [x] Written for non-technical stakeholders (scenarios and FRs in domain language; some contract names in Dependencies)
- [x] All mandatory sections completed

## Requirement completeness

- [ ] No `[NEEDS CLARIFICATION]` markers remain — **fails**: markers for Q1, Q2, Q3, Q4, Q5, Q6, Q7 remain by design (open product decisions).
- [ ] Requirements are testable and unambiguous — **fails** for FR-005, FR-013, FR-014 and US3 scenario 2 until Q1–Q4 are decided; the rest are testable.
- [x] Success criteria are measurable
- [x] Success criteria are technology-agnostic (they refer to committed state and counts, not frameworks; "real PostgreSQL" in SC-001/002 is the approved test platform of ADR 0003)
- [x] All acceptance scenarios are defined (one per Jira AC, plus refusal variants of AC3/AC4 kept within the AC's meaning)
- [x] Edge cases are identified
- [x] Scope is clearly bounded (out-of-scope list with owner keys)
- [x] Dependencies and assumptions identified

## Feature readiness

- [ ] All functional requirements have clear acceptance criteria — **fails** for FR-013/FR-014 (open).
- [x] User scenarios cover primary flows
- [ ] Feature meets measurable outcomes defined in Success Criteria — not assessable before implementation.
- [x] No implementation details leak into specification

## Notes

- The gate fails because of open product decisions; per the instructions it is recorded, not resolved. Planning proceeded with every dependent choice labelled.
