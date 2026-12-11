> Status: test design, 2026-12-11, independent agent. Derived from the requirements only; nothing implemented or run. Awaits approval of spec.md and plan.md.

# WW-23: concurrency and tenant-isolation test design

All cases run against real PostgreSQL (Testcontainers, production image) as the application role without superuser or BYPASSRLS (ADR 0016 addendum, XD-16). Every test first asserts `SELECT rolsuper, rolbypassrls FROM pg_roles WHERE rolname = current_user` = `false, false`.

Invariants asserted on **persisted rows** after all threads join, in a fresh operator-scope transaction:

- **Q1 (BR2 at change time)**: every accepted quota save stored a value ≤ F as F was **when the save held its locks** (checked by forcing the order, since F can legitimately fall later, XD-07).
- **Q2**: `department.quota >= 0`.
- **R1 (atomic rules)**: the `use_rules` row equals exactly one submitted value set; `version` increased once per accepted change.
- **H1 (BR11)**: occupancy ≤ effective capacity for every hub. **H2 (BR23)**: C ≥ F per organization. **H4**: `0 <= rule_capacity <= physical_capacity`.
- **E1 (restrictions)**: the restriction set of a department equals exactly one of the submitted sets, never a union or a partial mix.

## Determinism

- **Start barrier**: one thread and one transaction per request (scope bound before `begin`), released by a `CyclicBarrier`; repeated on fresh data (30 runs unless stated).
- **Forced order**: for contract methods that are `Propagation.MANDATORY` (`lockQuota`, `HubCapacity.changeRuleCapacity`), the test opens the transaction, calls the method, and waits on a latch before commit. The second thread starts; the test polls `pg_stat_activity` until it shows `wait_event_type = 'Lock'` (5 s timeout, otherwise fail "did not wait, lock missing"). Then the first commits or rolls back. Both orders are run.
- Any `40P01` deadlock fails the run with both stacks (XD-17 order breach).

## Concurrency cases

### C-1 Quota save while a booking holds the department lock (ADR 0003, FR-020)

