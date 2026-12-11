> Status: Draft — review consolidated 2026-12-07; not approved.

# Test strategy: WW-105

These were planned test designs following the QA Manual (selective TDD, independent oracles, Gherkin with Xray traceability). They were implemented on 2026-12-11; where each one runs is in [traceability.md](traceability.md) and the results are in [handoff.md](handoff.md). Test file names differ from the plan: the isolation cases live in `hub/HubCapacityIT`, the concurrency cases in `hub/HubConcurrencyIT`, and the Cucumber scenarios in one file, `features/organization/hubs.feature`.

## Levels per acceptance criterion

| AC | Unit | Integration (Testcontainers, RLS active) | Cucumber (API) | Playwright + axe | k6 |
| --- | --- | --- | --- | --- | --- |
| AC1 register, visible to its organization only | `HubTest` (valid hub) | `HubRepository` round trip; RLS read by org A/B | register then list as A and B | register on hub page | — |
| AC2 capacity 5 refuses the 6th | `CapacityRuleTest` 5/4, 5/5 | `VehiclePlacementIT` persisted count stays 5 | place 6th → 409 `HUB_FULL` | — | — |
| AC3 BR23 refusal and margin warning | `CapacityRuleTest` 80/79/70/60/59 | `HubCapacityIT`, `HubCapacityConcurrencyIT` | capacity change → 200, 200+warning, 409 | warning and refusal shown | — |
| AC4 invalid input, nothing saved | `HubTest` field errors | row count unchanged | 422 `VALIDATION_FAILED` with `fields`, including unknown `organizationId` (AC4), nothing stored | field errors announced | — |
| AC5 other organization, even by id | — | `HubTenantIsolationIT` (no scope, scope A, scope B, operator) | 404 for read/list/place/change | — | — |
| AC6 last place race | — | `VehiclePlacementConcurrencyIT` | (no; concurrency is proven at IT level) | — | not needed |

k6 is not used: no SLO targets hubs (SLO2 is WW-29's search). SLO4-style concurrency is proven with Testcontainers.

## Boundary values (oracles from the Spec, not from the code)

- Per hub (BR11, N1): capacity 5 with 4 → accepted; with 5 → refused.
- BR23 (Spec §3.2.4 example, A = 0.75 product-baseline): 60 allocated vehicles → 80 no warning; 79 warning; 70 warning; 60 warning (hard limit met exactly); 59 refused.
- Capacity ≥ 1 (AC1): 0 refused, 1 accepted. No product upper bound (RQ-06 outcome); a value above the 32-bit integer range is a 422 field error.
- Capacity decrease to exactly the vehicles at the hub → accepted (BR11); one below → refused (`HUB_CAPACITY_BELOW_OCCUPANCY`).
- Physical 20 with rule 15: physical → 15 accepted; → 14 refused (`HUB_CAPACITY_BELOW_RULE`); → 25 accepted, rule stays 15 (XD-03).
- Rule capacity vs physical 20 (`CapacityRuleTest` and `HubCapacityIT` on `changeRuleCapacity`): rule 20 accepted; rule 21 → `RULE_ABOVE_PHYSICAL`, nothing stored. The DB CHECK `rule_capacity <= physical_capacity` refuses a direct write of 21. The WW-23 endpoint test (`409 RULE_CAPACITY_ABOVE_PHYSICAL`) is WW-23's.
- `F` counts every allocated vehicle: fixture with AVAILABLE, RESERVED, IN_USE, MAINTENANCE, inactive and RETIRED vehicles all allocated → `F` = their total (XD-02).
- Literal BR23 (XD-04 pending): 48 allocated, no hubs, register one hub of 30 → refused; nothing stored.
- Coordinates: latitude −90/90 accepted, −90.000001/90.000001 refused; longitude −180/180 accepted, beyond refused.

## Concurrency tests (PostgreSQL, real parallel transactions)

1. Last place: hub capacity 5 with 4 vehicles; 2 threads place different vehicles, released together by a latch; repeat 50 times on fresh data; plus 20 threads at once. Assert per run: exactly one success, persisted count = 5.
2. Two decreases, one organization: 60 allocated (none parked, so BR11 does not interfere), hubs 40 + 30 (sum 70); thread 1 lowers hub 1 to 30, thread 2 lowers hub 2 to 25. Alone each passes (60, 70 → 60 and 65); together 55 < 60. Assert: one refused, persisted sum ≥ 60.
3. Placement vs decrease, one hub: hub at 4/5; one thread places a vehicle, the other lowers capacity to 4. Assert I1 on persisted rows: never 5 vehicles with capacity 4.
4. Deadlock watch: mixed run of 1–3 for 30 seconds; no deadlock errors (any would show a lock-order breach).

Assertions read persisted state (I1–I4, [data-model.md](data-model.md)) after the threads join.

## Two-tenant test

Organizations A and B, one hub each, real PostgreSQL, application role without BYPASSRLS (XD-16). Under scope B: `find(hubA)` empty, `list()` excludes A, initial placement of a B vehicle at hub A → `HUB_NOT_FOUND` / 404, capacity change on hub A → 404. Role checks: TECHNICIAN registering → 403; ADMIN-only reading → 403. Under no scope: nothing. Operator scope: both. Negative control: the test fails if the policy is dropped.

## Test data

Synthetic only: fixed UUIDs, fictitious hub and organization names. The 60-vehicle fixture for BR23 is generated in the test, independent of the WW-77 seed. The seed itself is checked by `SyntheticDatasetTest` and `SyntheticDataLoaderIT` (4 hubs; Hospital 48 placed in 40 + 30; University 29 in 25 + 20; 23 unallocated with no hub, inactive).

## Which checks prove it

`make test` (unit, ArchUnit), `make integration` (IT, Cucumber, migration), `make frontend-build`, `make e2e` (Playwright + axe; `@axe-core/playwright` is not yet a dependency of `app/e2e`, adding it is the team's call).

## Not tested here, and why

- **Owned by consumer stories** (integration tests that call this contract; WW-105 tests the check directly only):
  - WW-13: allocation refused by BR23 (`HUB_CAPACITY_BELOW_FLEET`), all-or-nothing, concurrent with a capacity decrease.
  - WW-23: rule capacity changes (incl. effective 0 on an empty hub), quota ceiling reads the same `F`.
  - WW-33: relocation start clears `currentHub`; completion at a full destination → `409 HUB_FULL`, ticket stays IN_PROGRESS, retry works.
  - WW-87: trip start clears `currentHub`.
  - WW-88: return under BR11, concurrent returns to the last place, return racing a capacity decrease.
  - Umbrella WW-119 scenarios 4 (allocation/relocation) and 8 (relocation) move to those stories' Tests (QA decides).
- The behaviour at a second full hub (PR #80 review point 3, WW-88).
- Search by hub (WW-29).
- Vehicle activation as a product operation (WW-91).
- Performance under load: no hub SLO.
