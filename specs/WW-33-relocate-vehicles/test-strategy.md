> Status: Draft — review consolidated 2026-12-07; not approved.

# Test strategy: WW-33 — Relocate vehicles between hubs

Planned tests only; nothing here has been executed and no evidence exists. QA Manual: selective TDD (critical rules first, RED/GREEN kept), independent oracles (expected counts computed from the fixture, not from production code), Gherkin scenarios tagged `@REQ_WW-33 @TEST_<key>`, Xray traceability.

## Test levels per acceptance criterion

AC2/AC3 rows test the **proposed** wording (Pending PO approval); if the PO rejects it, the AC2 row reverts to "current hub = origin until completion".

| Jira AC | Unit (`make test`) | Integration, real PostgreSQL (`make integration`) | Cucumber API | Playwright + axe (`make e2e`) |
| --- | --- | --- | --- | --- |
| AC1 create and assign | route validation; create with fakes (states, organization, origin, Q6) | ticket + route in one transaction; RLS on route table | create, assign via WW-116; 403 for client roles | create and assign; axe |
| AC2 stays at origin until start | — | OPEN/ASSIGNED: `current_hub` = origin, counts unchanged; start: `current_hub` null, `relocating_to_hub_id` = destination and origin −1 in one commit; start refused with unfinished booking | read vehicle/hub before and after start | vehicle shown "in transit" |
| AC3 atomic completion with capacity | code mapping | completion sets destination, clears `relocating_to_hub_id` and +1 in one commit; full → `HUB_FULL`, ticket IN_PROGRESS, retry succeeds; **N completions into last place → exactly 1**; vs return to last place; vs capacity reduction | complete; full hub and retry | complete; refusal message |
| AC4 active trip | refusal for `IN_USE`, `RESERVED`, `MAINTENANCE`, `RETIRED` | creation refused for `IN_USE`; **start vs trip start race → exactly one wins** | `VEHICLE_IN_TRIP`, `VEHICLE_NOT_RELOCATABLE` | — |
| AC5 twice | — | **N concurrent completions (and starts) → one effect, one history entry**; repeat returns 200 with current state | repeat completion | — |

Architecture (ArchUnit): maintenance depends only on `fleet.api`, `booking.api`, `organization.api`; fleet does not import maintenance or booking; domain has no Spring/JPA.

## Boundary values

- Destination occupancy = effective capacity − 1 → accepted; = effective capacity → `HUB_FULL` (BR11).
- Rule capacity below physical capacity: the check uses the **current** effective capacity (XD-03).
- Origin = destination → `422 VALIDATION_FAILED`.
- Booking that ended exactly at start time (half-open interval) → not blocking; booking ending one minute later → `VEHICLE_HAS_BOOKINGS` (exact rule of "ended" per the WW-30 contract).
- No BR23 test here: relocation changes neither `F` nor `C` (XD-01); WW-105 owns BR23 tests (C14).

## Two-tenant test (XD-16)

Organizations A and B, two hubs each. Client manager/employee of A → 403 on all relocation routes; B-scoped read sees no A route (RLS, app user without BYPASSRLS, also with no scope); operator A-vehicle → B-hub → `HUB_NOT_IN_VEHICLE_ORGANIZATION`, nothing stored; technician cannot start/complete a ticket not assigned to them (WW-35 rule).

## Concurrency tests

Independent transactions, synchronized start (latch), real PostgreSQL, assertions on committed rows and codes:
1. N completions, different vehicles, one free place → exactly 1; occupancy ≤ effective capacity.
2. N completions (and N starts) of one relocation → one effect, one history entry.
3. Start vs trip start on one vehicle → exactly one wins.
4. Start vs booking creation on one vehicle → never a confirmed booking on a vehicle in transit (needs WW-30; until then a booking-query stub, and the race test is owned by WW-30 as consumer, see below).
5. Completion vs capacity reduction of the destination → occupancy never above effective capacity.
6. Deadlock probe: completion and a WW-88-style return on the same hub → no deadlock under ticket → vehicle → hub / trip → vehicle → hub. The lock order is a proposal; the test checks it, it does not prove deadlock freedom in general.

## Ownership of tests

- **Owned by WW-33:** all rows above except where noted.
- **Owned by consumer stories (integration):** WW-30 — booking never assigns a vehicle in transit (race with relocation start); WW-87 — trip start refused for a vehicle not at the booking's hub; WW-88 — return vs relocation completion on the last place (WW-33 keeps its own side); WW-90 — relocation tickets excluded from repair KPIs; WW-105 — BR11/BR23 rule itself (C14). Initial placement refusing a vehicle with `relocating_to_hub_id` set (`VEHICLE_NOT_PLACEABLE`) is **owned by WW-33** (T006a), because WW-33 adds the column and the guard.

## Test data

Synthetic: `Org-A`, `Org-B`; hubs `A-1` (capacity 2), `A-2` (capacity 1), `B-1`; vehicles `TEST-BIKE-01..05`; technician `tech-test-1`. Fixtures per test.

## Checks

`make test`, `make integration`, `make frontend-build`, `make e2e`. Evidence only from real runs, in the PR per `qa/handoff-contract.md`; Xray executions only from real runs.

## Not tested here

- Cross-organization relocation (ADR 0017). Technician task list (WW-34). Booking reassignment (not in this story). Load: low-volume operator action, not on the booking path.
