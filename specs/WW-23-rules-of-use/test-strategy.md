> Status: Draft for review, not approved. Prepared 2026-12-07.

# Test strategy: WW-23

These are test designs. Nothing here has been executed.

## Levels per acceptance criterion

| AC | Unit (`make test`) | Integration, Testcontainers PostgreSQL (`make integration`) | Cucumber API (`make integration`) | Playwright + axe (`make e2e`) |
| --- | --- | --- | --- | --- |
| AC1 quota ≤ allocated | `QuotaPolicy` boundaries (TDD, RED/GREEN kept: quotas are a QA Manual critical rule) | save and refuse against real allocated count; previous value unchanged after refusal | scenario per boundary | set a quota; refusal message linked to the field |
| AC2 rules within limits; new bookings only | `RuleChange` limits (after RQ-01..05); `RuleDefaults` equals product baseline | fresh organization reads defaults; change bumps `version`; stale `version` → 409; `rulesFor` returns new values | change and read back | edit rules form |
| AC3 type not allowed | `Eligibility` resolution incl. empty configuration (after RQ-08) | `eligibleTypes` per department; unknown type refused; type-parity test with `VehicleType` | set types and read back | department types form |
| AC4 hub rule capacity | physical bound check | = physical saved, +1 refused; §3.2.4 example 80 / 70 warning / 59 refused through WW-105's check; RQ-06 case | scenario with warning | warning announced (`role="status"`) |
| AC5 lower quota below use | — | save accepted with existing bookings present (fixture rows inserted by test, or WW-30 tables once merged); bookings unchanged (row count and ranges identical) | scenario | — |
| AC6 only own client manager | — | role × organization matrix on every write endpoint: CLIENT_MANAGER(A) OK; CLIENT_MANAGER(B) 404 no data; EMPLOYEE, TECHNICIAN, FLEET_MANAGER, ADMIN 403; anonymous 401 | scenario per role | non-manager sees no rules page |
| Contract (FR-019, FR-020) | — | `lockQuota` outside a transaction throws; inside, a concurrent quota update waits until commit (two independent transactions, synchronized start) | — | — |

## Boundary values

| Value | Accepted | Refused |
| --- | --- | --- |
| Quota (N allocated) | N; lower bound per RQ-07 | N + 1; below lower bound |
| Rule capacity (physical P) | P | P + 1; negative |
| Sum of effective capacities (N allocated) | N (warning), ⌈N / 0.75⌉ (no warning) | N − 1 |
| §3.2.4 example, N = 60 | 80 (no warning), 70 (warning) | 59 |
| Max duration, battery, turnaround, no-show, deposit | each limit exactly | limit ± 1 unit — **pending RQ-01..RQ-05** |
| Defaults | 120 / 20 / 10 / 15 / €10 for a new organization | — |

## Pairwise (T7)

Jira asks for PICT pairwise over department × vehicle type × rule. Here it applies to what this story produces: departments {default, other} × types {ELECTRIC_BIKE, CARGO_BIKE} × eligibility configuration {none, allow one, allow all / deny one} → expected `eligibleTypes`. Pairwise over booking outcomes belongs to WW-29/WW-30.

## Two-tenant test

Organizations A and B (synthetic), each with two departments, rules, eligibility rows and a hub. Under A's scope: every `UseRulesApi` method and every endpoint for B's ids returns empty / 404 with no data; an unfiltered `SELECT` on each new table returns only A's rows (RLS); writes to B's rows are refused by the policy. Operator scope sees both (BR17).

## Concurrency tests

- Quota update vs `lockQuota` held by another transaction: the update waits; after commit it sees a consistent row (proves the lock WW-30 relies on).
- Two concurrent quota updates of the same department: both serialize; final value is one of them; no lost validation.
- Two concurrent rules updates with the same `version`: exactly one succeeds, the other gets 409.
- Rule capacity vs allocation/relocation/return: per WW-105's F12 test design; WW-23 adds the rule-capacity operation to WW-105's concurrent matrix.
- **Not here:** concurrent last quota slot (WW-112, WW-30 AC5).

## Test data

Synthetic only: organizations "Client A", "Client B"; departments "General", "Administration"; hubs with small capacities (5, 3); vehicle counts chosen per boundary. Seeded per test; no personal data.

## Which checks prove it

`make test` (unit), `make integration` (integration + Cucumber, tags `@REQ_WW-23` and `@TEST_<key>` once QA creates the Tests), `make frontend-build` (screen builds, component tests), `make e2e` (Playwright + axe, WCAG 2.2 AA). `make lint` for format. ArchUnit runs in `make test`.

## Not tested here, and why

- Search hides ineligible types; booking refuses over quota, over max duration, low battery; no-show release; deposit hold: enforcement belongs to WW-29, WW-30, WW-87. They test against this story's contract.
- Existing bookings keep old rule values end to end: needs WW-30's booking table and snapshot (RQ-10); proven by WW-30.
- Concurrent last quota slot: WW-112.
- k6: no SLO names these endpoints; `lockQuota` cost is covered by WW-30's SLO1 run.
- Department usage vs quota display: WW-24.
