> Status: test design, 2026-12-11, independent agent. Derived from the requirements only; nothing implemented or run. Awaits approval of spec.md and plan.md.

# WW-13: concurrency and tenant-isolation test design

All cases run against real PostgreSQL (Testcontainers, production image), connected as the application role without superuser or BYPASSRLS (ADR 0016 addendum, XD-16). Every test first asserts `SELECT rolsuper, rolbypassrls FROM pg_roles WHERE rolname = current_user` = `false, false`.

Invariants asserted on **persisted rows** after all threads join, in a fresh operator-scope transaction:

- **A1 (all or nothing, FR-003)**: each request moved exactly k vehicles from `organization_id IS NULL` to its organization, or none. Checked by diffing the set of unallocated vehicle ids before and after, per request (the response's `allocatedVehicleIds` must equal the diff attributed to that organization).
- **A2 (no double allocation, AC5)**: no vehicle id appears in two responses; no vehicle allocated before the run changed organization (the update is conditional on `organization_id IS NULL`).
- **A3 (supply, SC-003)**: total newly allocated ≤ initially eligible.
- **A4 (BR23, SC-005)**: for every organization, F ≤ C (sum of effective capacities).
- **A5 (untouched columns, FR-008)**: state, `active`, `current_hub_id` of every allocated vehicle equal their values before; `version` increased by exactly 1 for allocated vehicles and 0 for the others.
- **A6 (no false shortage, FR-005 / SC-004)**: a request refused with `INSUFFICIENT_VEHICLES` reports `available` = number of eligible vehicles **at the time of the refusal**, and is only refused if fewer than k were eligible then.

## Determinism

- **Start barrier**: each request in its own thread and transaction (operator scope bound before `begin`), released together by a `CyclicBarrier`; repeated on fresh data. The spec asks for ≥ 20 runs; this design uses 50 for the two-request cases and 20 for the many-request case.
- **Forced order**: the allocation service is `@Transactional`, so to hold a transaction open the test wraps the call in an outer `TransactionTemplate` (the inner call joins it) and waits on a latch before commit. The second thread starts; the test polls `pg_stat_activity` until it shows `wait_event_type = 'Lock'` (5 s timeout, otherwise fail: "second request did not wait, lock missing"). Then the first commits or rolls back.
- Any `40P01` deadlock or unexpected `40001` fails the run and prints both threads' stacks (an XD-17 order breach).

## Concurrency cases

### C-1 Two organizations, shared supply (AC5)

| | |
| --- | --- |
| Racing | T1 allocate 6 to "Acme"; T2 allocate 6 to "Beta" |
| Setup | 10 eligible (AVAILABLE, unallocated, no ticket); both organizations C = 80, F = 0 |
| Locks (XD-17) | T1: organization Acme `FOR UPDATE` (inside `admitAllocation`) → vehicles ascending id. T2: organization Beta → vehicles ascending id. Organization locks do not conflict; the race is on vehicle rows, taken in the same order, so no cycle |
| Interleaving | both pass BR23; both try the lowest ids; the second waits on vehicle 1, then must see it taken |
| Expected | exactly one `200` with 6 ids; the other `409 INSUFFICIENT_VEHICLES`, `available: 4`; 4 vehicles stay unallocated |
| Invariants | A1, A2, A3, A5, A6 |
| Determinism | barrier, 50 runs; forced order both directions |

### C-2 Many organizations, demand above supply (SC-003)

| | |
| --- | --- |
| Racing | 5 organizations each allocate 3 at once |
| Setup | 10 eligible; each organization C = 80, F = 0 |
| Expected | exactly 3 requests succeed (9 vehicles), 2 are refused with `available: 1`. "Exactly 3" follows from A6: a request may be refused only when fewer than 3 are eligible |
| Invariants | A1, A2, A3, A6 |
| Determinism | barrier, 20 runs |

### C-3 Same organization, two allocations (AC5 + BR23)

| | |
| --- | --- |
| Racing | 2 × allocate 20 to "Acme" |
| Setup | C = 80, F = 50, 40 eligible |
| Locks | both: organization Acme `FOR UPDATE` first; the second waits before reading F |
| Expected | one `200` (F = 70, warning `HUB_MARGIN_LOW` since 0.75 × 80 = 60 < 70); the other `409 HUB_CAPACITY_BELOW_FLEET` (90 > 80); never F = 90 |
| Invariants | A1, A4 |
| Determinism | barrier 50 runs; forced order: hold T1 after `admitAllocation`, assert T2 blocks on the **organization** row (proves F is read under the lock) |

### C-4 Allocation racing a capacity reduction (FR-009)

| | |
| --- | --- |
| Racing | T1 allocate 10 to "Acme"; T2 lowers hub "North" 50 → 30 (WW-105 physical change, or WW-23 rule change once it exists) |
| Setup | C = 80 (North 50 + South 30), F = 60, no vehicles parked |
| Arithmetic | alone: T1 → F 70 ≤ 80 (warning); T2 → C 60 ≥ 60 (warning). Together: 70 > 60 |
| Locks | both organization row first (T2: organization → hub) |
| Expected | exactly one succeeds; the second gets `409 HUB_CAPACITY_BELOW_FLEET`; afterwards F ≤ C |
| Invariants | A4 |
| Determinism | forced order both directions; barrier 50 runs. Needs WW-105 on main |

### C-5 No false shortage while another allocation holds vehicles (FR-005, A6)

| | |
| --- | --- |
| Racing | T1 allocate 6 to "Acme" (held before commit); T2 allocate 4 to "Beta" |
| Setup | 10 eligible, ids 1–10 ascending |
| Expected, T1 commits | T2 `200` with ids 7–10 |
| Expected, T1 rolls back | T2 `200` with 4 vehicles; with the ascending-order rule (FR-006) and T2 re-reading after the wait, ids 1–4 |
| Never | T2 refused with `INSUFFICIENT_VEHICLES` while ≥ 4 vehicles were eligible |
| Note | test-strategy.md:46 says this test "decides whether the optional re-pick is needed". The oracle is the requirement (FR-005, SC-004), not the implementation: the test fails if a shortage is reported while supply exists. See README finding F-04 |
| Determinism | forced order (both commit and rollback variants) |

### C-6 Allocation racing a stale vehicle edit (WW-25 path)

| | |
| --- | --- |
| Racing | T1 reads vehicle V (version n) for an edit; T2 allocates V to "Acme" (version n+1) and commits; T1 then writes its edit with version n |
| Locks | vehicle row; optimistic `version` |
| Expected | T1 `409 VEHICLE_VERSION_CONFLICT`; V keeps `organization_id = Acme` (never written back to NULL) |
| Determinism | sequential with an explicit stale version; no barrier needed |

### C-7 Maintenance ticket opened during an allocation (FR-014) — needs WW-116

| | |
| --- | --- |
| Racing | T1 allocate 3 to "Acme"; T2 opens a non-blocking ticket on the second eligible vehicle |
| Setup | exactly 3 eligible |
| Locks (XD-17) | T1: organization → maintenance advisory lock of each vehicle (ascending id) → vehicles. T2: advisory lock → ticket → vehicle. The advisory lock serializes them |
| Expected | ticket first: T1 `409 INSUFFICIENT_VEHICLES`, `available: 2`. Allocation first: T1 `200`, the ticket records "Acme" (organization at creation, PO decision PR #84). Never: an allocated vehicle with an unresolved ticket whose `organization_id` is NULL |
| Determinism | forced order both directions |

### C-8 Allocation racing an initial placement of the same vehicle (I3 of WW-105)

| | |
| --- | --- |
| Racing | T1 allocates V to "Acme"; T2 places V at Acme's hub "North" |
| Locks | T1: organization → vehicle. T2: vehicle → hub. Common: the vehicle row. No cycle (placement never takes the organization lock) |
| Expected | T2 before T1 commits: `409 VEHICLE_NOT_PLACEABLE` (unallocated). T2 after: `200`. Never a vehicle with a hub and no organization |
| Determinism | forced order both directions. Needs WW-105 |

### C-9 Lock-order watch

30 seconds of mixed load on two organizations: allocations (C-1/C-3 shapes), capacity reductions (C-4), placements (C-8). Assert no `40P01` and A2–A4 afterwards. It does not prove deadlock freedom in general (XD-17).

### Consumer-owned, not designed here

Quota save racing an allocation (organization `FOR SHARE` vs `FOR UPDATE`): WW-23. BR23 rule boundaries: WW-105.

## Tenant-isolation cases

Fixture: client organizations A ("Acme") and B ("Beta"), each with a hub and 2 allocated vehicles; 3 unallocated vehicles; the operator organization "Work Wheels".

### I-1 Allocation runs only in operator scope (RLS on `vehicle`, V7)

| Scope bound before the transaction | Sees unallocated vehicles | Conditional `UPDATE vehicle SET organization_id = A WHERE organization_id IS NULL` (direct, as a forgotten role gate would) |
| --- | --- | --- |
| none | no | 0 rows updated |
| organization A | no | 0 rows updated (USING hides NULL rows) |
| organization B | no | 0 rows updated |
| cross-organization (operator) | yes | updates |

This proves that even if the route gate were forgotten, a client scope cannot self-allocate. Negative control: in a throwaway database without the `vehicle` policy (or with `NO FORCE` as owner) the organization-A row updates, and the test must fail.

### I-2 HTTP role matrix (XD-14)

| Caller | `POST /organizations` | `POST /organizations/{A}/vehicle-allocations` | `POST /organizations/{B}/vehicle-allocations` | `GET /organizations` |
| --- | --- | --- | --- | --- |
| anonymous | 401 | 401 | 401 | 401 |
| FLEET_MANAGER | 201 | 200 | 200 | 200, all |
| TECHNICIAN | 403 | 403 | 403 | (today's behaviour; not changed by WW-13) |
| CLIENT_MANAGER of A | 403 | 403 | 403 | A only, no B (needs WW-22's `organization` RLS for the database safety net, see below) |
| EMPLOYEE of A | 403 | 403 | 403 | as CLIENT_MANAGER |
| ADMIN only | 403 | 403 | 403 | 200, metadata only (id, name, kind, default department), no allocation data |

For every 403: the body for B's real id equals the body for a random UUID apart from `instance` (no existence leak).

### I-3 Ids in path and body

| Case | Expected |
| --- | --- |
| FLEET_MANAGER allocates to a random organization id | `404 ORGANIZATION_NOT_FOUND` |
| FLEET_MANAGER allocates to the operator organization "Work Wheels" | `404 ORGANIZATION_NOT_FOUND`, same body as a random id |
| Body ids | none by design: the request carries only `vehicleCount` (and the optional `expectedAllocatedCount`); the system chooses the vehicles (FR-006), so no vehicle id from another tenant can be injected. A body with an extra `vehicleIds` field must not influence the pick (assert the picked ids are the lowest eligible) |

### I-4 Visibility after allocation

After allocating 2 vehicles to A: under scope A the repository and `GET /vehicles` show A's 4 vehicles; under scope B, B's 2 only; the 1 remaining unallocated vehicle is visible only in operator scope.

### I-5 Organization table

`organization` has no RLS until WW-22 lands (XD-16). Until then, "a client manager never sees another organization" rests on the explicit filter and the role gate only, and the RLS row of I-1 for `organization` cannot be written. Once WW-22 lands: under scope A, unfiltered `SELECT * FROM organization` returns only A.
