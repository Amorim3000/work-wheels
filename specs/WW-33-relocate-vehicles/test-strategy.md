> Status: Draft for review, not approved. Prepared 2026-12-07.

# Test strategy: WW-33 — Relocate vehicles between hubs

Test designs only; nothing here has been executed. Selective TDD (QA Manual I3 §5): capacity under concurrency and idempotent completion are critical rules, so their tests are written first and their RED/GREEN evidence is kept.

## Test levels per acceptance criterion

| Jira AC | Unit (JUnit, `make test`) | Integration (Testcontainers PostgreSQL, `make integration`) | Cucumber API (`make integration`) | Playwright + axe (`make e2e`) |
| --- | --- | --- | --- | --- |
| AC1 create and assign | `Relocation` validation (same hub, missing fields); service with fakes: opens a `RELOCATION` ticket and route | Ticket + route stored in one transaction; RLS on `vehicle_relocation` | Create, then assign via WW-116 endpoint; 403 for client roles | Operator creates a relocation on the ticket page, assigns it; axe has no serious violations |
| AC2 stays at origin | — | After create and assign, `vehicle.current_hub` = origin, hub counts unchanged (pending Q1) | Read vehicle/hub after creation | — |
| AC3 atomic move with capacity | Reason-code mapping | Move changes both counts in one commit; destination full → refused and nothing changes; **N concurrent completions of different relocations into the last free place → exactly 1**; completion vs WW-88 return to last place (when WW-88 exists) | Complete; complete into full hub | Operator completes; vehicle shows new hub |
| AC4 active trip | Refusal for `IN_USE` | Vehicle set `IN_USE` → create refused; open relocation then `IN_USE` → completion refused; **trip-start vs completion race** on the vehicle lock: exactly one wins | Refusal code `VEHICLE_IN_TRIP` | — |
| AC5 complete twice | `Relocation.complete` on completed returns same | **N concurrent completions of the same relocation → vehicle moved once, `completed_at` set once**; retry after a simulated failure between move and completion record (transaction rollback) completes once | Repeat completion returns 200 with same `completedAt` | — |

Architecture (ArchUnit, `make test`): maintenance depends only on `fleet.api`/`organization.api`; fleet does not import `maintenance` or `booking`; domain classes have no Spring/JPA imports (extend existing `ArchitectureTest` / PR #84 `MaintenanceArchitectureTest`).

## Boundary values

- Destination count = effective capacity − 1 → accepted; = effective capacity → refused (BR11).
- Effective capacity (client rule) < physical capacity: the check uses the effective capacity (BR23 text, ADR 0011).
- Origin = destination → refused.
- BR23 aggregate: same-organization move leaves Σ effective capacities and allocated count unchanged; one test proves completion still calls the WW-105 check and is refused if a concurrent capacity change committed first and left the destination full.

## Two-tenant test

Organizations A and B, two hubs each, vehicles at each. Assert: client manager/employee of A → 403 on all relocation routes; repository under B scope sees no A relocation (RLS fail-closed, also with no scope); operator request A-vehicle → B-hub → `CROSS_ORGANIZATION`, nothing stored; technician completion only for tickets assigned to them (if Q3-B).

## Concurrency tests

Independent transactions, synchronized start (latch), real PostgreSQL, assertions on committed rows and reason codes (Spec §3.2.2 guidance, ADR 0003):
1. N completions, distinct vehicles, one free place → exactly 1 success; hub count ≤ effective capacity.
2. N completions of one relocation → one move.
3. Completion vs trip start (`IN_USE` through fleet) on one vehicle → exactly one wins; no vehicle `IN_USE` at the destination via relocation.
4. Completion vs capacity reduction of the destination (WW-105/WW-23) → never count > effective capacity.
5. Deadlock probe: completion and a WW-88-style return touching the same vehicle and hub in opposite business order → no deadlock under the agreed lock order (relevant to PR #80 review point 3, tier c).

## Test data

Synthetic only: organizations `Org-A`, `Org-B`; hubs `A-1` (capacity 2), `A-2` (capacity 1), `B-1`; vehicles `TEST-BIKE-01..05`; technician subject `tech-test-1`. Fixtures built per test, no reuse of the demo seed.

## Which checks prove it

`make test`, `make integration`, `make frontend-build`, `make e2e`. Evidence goes to the PR per `qa/handoff-contract.md`; Xray Test Execution only from real runs.

## Not tested here, and why

- Cross-organization relocation: out of scope (ADR 0017).
- Technician's own task list showing the ticket (WW-48 scenario 2): WW-34.
- Reassignment of future bookings at completion (Q2-A): booking module (WW-30) does not exist; tested there once the contract is agreed.
- Trip start/return mechanics: WW-87/WW-88; here simulated through the fleet state.
- Load (k6): relocation is a low-volume operator action with no SLO; not on the booking path.
