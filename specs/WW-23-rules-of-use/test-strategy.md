> Status: Draft — review consolidated 2026-12-07; not approved. Pending: see [spec.md](spec.md) status line.

# Test strategy: WW-23

These are planned test designs. Nothing here has been executed and no evidence exists yet. Per the QA Manual: selective TDD for the quota rule (critical rule), oracles approved independently of the implementation, Gherkin scenarios, Xray traceability (`@REQ_WW-23 @TEST_<key>`).

## Levels per acceptance criterion (tests owned by WW-23)

| AC | Unit (`make test`) | Integration, Testcontainers PostgreSQL (`make integration`) | Cucumber API (`make integration`) | Playwright + axe (`make e2e`) |
| --- | --- | --- | --- | --- |
| AC1 quota ≤ F | `QuotaPolicy`: 0, F accepted; F + 1, −1 refused; effective = min(configured, F) (TDD, RED/GREEN kept) | save and refuse against the real count port; previous value unchanged after refusal; F lowered/raised → effective follows, configured kept | scenario per boundary | set a quota; refusal message linked to the field; configured vs effective shown |
| AC2 rules; new bookings only | `RuleChange` technical domain; product limits after RQ-01..04; `RuleDefaults` equals product baseline | fresh organization reads defaults; change bumps `version`; stale `version` → 409; `rulesFor` returns new values | change and read back | edit rules form |
| AC3 type not allowed | `Eligibility`: none / one / all restricted; unknown type | `eligibleTypes` per department; unknown type → 422 | set restrictions and read back | department types form |
| AC4 hub rule capacity | physical bound check | = physical saved, +1 → 409; below occupancy → 409; 0 on empty hub; clear → physical; §3.2.4 sums through WW-105's contract | scenario with warning | warning announced (`role="status"`) |
| AC5 lower quota below use | — | save accepted with existing bookings present (fixture rows, or WW-30 tables once merged); bookings unchanged (row count and ranges identical) | scenario | — |
| AC6 only own client manager | — | role × organization matrix on every endpoint: CLIENT_MANAGER(A) OK; CLIENT_MANAGER(B) 404 no data; EMPLOYEE, TECHNICIAN, FLEET_MANAGER, ADMIN 403; anonymous 401 | scenario per role | non-manager sees no rules page |
| Contract (FR-019, FR-020) | — | `lockQuota` outside a transaction throws; inside, a concurrent quota update waits until commit | — | — |

## Boundary values (oracles from BR2, BR11, BR23, §3.2.4, XD-07)

| Value | Accepted | Refused |
| --- | --- | --- |
| Configured quota (F allocated) | 0; F | F + 1 (409); −1 (422) |
| Effective quota | configured 8, F 6 → 6; F 9 → 8; F 8 → 8 | — |
| Rule capacity (physical P, occupancy O) | P; O; 0 when O = 0 and BR23 holds; null → P | P + 1; O − 1; −1 |
| Sum of effective capacities, F = 60 | 80 (no warning); 79, 70, 60 (warning `HUB_MARGIN_LOW`) | 59 |
| Max duration, battery, turnaround, no-show | technical domain edges (1 / 0..100 / 0 / 1) | 0 / −1, 101 / −1 / 0 — product limits **pending RQ-01..RQ-04** |
| Defaults | 120 / 20 / 10 / 15 / €10 for a new organization | — |

## Pairwise

Jira asks for pairwise over department × vehicle type × rule. Here it applies to what this story produces: departments {General, Administration} × types {ELECTRIC_BIKE, CARGO_BIKE} × restriction configuration {none, one, all} → expected `eligibleTypes`. Pairwise over booking outcomes belongs to WW-29/WW-30.

## Two-tenant test

Organizations A and B (synthetic), each with two departments, rules, restriction rows and a hub. Under A's scope: every `UseRulesApi` method and every endpoint for B's ids returns empty / 404 with no data; an unfiltered `SELECT` on each new table returns only A's rows (RLS); writes to B's rows are refused by the policy. Real PostgreSQL, application user without BYPASSRLS (XD-16).

## Concurrency tests (independent transactions, synchronized start; assert committed state)

- Quota update vs `lockQuota` held by another transaction: the update waits; after commit it sees a consistent row.
- Quota update vs allocation holding organization `FOR UPDATE`: the update waits and validates against the new F.
- Two concurrent quota updates of the same department: both serialize; final value is one of them; each validated.
- Two concurrent rules updates with the same `version`: exactly one succeeds, the other gets 409.
- Rule capacity vs placement/allocation: WW-23 adds the rule-capacity operation to WW-105's concurrency matrix.
- These prove the lock order per operation; they do not prove global deadlock freedom (XD-17).

## Owned by consumer stories (integration tests not in WW-23)

- Search hides ineligible types: WW-29. Booking refuses over effective quota (peak simultaneity, half-open, turnaround excluded), over max duration, ineligible type: WW-30. Low battery, deposit hold, no-show deadline min(start + no-show, end): WW-87.
- Existing bookings keep accepted values (snapshot, including type eligibility across transfers): WW-30; modify/extend revalidation: WW-31.
- Concurrent last quota slot: WW-112.
- Department usage vs effective quota display: WW-24.
- k6: no SLO names these endpoints; `lockQuota` cost is covered by WW-30's SLO1 run.

## Test data

Synthetic only: organizations "Client A", "Client B"; departments "General", "Administration"; hubs with small capacities (5, 3); vehicle counts chosen per boundary. Seeded per test; no personal data.

## Which checks will prove it

`make test` (unit, ArchUnit), `make integration` (integration + Cucumber), `make frontend-build` (screen builds, component tests), `make e2e` (Playwright + axe, WCAG 2.2 AA). `make lint` for format.
