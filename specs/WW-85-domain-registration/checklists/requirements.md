> Status: Draft / Pending independent approval; approver: none.

# Specification Quality Checklist: WW-85 — Registration, sign-in and role-based access

**Purpose**: Validate completeness and quality before planning and tasks
**Created**: 2026-12-13
**Feature**: [spec.md](../spec.md)

## Content Quality

- [ ] No implementation details — **fails partly, on purpose**: the story is about existing security mechanisms, so statuses, codes and class names are the requirement; detail is kept in plan and contracts.
- [x] Focused on user value (who can register, sign in, see what)
- [x] Plain summary first; written for non-technical readers
- [x] All mandatory sections completed

## Requirement Completeness

- [ ] No unresolved clarification markers — **fails, honestly**: W85-Q1 to Q5, Q9 to Q11 are open and named; the domain rules are labelled Proposed, not invented as approved.
- [x] Requirements are testable (SC-001 to SC-006; matrix)
- [x] Success criteria are measurable
- [ ] Success criteria are technology-agnostic — SC-002 names jqwik, SC-003 names the database; kept for verifiability.
- [x] Every Jira AC (AC1 to AC6) has acceptance scenarios; none added or reworded
- [x] Edge cases identified (table in spec)
- [x] Scope bounded, with owners of out-of-scope items
- [x] Dependencies and assumptions identified

## Feature Readiness

- [ ] All functional requirements have clear acceptance criteria — FR-002 to FR-004, FR-006, FR-007, FR-011 have no Jira AC; they derive from AC1 and are Proposed.
- [x] User scenarios cover primary flows
- [ ] Measurable outcomes met — not assessable before implementation
- [x] Existing behaviour separated from missing behaviour, with refs

## Notes

- Jira gaps noted: AC2 does not list the role home pages; AC3 does not name the CSRF status; AC4 does not name a status; AC5 does not define "sign in" nor interact with D-10; AC6 gives no duration; nobody is named for mapping a domain to an organization.
- `/speckit-clarify` was not run interactively (no human available); questions are in review-questions.md.
- Self-check results are in handoff.md under "Limits of the author".