| | |
| --- | --- |
| Racing | T1 `UseRulesApi.lockQuota(Administration)` inside a transaction (stands in for WW-30's booking); T2 `PUT /departments/{Administration}/quota` 3 → 1 |
| Locks (XD-17) | T1: department `FOR UPDATE`. T2: organization `FOR SHARE` → department `FOR UPDATE`. T2 waits on the department row |
| Expected | T2 blocks until T1 ends; then saves 1. T1 read quota 3 throughout (a booking counts either the old or the new quota, never a mix) |
| Determinism | forced order (T1 first, held); assert T2 waits. Reverse: T2 held after its update, T1 `lockQuota` waits and then reads 1 |

### C-2 Quota save racing an allocation (organization lock, Q1)

| | |
| --- | --- |
| Racing | T1 allocation of 5 to "Client A" (WW-13; until then a test transaction that calls `HubCapacity.admitAllocation`, which takes the organization `FOR UPDATE`, and writes 5 allocations); T2 sets quota of "Administration" to 15 |
| Setup | F = 10 |
| Locks | T1: organization `FOR UPDATE` → vehicles. T2: organization `FOR SHARE` → department. Conflict on the organization row |
| Expected | T1 commits first: T2 sees F = 15, saves 15 (`200`). T1 rolls back: T2 sees F = 10, `409 QUOTA_ABOVE_ALLOCATION`. Never a quota of 15 accepted against F = 10 |
| Determinism | forced order, commit and rollback variants. Needs WW-105 (`admitAllocation`) |

### C-3 Two quota saves on the same department

| | |
| --- | --- |
| Racing | T1 sets 2, T2 sets 3 (F = 3) |
| Expected | both `200`; final value ∈ {2, 3}; each validated against F |
| Invariants | Q1, Q2 |
| Determinism | barrier, 30 runs |

### C-4 Two rules changes with the same version (FR-009)

| | |
| --- | --- |
| Racing | T1 max duration 90, T2 max duration 60, both with version v |
| Expected | one `200`, one `409 USE_RULES_VERSION_CONFLICT`; stored value = winner's; version = v + 1 exactly |
| Invariants | R1 |
| Determinism | barrier, 30 runs |

### C-5 Rule capacity change racing an initial placement on the same hub

| | |
| --- | --- |
| Racing | T1 `PUT /hubs/North/rule-capacity` 4; T2 WW-105 initial placement of vehicle V at "North" |
| Setup | North physical 5, no rule, 4 parked; another hub keeps BR23 out of the way |
| Locks | T1: organization → hub. T2: vehicle → hub. Common: hub row; no cycle |
| Expected | exactly one succeeds. T1 first: effective 4, T2 `409 HUB_FULL`. T2 first: 5 parked, T1 `409 HUB_CAPACITY_BELOW_OCCUPANCY` |
| Invariants | H1 |
| Determinism | barrier 50 runs + forced order both directions. Needs WW-105 |

### C-6 Rule capacity decreases on two hubs of one organization

| | |
| --- | --- |
| Racing | T1 sets "North" rule 30 (from physical 50); T2 sets "South" rule 25 (from physical 40) |
| Setup | F = 60, none parked; C = 90 |
| Arithmetic | alone: 70 and 75, both accepted with `HUB_MARGIN_LOW`. Together: 55 < 60 |
| Locks | both organization → own hub; organization row serializes |
| Expected | one `200` with warning, one `409 HUB_CAPACITY_BELOW_FLEET`; persisted C ∈ {70, 75} |
| Invariants | H2 |
| Determinism | barrier 50 runs + forced order (assert T2 waits on the **organization** row) |

### C-7 Rule capacity versus physical capacity on the same hub

| | |
| --- | --- |
| Racing | T1 client manager sets rule 15; T2 fleet manager lowers physical to 12 (WW-105) |
| Setup | physical 20, no rule, empty hub, F = 0 |
| Expected | T1 first: rule 15, T2 `409 HUB_CAPACITY_BELOW_RULE`. T2 first: physical 12, T1 `409 RULE_CAPACITY_ABOVE_PHYSICAL`. Never rule 15 with physical 12; the database CHECK must never be what refuses (a `23514` reaching the client is a failure) |
| Invariants | H4 |
| Determinism | forced order both directions; barrier 30 runs |

### C-8 Rule capacity decrease racing an allocation (BR23 across stories)

| | |
| --- | --- |
| Racing | T1 sets "North" rule 30 (C 80 → 60); T2 allocates 10 (F 60 → 70) |
| Expected | exactly one succeeds; afterwards F ≤ C |
| Determinism | forced order both directions. Needs WW-13 (or `admitAllocation` at contract level) |

### C-9 Two restriction updates on the same department (E1)

| | |
| --- | --- |
| Racing | T1 sets restricted = {CARGO_BIKE}; T2 sets restricted = {ELECTRIC_BIKE} |
| Locks | **not specified** by XD-17 or the contract (README finding F-03). A replace-all write (delete + insert) without a department lock can interleave into {CARGO_BIKE, ELECTRIC_BIKE} or fail with a duplicate key |
| Expected (oracle: a PUT replaces the set atomically) | both `200` (or one `409` if a version is added); final set equals exactly one submitted set; never a union; never a `500` |
| Determinism | barrier, 50 runs |

### C-10 Lock-order watch

30 seconds of mixed load on one organization: quota saves, `lockQuota` holders, rule-capacity changes, placements and physical changes (WW-105). No `40P01`; Q1–H4 hold afterwards. Not a proof of deadlock freedom (XD-17).

### Contract checks that are not races

- `lockQuota` called without a transaction throws `IllegalTransactionStateException` (FR-020).
- `changeRuleCapacity` called without a transaction throws (WW-105 contract, `Propagation.MANDATORY`).
- `UseRules` returned by `rulesFor` is immutable; a rule change committed after a caller's read does not change the object it holds.

### Not designed here (consumer-owned)

Concurrent last quota slot (WW-112), peak simultaneity (WW-30), snapshot survival across rule changes (WW-30/WW-87).

## Tenant-isolation cases

Fixture: client organizations A and B, each with departments "General" and "Administration", a `use_rules` row, one restriction row, and one hub; real PostgreSQL; application role without BYPASSRLS (asserted).

### I-1 RLS on the new tables (`use_rules`, `department_vehicle_type_restriction`)

| Scope bound before the transaction | Unfiltered `SELECT` on each table | Insert/update a row of A |
| --- | --- | --- |
| none | 0 rows | refused by policy |
| organization A | A's rows only | accepted |
| organization B | B's rows only | refused (WITH CHECK / USING) |
| cross-organization (operator, system) | all | accepted |

Negative control: in a throwaway database without the policy (or `NO FORCE` as owner), the scope-B row returns A's rows and the test must fail.

### I-2 `department` and `hub`

`department.quota` lives on `department`, whose RLS is delivered by WW-22 (FR-018). Until WW-22 lands, isolation of quota reads and writes rests only on the explicit filter and the role gate; I-1 cannot be written for `department` (README dependency). `hub` RLS is WW-105's (its I-1); WW-23 adds: under scope B, `HubCapacity.changeRuleCapacity(hubA, 5)` returns `HUB_NOT_FOUND` and hub A is unchanged.

### I-3 Published contract under another organization's scope

Under scope B, with A's ids:

| Call | Expected |
| --- | --- |
| `rulesFor(A)` | `Optional.empty()` |
| `quotaOf(AdministrationA)` | `Optional.empty()` |
| `lockQuota(AdministrationA)` | not-found exception, no data |
| `eligibleTypes(AdministrationA)` | **not specified** (README finding F-01). Must not be "catalogue minus visible restrictions": under scope B the RLS hides A's restriction rows, so that computation returns every type (fail-open). The test asserts it is neither the full catalogue nor A's real set; expected value to be fixed (not-found or empty) |

Each compared with the same call on a random UUID.

### I-4 HTTP role × organization matrix (XD-14)

| Caller | `GET/PUT /organizations/{A}/rules` | `GET/PUT /departments/{A dept}/quota` | `GET/PUT /departments/{A dept}/vehicle-types` | `PUT /hubs/{A hub}/rule-capacity` |
| --- | --- | --- | --- | --- |
| anonymous | 401 | 401 | 401 | 401 |
| CLIENT_MANAGER of A | 200 | 200 | 200 | 200 |
| CLIENT_MANAGER of B | 404 | 404 | 404 | 404 |
| EMPLOYEE of A | 403 | 403 | 403 | 403 |
| TECHNICIAN | 403 | 403 | 403 | 403 |
| FLEET_MANAGER | 403 | 403 | 403 | 403 |
| ADMIN only | 403 | 403 | 403 | 403 |
| CLIENT_MANAGER of A + FLEET_MANAGER (multi-role) | 200 | 200 | 200 | 200 (finding F-04: confirm a fleet manager who is also a client manager of A acts as client manager here) |

For every 404: body equals the body for a random UUID apart from `instance`, and contains none of A's values. After every refused write, A's rows are byte-identical to before.

### I-5 Ids that can cross tenants

- Path ids only (organization, department, hub); bodies carry values and type names, no ids.
- A restriction write for B's department under scope A must create no row. The data model has `department_vehicle_type_restriction.organization_id` "must equal the department's organization" with no constraint (`data-model.md:41`); RLS WITH CHECK on `organization_id = A` would accept a row `(department_id = B's dept, organization_id = A)`, and foreign-key checks bypass RLS. Test: as CLIENT_MANAGER of A, `PUT /departments/{B dept}/vehicle-types` → 404, and `SELECT count(*) FROM department_vehicle_type_restriction WHERE department_id = B's dept` (operator scope) unchanged. Also direct repository insert of such a row under scope A: expected refused (needs a composite FK or check, README finding F-02).

### I-6 Quota count F under a client scope

`DepartmentQuota.allocatedVehicles` comes from WW-105's count port under the caller's scope. Under scope A, F must equal the operator-scope count of A's vehicles (complete, because RLS shows A all its own vehicles); a test with vehicles of B and unallocated vehicles present proves they are not counted.
