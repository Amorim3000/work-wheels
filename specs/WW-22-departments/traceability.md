> Status: Draft — review consolidated 2026-12-07; not approved. Pending: XD-15, XD-08.

# Traceability: WW-22

**These are test designs, not executed tests.** No scenario below has run; no Xray result exists. Per-criterion Tests are titles only, to be created by QA. TEST keys are "pending".

| Jira AC | FR / BR / UC | Spec FR | Proposed Gherkin scenario | Umbrella Xray Test | Proposed per-criterion Test (to be created by QA) | Tags |
| --- | --- | --- | --- | --- | --- | --- |
| AC1 create department, see it in the list | FR-C3; UC9 | FR-001..003 | A client manager creates a department and sees it listed | [WW-37](https://work-wheels-tqs.atlassian.net/browse/WW-37) case 1 (partly) | "AT-US02-AC1 — Client manager creates a department and sees it in the list" | `@REQ_WW-22 @TEST_pending` |
| AC2 department and roles give exactly those permissions | FR-C3, FR-M2; UC11; ADR 0014; XD-15 | FR-004..008, FR-019 | Roles give exactly their permissions | WW-37 case 1 | "AT-US02-AC2 — Explicit roles grant exactly their permissions, no implied hierarchy" | `@REQ_WW-22 @TEST_pending` |
| AC3 move keeps existing bookings on the old department; new bookings use the new one | BR19; FR-C3/FR-C2; Spec §3.1, §3.2.3; XD-08 | FR-009..011 | Existing bookings keep their department after a move | WW-37 case 2; coverage refinement 27 Nov ("retain attribution") | "AT-US02-AC3 — Department transfer keeps original attribution of existing bookings (BR19)" — blocked by WW-30 | `@REQ_WW-22 @TEST_pending @BR19` |
| AC4 no duplicate active membership | FR-C3 | FR-012 | Submitting the same membership twice creates no duplicate | WW-37 case 4 | "AT-US02-AC4 — Repeated or concurrent membership submission creates no duplicate" | `@REQ_WW-22 @TEST_pending` |
| AC5 other organization cannot see or change, even by id | BR17; FR-M2; ADR 0016; XD-14, XD-16 | FR-013, FR-014, FR-017 | Another organization's manager cannot see or change them, even by id | WW-37 case 3 | "AT-US02-AC5 — Two-tenant isolation of departments and members, by id" | `@REQ_WW-22 @TEST_pending` |

Not tied to a Jira AC: FR-018 last Client Manager (DEC-08, Pending PO approval; `LastClientManagerIT`, `@REQ_WW-22`), Q14 only-role refusal (Pending PO approval). If approved, the PO decides whether they become ACs.

## Where the umbrella Test WW-37 conflicts with the story

Proposed wording fix (Pending PO approval, XD-08), together with Product Specification Appendix B historical item 7 ("Quota transfer on a department change per BR19"): replace "recalculated" / "updated consistently" by "existing bookings keep their original department for quota and charges; new bookings use the new department". Jira and Xray are not edited by agents.

- **Case 1** "a department and employee with a single role are created": the story sets *roles* (several allowed, V6, ADR 0014) and does not create employees (they arrive by invitation). The per-criterion Test should say "explicit roles" and "existing employee".
- **Case 2** "quota usage is updated consistently": ambiguous, and the repo's US02 AC3 says quota usage "is recalculated for the old and new departments", which contradicts BR19 ("existing bookings keep counting against the old department"). The coverage refinement of 27 Nov ("retain attribution") matches BR19; the per-criterion Test should follow BR19.
- **No case** for AC2's "no implied hierarchy" permission check, beyond persistence.
- Case 3 and case 4 match AC5 and AC4.
- WW-37 is not split per criterion (labels say `coverage-proposal`, Split: no).
