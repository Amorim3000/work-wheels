> Status: Draft for review, not approved. Prepared 2026-12-07.

# WW-13 — Test strategy

Test designs only; nothing has been executed.

## Levels per acceptance criterion

| AC | Unit | Integration (Testcontainers, `*IT`) | Cucumber (`@REQ_WW-13`) | Playwright + axe | k6 |
| --- | --- | --- | --- | --- | --- |
| AC1 create + allocate k | eligibility predicate | `FleetAllocationIT` exact k, previously NULL; BR23 within capacity (WW-105 fixture) | scenario "allocates k unallocated vehicles" | happy path in Fleet area | no |
| AC2 shortage | — | `Shortage(available)`, zero rows changed | scenario with 2 available, 3 requested (WW-15) | shortage message shows number | no |
| AC3 first client administrator | — | invitation targets new org's default department (existing `ProvisioningIT` pattern, Authentik stubbed) | scenario "operator invites first client manager" | invite form preset (optional) | no |
| AC4 invalid input | request validation | nothing persisted (org count, vehicle NULL count unchanged) | scenario outline over invalid values | field errors visible, axe clean | no |
| AC5 concurrency | — | N parallel allocations, repeated ≥ 20 runs; plus edit-vs-allocation race (R2) | no (not deterministic in Gherkin) | no | no |
| AC6 access | — | 403 per role; two-tenant visibility via RLS | scenario per role | client manager does not see the form | no |
| BR23 on allocation (consumed) | owned by WW-105 | refusal rolls back allocation; warning at < 25 % margin | scenario (after RQ-1) | warning shown | no |

## Boundary values

- Available vehicles: 0, k − 1, k, k + 1 against requested k (WW-15: 2 available, 3 requested → refused, available 2).
- Count: lower bound per RQ-2 (0 / 1), non-integer, negative, missing.
- Name: blank, 1 char, 120 chars, 121 chars, duplicate, duplicate with different case (documents current behaviour, RQ-7).
- BR23: allocated = capacity (accepted), capacity + 1 (refused), allocated just above 0.75 × capacity (accepted with warning). Uses WW-105's boundary fixtures (80/70/59 example) where they fit.

## Two-tenant test

Two synthetic client organizations A and B plus the unallocated pool. Client manager of A: cannot list or read B, cannot see unallocated vehicles, gets 403 on creation/allocation. After allocating to A, B's vehicle list is unchanged.

## Concurrency tests

- Supply S unallocated, M threads each asking k with M·k > S, released together with a barrier; assert: no vehicle id in two organizations, sum allocated ≤ S, each organization has 0 or k vehicles. Repeat.
- Allocation vs a concurrent capacity reduction on the same organization (once WW-105's lock exists): invariant BR23 holds after both (PR #80 review point 3).
- Allocation vs stale vehicle edit: edit fails 409; allocation survives.

## Test data

Synthetic only: generated identifiers (`alloc-test-001…`), organizations named with a random suffix as in `ProvisioningIT`. No reuse of the shared seed's counts in assertions (the seed is not a test oracle).

## Which checks prove it

`make test` (unit), `make integration` (IT + Cucumber, one `mvn verify`), `make frontend-build`, `make e2e` (Playwright + axe). Results go in the handoff (qa/handoff-contract.md); no result is claimed until run.

## Not tested here, and why

- The BR23 check's own logic and the hub capacity hard limit: WW-105 (consumed).
- Invitation acceptance, Authentik behaviour, duplicate invitations: WW-85/WW-86.
- Relocation, activation, returns: WW-33, WW-91, WW-88.
- Performance (k6): allocation is a rare operator action with no SLO.
