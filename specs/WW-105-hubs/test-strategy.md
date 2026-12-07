> Status: Draft for review, not approved. Prepared 2026-12-07.

# Test strategy: WW-105

These are test designs. Nothing has been executed.

## Levels per acceptance criterion

| AC | Unit | Integration (Testcontainers, RLS active) | Cucumber (API) | Playwright + axe | k6 |
| --- | --- | --- | --- | --- | --- |
| AC1 register, visible to its organization only | `HubTest` (valid hub) | `HubRepository` round trip; RLS read by org A/B | register then list as A and B | register on hub page | — |
| AC2 capacity 5 refuses the 6th | `CapacityRuleTest` 5/4, 5/5 | `VehiclePlacementIT` persisted count stays 5 | place 6th → 409 `HUB_FULL` | — | — |
| AC3 BR23 refusal and margin warning | `CapacityRuleTest` 80/79/70/60/59 | `HubCapacityIT`, `HubCapacityConcurrencyIT` | capacity change → 200, 200+warning, 409 | warning and refusal shown | — |
| AC4 invalid input, nothing saved | `HubTest` field errors | row count unchanged | 422 `VALIDATION_FAILED` with `fields` | field errors announced | — |
| AC5 other organization, even by id | — | `HubTenantIsolationIT` (no scope, scope A, scope B, operator) | 404 for read/list/place/change | — | — |
| AC6 last place race | — | `VehiclePlacementConcurrencyIT` | (no; concurrency is proven at IT level) | — | not needed |

k6 is not used: no SLO targets hubs (SLO2 is WW-29's search). SLO4-style concurrency is proven with Testcontainers.

## Boundary values (oracles from the Spec, not from the code)

- Per hub (BR11, N1): capacity 5 with 4 → accepted; with 5 → refused.
- BR23 (Spec §3.2.4 example, A = 0.75 product-baseline): 60 allocated vehicles → 80 no warning; 79 warning; 70 warning; 60 warning (hard limit met exactly); 59 refused.
- Capacity ≥ 1 (AC1): 0 refused, 1 accepted. Upper bound: only if RQ-06 sets one.
- Capacity decrease to exactly the vehicles at the hub → accepted (BR11); one below → refused (RQ-08).

## Concurrency tests (PostgreSQL, real parallel transactions)

1. Last place: hub capacity 5 with 4 vehicles; 2 threads place different vehicles, released together by a latch; repeat 50 times on fresh data; plus 20 threads at once. Assert per run: exactly one success, persisted count = 5.
2. Two decreases, one organization: 60 allocated (none parked, so BR11 does not interfere), hubs 40 + 30 (sum 70); thread 1 lowers hub 1 to 30, thread 2 lowers hub 2 to 25. Alone each passes (60, 70 → 60 and 65); together 55 < 60. Assert: one refused, persisted sum ≥ 60.
3. Placement vs decrease, one hub: hub at 4/5; one thread places a vehicle, the other lowers capacity to 4. Assert I1 on persisted rows: never 5 vehicles with capacity 4.
4. Deadlock watch: mixed run of 1–3 for 30 seconds; no deadlock errors (any would show a lock-order breach).

Assertions read persisted state (I1–I3, [data-model.md](data-model.md)) after the threads join.

## Two-tenant test

Organizations A and B, one hub each, app role without BYPASSRLS. Under scope B: `find(hubA)` empty, `list()` excludes A, `placeAtHub(vehicleB, hubA)` → `HUB_NOT_FOUND`, capacity change on hub A → 404. Under no scope: nothing. Operator scope: both. Negative control: the test fails if the policy is dropped.

## Test data

Synthetic only: fixed UUIDs, fictitious hub and organization names. The 60-vehicle fixture for BR23 is generated in the test, independent of the WW-77 seed. The seed itself is checked by `SyntheticDatasetTest` and `SyntheticDataLoaderIT` (4 hubs; Hospital 48 placed in 40 + 30; University 29 in 25 + 20; 23 unallocated with no hub, inactive).

## Which checks prove it

`make test` (unit, ArchUnit), `make integration` (IT, Cucumber, migration), `make frontend-build`, `make e2e` (Playwright + axe; `@axe-core/playwright` is not yet a dependency of `app/e2e`, adding it is the team's call).

## Not tested here, and why

- Allocation (WW-13), relocation (WW-33), client rule capacity (WW-23), returns and the full-hub extension (WW-88): those stories own the operations and test AC3/BR11 for them by calling the published check. WW-105 tests the check directly.
- The behaviour at a second full hub (PR #80 review point 3, WW-88).
- Search by hub (WW-29).
- Vehicle activation as a product operation (WW-91).
- Performance under load: no hub SLO.
