> Status: Draft — review consolidated 2026-12-07; not approved. Pending: see `spec.md` status line.

# Traceability: WW-86 — Account administration

**Planned tests only, not executed.** No Xray Test Execution exists for WW-86. Umbrella Test: [WW-93](https://work-wheels-tqs.atlassian.net/browse/WW-93) (To Do). Per-criterion Tests are titles only, **to be created by QA**; keys "pending".

| Jira AC | Decisions | FR / BR / UC | Gherkin scenario (proposed) | Umbrella | Per-criterion Test (to be created) | Tags |
| --- | --- | --- | --- | --- | --- | --- |
| AC1 invite → pending | WW86-E05 | FR-001–003; FR-M3; UC11 | Given an admin, When they invite a Client Manager, Then the invitation is sent And the list shows it as Pending | WW-93 (no case) | AT-US17-AC1 | `@REQ_WW-86 @TEST_pending` |
| AC2 cannot sign in | WW86-D01, WW86-E01, WW86-E02 | FR-010–012; N5 | Given an active account with a session and a bearer token, When the admin deactivates it, Then sign-in is refused And both get no authority on the next request | WW-93 case 1 | AT-US17-AC2a | `@REQ_WW-86 @TEST_pending` |
| AC2 bookings cancelled | D-10; WW86-D03 (Pending PO) | FR-013, FR-016, FR-017; BR2, BR19 | Given future and open-window bookings without trip, When deactivated, Then they are cancelled without charge And keep their department | WW-93 case 2 | AT-US17-AC2b | `@REQ_WW-86 @TEST_pending` |
| AC2 active trip blocks | D-10 | FR-014, FR-015; BR9 | Given an active trip, When deactivating, Then 409 ACTIVE_TRIP And nothing changes; When the trip ends, Then deactivation succeeds | WW-93 case 3 | AT-US17-AC2c | `@REQ_WW-86 @TEST_pending` |
| AC2 (extension) last Client Manager | D-WW22-02 (Pending PO) | FR-018, FR-024 | Given the only active Client Manager of an organization, When deactivated or the role removed, Then 409 LAST_CLIENT_MANAGER | — | AT-US17-AC2d (only if approved) | `@REQ_WW-86 @TEST_pending` |
| AC3 role from next request | WW86-D01, WW86-D02 | FR-020–025; FR-M2 | Given a signed-in user, When their role is changed, Then the next request on cookie and bearer uses the new role set | WW-93 case 4 | AT-US17-AC3 | `@REQ_WW-86 @TEST_pending` |
| AC3 (extension) role removal effects — *n/a in WW-86 since 2026-12-07; owned by WW-22 DEC-10* | WW86-D04 (moved) | FR-023 (n/a) | Given an employee with future bookings, When EMPLOYEE is removed, Then they are cancelled free; Given an active trip, Then 409 | — | AT-US17-AC3b (only if approved) | `@REQ_WW-86 @TEST_pending` |
| AC4 403 + no business rights | WW86-D02 | FR-030–032; ADR 0014; BR17 | Given each non-admin role, When it calls an admin operation, Then 403; Given an admin-only identity, When it calls a fleet endpoint, Then 403 | WW-93 case 5 (partial) | AT-US17-AC4 | `@REQ_WW-86 @TEST_pending` |
| AC5 duplicate refused | WW86-E06 | FR-040 | Given an e-mail with an account, When invited, Then refused with a reason And no invitation is sent | WW-93 (no case) | AT-US17-AC5 | `@REQ_WW-86 @TEST_pending` |
| AC6 platform health | WW86-D05, WW86-D06 | FR-050–051; FR-M3 | Given an admin, When they open platform health, Then they see the health status (`platformHealth`) and the WW-117 panel | WW-93 (no case) | AT-US17-AC6 | `@REQ_WW-86 @TEST_pending` |

## Conflicts between the umbrella Test and the story

- WW-93 has no case for AC1, AC5 or AC6.
- WW-93 case 5 omits AC4's second sentence (admin grants no fleet or business permission).
- WW-93 case 1 overlaps WW-85's "A deactivated account can't sign in" (umbrella WW-92); split per Q6.
- WW-93 calls D-10 "approved coverage"; D-10 is a PO decision recorded in WW-107 with PR #80 not merged yet.
- Extension AC2d exists only if the PO approves D-WW22-02. AC3b moved to WW-22 (DEC-10) on 2026-12-07.
