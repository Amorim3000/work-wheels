> Status: Draft for review, not approved. Prepared 2026-12-07.

# Traceability: WW-86 — Account administration

**These are test designs, not executed tests.** No Xray Test Execution exists for WW-86. Umbrella Test: [WW-93](https://work-wheels-tqs.atlassian.net/browse/WW-93) (To Do, not executed, split per AC pending). Per-criterion Tests are titles only, **to be created by QA**; their keys are "pending".

| Jira AC | FR / BR / UC | Proposed Gherkin scenario | Umbrella Test | Proposed per-criterion Test (to be created by QA) | Tags |
| --- | --- | --- | --- | --- | --- |
| AC1 invite → pending | FR-001–003; FR-M3; UC11 | Given an admin, When they invite a Client Manager to an organization, Then the invitation is sent And the account list shows it as pending | WW-93 (no case for AC1) | AT-US17-AC1 — Invited account shows as pending | `@REQ_WW-86 @TEST_pending` |
| AC2 cannot sign in | FR-010–012; FR-M3; N5 | Given an active account, When the admin deactivates it, Then sign-in is refused And an existing session has no authority on its next request | WW-93 case 1 | AT-US17-AC2a — Deactivated account cannot sign in | `@REQ_WW-86 @TEST_pending` |
| AC2 bookings cancelled | FR-013, FR-016; D-10 (b); BR2 | Given an account with future bookings and no active trip, When deactivated, Then those bookings are cancelled without charge And the department quota is released once | WW-93 case 2 | AT-US17-AC2b — Deactivation cancels future bookings free and releases quota | `@REQ_WW-86 @TEST_pending` |
| AC2 active trip blocks | FR-014, FR-015; D-10 (b); BR9 | Given an account with an active trip, When the admin deactivates it, Then it is refused with ACTIVE_TRIP And nothing changes; When the trip ends, Then deactivation succeeds | WW-93 case 3 | AT-US17-AC2c — Deactivation blocked while a trip is active | `@REQ_WW-86 @TEST_pending` |
| AC3 role from next request | FR-020–023; FR-M2 | Given a signed-in user, When the admin changes their role, Then the next request is authorized with the new role only | WW-93 case 4 | AT-US17-AC3 — Role change applies from the next request | `@REQ_WW-86 @TEST_pending` |
| AC4 403 + no business rights | FR-030–032; FR-M2; ADR 0014; BR17 | Given each non-admin role, When it calls any account operation, Then 403; Given an admin-only identity, When it calls a fleet endpoint, Then 403 | WW-93 case 5 (partial: no "admin has no business rights") | AT-US17-AC4 — Account operations admin-only; admin has no fleet/business rights | `@REQ_WW-86 @TEST_pending` |
| AC5 duplicate refused | FR-040 | Given an e-mail with an active account in the organization, When the admin invites it, Then it is refused with a reason And no invitation is sent | WW-93 (no case) | AT-US17-AC5 — Duplicate invitation refused with a reason | `@REQ_WW-86 @TEST_pending` |
| AC6 platform health (pending confirmation) | FR-050–051; FR-M3 | Given an admin, When they open platform health, Then they see the health status and the WW-117 panel | WW-93 (no case) | AT-US17-AC6 — Admin sees platform health (only if AC6 confirmed) | `@REQ_WW-86 @TEST_pending` |

## Conflicts between the umbrella Test and the story

- WW-93 has no case for AC1, AC5 or AC6 (its own note says so).
- WW-93 case 5 ("Non-admins cannot perform account administration") omits AC4's second sentence (admin grants no fleet or business permission).
- WW-93 case 1 overlaps WW-85's AC "A deactivated account can't sign in" and its umbrella WW-92 (see review-questions Q6).
- WW-93 says "approved coverage after WW-107 / PR #80 (D-10)"; D-10 is tier (b): PR #80 is not merged and has CHANGES_REQUESTED.
