> Status: Draft for review, not approved. Prepared 2026-12-07.

# WW-13 — Traceability

**These are test designs, not executed tests.** Per-criterion Tests do not exist yet; they are to be created by QA. TEST keys are "pending".

| Jira AC | FR / BR / UC | Proposed Gherkin scenario | Umbrella / existing Xray Test | Proposed per-criterion Test (to be created by QA) | Tags |
| --- | --- | --- | --- | --- | --- |
| AC1 create + allocate k | FR-O7, BR23, UC8; spec FR-001/002/004/006 | "Operator allocates k unallocated vehicles to a client organization within its hub capacity" | WW-36 case 1 | AT-US01-AC1 — Allocate the requested number of unallocated vehicles | `@REQ_WW-13 @TEST_<pending>` |
| AC2 shortage | FR-O7; FR-003 | "Allocation above the available vehicles is refused and shows the available number" | **WW-15** (atomic, AC2), WW-36 case 2 (part) | (WW-15 already atomic) | `@REQ_WW-13 @TEST_WW-15` |
| AC3 first administrator | FR-O7, UC8, ADR 0014; FR-007 | "Operator invites the first client manager of the new organization" | WW-36 case 1 (part) | AT-US01-AC3 — Set up the first client administrator | `@REQ_WW-13 @TEST_<pending>` |
| AC4 invalid input | FR-008, ADR 0016 | "Invalid organization or count saves nothing" (outline) | WW-36 case 2 (part) | AT-US01-AC4 — Invalid input saves nothing | `@REQ_WW-13 @TEST_<pending>` |
| AC5 concurrency | FR-009, ADR 0003 | (IT, not Gherkin) "Concurrent allocations never assign the same vehicle twice" | WW-36 case 3 | AT-US01-AC5 — Concurrent allocations never share a vehicle | `@REQ_WW-13 @TEST_<pending>` |
| AC6 access | BR17, FR-010, ADR 0002/0016 | "Non-operator roles cannot create or inspect other organizations" | WW-36 case 4 | AT-US01-AC6 — Non-operators cannot create or inspect other organizations | `@REQ_WW-13 @TEST_<pending>` |
| (consumed) BR23 on allocation | BR23, ADR 0011, D-07 | "Allocation beyond total hub capacity is refused" | WW-119 (WW-105) for the check | AT-US01-BR23 — Allocation respects hub capacity (after RQ-1) | `@REQ_WW-13 @BR23 @TEST_<pending>` |

## Where existing Xray content conflicts with the story

- **WW-15** expects "no organization, vehicle assignment **or administrator** is persisted" on a shortage; Jira AC2 says only "nothing is allocated". Depends on RQ-1/RQ-4/RQ-5.
- **WW-36 case 1** puts organization, allocation **and administrator** in one consistent unit; recommended RQ-4 A makes the administrator a separate step.
- **WW-36 case 2** mixes "insufficient capacity" (vehicles or hubs?) with "invalid fields": split into AC2, AC4 and the BR23 Test.
- **WW-36 case 4** says "platform permission", which reads as ADMIN; AC6 and BR17 say operator rights. ADR 0014: ADMIN has no business permission.
- WW-15 and WW-36 say "fleet manager"; consistent with the `FLEET_MANAGER` role used as "operator".
