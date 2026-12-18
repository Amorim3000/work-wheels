> Status: Draft — review consolidated 2026-12-07; not approved. Pending: XD-06 (AC rewording, PO); XD-07 (PO); WW-15/WW-36 correction (QA).

# WW-13 — Test strategy

**Planned tests only. Nothing here has been written or executed; no result exists.** Follows the QA Manual: selective TDD (RED before GREEN for the critical rules), independent oracles, Gherkin for ACs, Xray traceability (D07: story acceptance needs executed and imported evidence).

## Critical rules (selective TDD, RED first)

All or nothing; never the same vehicle twice; BR23 called before the update and in the same transaction; eligibility; version bump. The other behaviour (UI wiring, invitation handoff) is tested after implementation.

## Levels per acceptance criterion

| AC (staged wording, Pending PO approval) | Unit | Integration (Testcontainers, real PostgreSQL, app user without BYPASSRLS) | Cucumber (`@REQ_WW-13`) | Playwright + axe |
| --- | --- | --- | --- | --- |
| AC1 allocate k | eligibility predicate | exact k previously NULL vehicles; state, `active`, `current_hub_id` unchanged; version +1 | "allocates k eligible vehicles within hub capacity" | allocation form happy path |
| AC1 margin | — | warning `HUB_MARGIN_LOW` returned, allocation done | "allocation below the margin warns" | warning visible |
| BR23 on allocation | (rule itself: WW-105) | refusal rolls back, no vehicle changed; new organization without hubs refused | "allocation beyond hub capacity is refused" | refusal message |
| AC2 shortage | — | 409 with `available`, zero rows changed, organization and hubs unchanged | WW-15 scenario (2 eligible, 3 requested) | shortage message shows 2 |
| AC3 first `CLIENT_MANAGER` | — | invitation targets the new organization's "General" (existing `ProvisioningIT` pattern, Authentik stubbed); provider down → 502, organization and allocation unchanged | "operator invites the first client manager" | invite form preset with new organization |
| AC4 invalid input | request validation | 422 `VALIDATION_FAILED`, nothing persisted | outline over invalid counts | field errors, axe clean |
| AC5 concurrency | — | see "Concurrency tests" | no (not deterministic) | no |
| AC6 access | — | 403 per role on create/allocate; two-tenant visibility via RLS | scenario per role | client manager has no allocation form |

## Numeric examples (oracles; derived from XD-01, not from the implementation)

| Case | Setup | Action | Expected |
| --- | --- | --- | --- |
| Silent | C = 80 (50 + 30), F = 50, 20 eligible | allocate 10 | 200, F = 60, no warning (3 × 80 = 240 ≥ 4 × 60 = 240) |
| Warning | same | allocate 11 | 200, F = 61, `HUB_MARGIN_LOW` (244 > 240) |
| Hard limit | same, 40 eligible | allocate 30 / 31 | 30 → 200 with warning (F = 80); 31 → 409 `HUB_CAPACITY_BELOW_FLEET` |
| New organization | C = 0, F = 0 | allocate 1 | 409 `HUB_CAPACITY_BELOW_FLEET` |
| Seeded organization below BR23 | C = 0, F = 12 | allocate 1 | 409 `HUB_CAPACITY_BELOW_FLEET` (XD-04 unaffected by WW-13) |
| Shortage | C = 80, F = 0, 2 eligible | allocate 3 / 2 | 3 → 409 `available: 2`; 2 → 200, 0 eligible left |
| Both fail | C = 0, 2 eligible | allocate 3 | 409 `HUB_CAPACITY_BELOW_FLEET` (BR23 first) |
| Eligibility | unallocated V1 `AVAILABLE` inactive, V2 `AVAILABLE` active, V3 `MAINTENANCE`, V4 `RETIRED`, V5 `IN_USE` | allocate 2 / 3 | 2 → V1 and V2, V1 still inactive; 3 → 409 `available: 2` |
| Already allocated | vehicle of "Beta" | allocate to "Acme" | never picked |
| Validation | — | count 0, −1, 1.5, "x", missing, 10 001 | 422 `VALIDATION_FAILED`, nothing changed |
| Double submit | F = 50 | two requests with `expectedAllocatedCount: 50` | first 200; second 409 `ALLOCATION_CHANGED` (if the guard is agreed) |

## Concurrency tests (integration, independent transactions, barrier start, repeated ≥ 20 runs)

1. **Different organizations, shared supply:** 10 eligible; "Acme" and "Beta" (each with C ≥ 6) allocate 6 at once. Expected: exactly one 200; the other 409 with `available: 4`; no vehicle id in both; total allocated 6.
2. **Many requesters:** S eligible, M organizations each asking k, M·k > S. Expected: no shared vehicle, total ≤ S, each organization has 0 or k new vehicles.
3. **Same organization:** C = 80, F = 50, two allocations of 20. Expected: one 200 (F = 70), the other 409 `HUB_CAPACITY_BELOW_FLEET`; never F = 90.
4. **Allocation vs capacity reduction (needs WW-105/WW-23 capacity change):** C = 80 (50 + 30), F = 60; allocate 10 while the 50-place hub drops to 30. Expected: exactly one succeeds; afterwards F ≤ C.
5. **No false shortage under contention (plan step 5):** 10 eligible; transaction A locks ids 1–6 and commits after B has started waiting; B asks 4. Expected: B gets ids 7–10, not a shortage. This test decides whether the optional re-pick is needed.
6. **Allocation vs stale vehicle edit (WW-25 path):** edit with a version read before allocation fails with its existing 409; `organization_id` stays set.
7. **Ticket opened during an allocation (FR-014):** 3 eligible, k = 3; a non-blocking ticket is opened on the second vehicle while the allocation holds its advisory lock, and in another run just before. Expected: either the ticket commits first and the allocation reports `available: 2`, or the allocation commits first and the ticket records the client organization; never an allocated vehicle with a ticket from before the allocation.

No test claims deadlock freedom in general (XD-17); each test proves its own pair.

## Two-tenant test (XD-16)

Two synthetic client organizations A and B plus the unallocated pool. A's `CLIENT_MANAGER`: cannot list or read B, cannot see unallocated vehicles, gets 403 on create/allocate. After allocating to A, B's vehicle list is unchanged.

## Owned here vs owned elsewhere

- **WW-13 owns:** everything above, i.e. that allocation calls the BR23 check in the right place and maps its outcomes.
- **WW-105 owns:** the BR23 rule and its boundary table (80/79/70/60/59), its own paths (registration, capacity change, placement), the allocated count (XD-02).
- **Consumer/integration tests owned by other stories:** capacity reduction refused because of allocated vehicles (WW-105, WW-23); quota after allocation (WW-23, depends on XD-07); booking with newly allocated vehicles (WW-30); activation of allocated vehicles (WW-91).
- **Not tested here:** invitation acceptance and Authentik behaviour (WW-85/WW-86); relocation (WW-33); performance (no SLO).

## Test data

Synthetic only: generated identifiers (`alloc-test-001…`), organizations with a random suffix as in `ProvisioningIT`. The shared seed is not a test oracle.

## Checks that will prove it (once implemented)

`make test`, `make integration`, `make frontend-build`, `make e2e`. Results go in the handoff (qa/handoff-contract.md) and Xray; nothing is claimed until run.
