> Status: Draft — review consolidated 2026-12-07; not approved.

# WW-91 — Traceability

**These are test designs, not executed tests.** No Xray execution exists for WW-91.
- **Umbrella Test:** [WW-98](https://work-wheels-tqs.atlassian.net/browse/WW-98) "AT-US22 — Vehicle lifecycle transitions and refusals". Status To Do, not executed, not split (labels `split-per-ac`, `not-executed`).
- **Proposed per-criterion Tests:** titles only, **to be created by QA**. Their keys are "pending".
- **Tags:** every Cucumber scenario needs an `@TEST_` key before the Xray import accepts it.

| Jira AC | Requirements | Proposed Gherkin scenario | Umbrella Test | Proposed per-criterion Test (to be created by QA) | Tags |
| --- | --- | --- | --- | --- | --- |
| AC1 Activating sets active without changing state; inactive never offered | FR-001, FR-C1; FR-O3; ADR 0013; §3.3.1; N8 | "Activating a new vehicle makes it active and leaves it Available" | WW-98 | AT-US22-01 Activation keeps the operational state | `@REQ_WW-91 @TEST_pending` |
| AC1 (second half) | FR-C1 (WW-29/WW-30) | "An inactive vehicle is never offered" (runs in booking features) | WW-98 | AT-US22-02 Inactive vehicle is not offered (needs WW-29/WW-30) | `@REQ_WW-91 @TEST_pending` |
| AC2 Activation doesn't clear a blocking condition | FR-002; BR18; US22 crosswalk | "Activating a vehicle in maintenance keeps it in maintenance" | WW-98 | AT-US22-03 Activation does not clear maintenance | `@REQ_WW-91 @TEST_pending` |
| AC3 Deactivation moves future bookings | FR-003, FR-004, FR-012, FR-013, FR-018, FR-019; BR1, BR2, BR19, BR20, BR22; ADR 0010, 0013; D-17 (PO decision, WW-107, PR #80 not merged yet); P2/A, P5/A; XD-11 | "Deactivating a vehicle moves its bookings not yet started to equivalent vehicles, without notice" | WW-98 | AT-US22-04 Bookings moved on deactivation or retirement | `@REQ_WW-91 @TEST_pending` (waits for WW-30 and C4) |
| AC3 Notice only if none | FR-005; ADR 0013; P3/A (Pending PO approval, XD-11) | "When no equivalent vehicle exists, the booking is kept and its owner sees a warning in My Bookings" | WW-98 | AT-US22-05 In-app warning when no equivalent vehicle | `@REQ_WW-91 @TEST_pending` (waits for C4 and P3/A approval) |
| AC4 In use can't be retired | FR-006, FR-007, FR-009; Figure 3.3; P1/B | "Retiring (or deactivating) a vehicle in use is refused and shows its state"; "Retiring a reserved vehicle is refused" | WW-98 | AT-US22-06 Retire refused while in use or reserved | `@REQ_WW-91 @TEST_pending` |
| AC4 Retired is final | FR-006, FR-008, FR-009; §3.3.1; N8 | Scenario outline over activate / deactivate / retire / edit on a retired vehicle | WW-98 | AT-US22-07 Retired vehicle refuses every change | `@REQ_WW-91 @TEST_pending` |
| AC5 Every change recorded with time and user | FR-010, FR-010a, FR-011, FR-011a; ADR 0013 KPIs | "Each lifecycle change is recorded with time and user" | WW-98 (not covered by its text) | AT-US22-08 Lifecycle history entry per change | `@REQ_WW-91 @TEST_pending` |
| AC6 Only operators | FR-014; ADR 0016; XD-15 | Scenario outline: client manager / employee / technician / admin are refused | WW-98 (not covered by its text) | AT-US22-09 Lifecycle changes are operator-only | `@REQ_WW-91 @TEST_pending` |
| AC6 No other organization | FR-015; BR17; ADR 0016; XD-14, XD-16 | "Another organization's vehicle and history cannot be reached" | WW-98 (not covered by its text) | AT-US22-10 Tenant isolation of lifecycle and history | `@REQ_WW-91 @TEST_pending` |

## Where the umbrella Test conflicts with the story's scope

- WW-98's coverage note is "Independent active flag, equivalent reassignment, retired terminal".
- **Missing:** AC5 (history) and AC6 (authorization and tenant isolation).
- **Not stated separately:** AC2 (activation never clears a blocking condition) and AC4 part 1 (in use cannot be retired).
- **Scope:** "equivalent reassignment" is executed largely by booking (WW-30 territory). The Test should name the booking dependency, or be split so the fleet-side signal and the booking-side move are separate Tests.
- **Split:** WW-98 is to be split per criterion, including AC5 and AC6, in coordination with QA (review report §9).
- **Not in Jira AC, traced to decisions:** idempotent repeats (FR-017, Q10), capacity neutrality (FR-020), removal confirmation and its refusals (FR-006a, US3 scenarios 6 and 7; XD-12 PO decision, Q16), recovery (FR-018), UI (FR-021, Q12). Their scenarios carry `@REQ_WW-91` and are linked to the closest AC Test.
- **Jira test note:** WW-91's note asks for "state-transition tests for every valid and invalid edge in Figure 3.3". Most edges belong to WW-87, WW-28, WW-32 and WW-35, and should be traced to their Tests, not to WW-98.
