> Status: specification and independent test design still Draft / Pending independent approval. Approver: none. Implementation exists on the branch behind the documented proposals; that is not an approval and no Xray result is claimed. No Xray key is invented: `TBD-new (split of WW-44)` marks a Test that QA must create; in the Gherkin tags it is written `@TEST_TBD-new-split-of-WW-44-<part>`. The 74 designed scenarios below were not copied into `app/`; the smaller executable set is listed in [Implementation evidence](#implementation-evidence-2026-12-14).

# Traceability: WW-29

Umbrella Test **WW-44** ("AT-US09 — Availability interval overlap and isolation", To Do, `not-executed`) is the only Xray Test linked to WW-29. Jira says to split it per criterion before implementation (same pattern as WW-108 to WW-115, which are WW-30's and only cross-referenced here). The row-level detail (data, oracle source, expected result) is [test-design/oracle-matrix.md](test-design/oracle-matrix.md); scenarios are in the three files under [test-design/features/](test-design/features/) (74 scenarios, 160 example rows; counts per criterion in the test-design README). Levels: U unit, P property, I integration, C contract, A API (Cucumber), E end-to-end, Perf.

| Jira AC | Requirements (spec) | Scenarios (feature file; count) | Umbrella scenario | Xray Test | Level |
|---|---|---|---|---|---|
| AC1 filters, with battery | FR-004, FR-005, FR-009, FR-011, FR-012; BR1, BR4, BR17, BR20; UC1 | `WW-29-availability-search.feature`: AC1 (15), including quota (pending PO, RQ-04), battery now versus future (pending PO, RQ-03) and ranking | WW-44 sc1, sc3 | TBD-new (split of WW-44), AC1; the refusal-condition outline is also a PICT model ([test-design/availability.pict](test-design/availability.pict)) | A, I, U, P |
| AC2 turnaround | FR-005, FR-006; BR22, BR1 | same file: AC2 (5): 11:09/11:10/11:11, 40/41 minutes, quota excludes buffer, rule change 10 to 15 (`@pending_po`, RQ-23, XD-09) | WW-44 sc2 (**outdated**), sc3 | TBD-new (split of WW-44), AC2 | U, P, A |
| AC3 stale = "battery unknown" | FR-010; BR5; D-02, P-3 | same file: AC3 (5), all `@pending_po` (RQ-02, RQ-22) | **none** | TBD-new (split of WW-44), AC3 | U, A, I |
| AC4 nothing available | FR-013 to FR-015; UC1, S2 | same file: AC4 (8): next free start, gap too short, horizon, other hubs, quota cause, nothing created | **none** | TBD-new (split of WW-44), AC4 | A, I, P |
| AC5 invalid input | FR-002; BR3, BR26 | same file: AC5 (13): duration, start, malformed, all errors together, order 422 before 404 | WW-44 sc4 | TBD-new (split of WW-44), AC5 | U, P, A |
| AC6 tenant isolation | FR-003, FR-007; BR17, ADR 0016 | same file: AC6 (10): 404 equality, same identifiers in two organizations, alternatives leak, RLS without scope, role matrix (`@pending_po`, RQ-10) | WW-44 sc5 | TBD-new (split of WW-44), AC6 | A, C, I |

## Tests without a Jira acceptance criterion (from the test design)

| Item | Source | Scenarios | Xray Test | Level |
|---|---|---|---|---|
| Inventory route unchanged (FR-018) | Jira WW-29 design; Specification §5.1 | `WW-29-inventory-endpoint-unchanged.feature` (6), golden master from `main` 20e7711 | TBD-new (split of WW-44), INVENTORY | A, C |
| Advisory result: no-store, no write, repeatable, extra parameters ignored (FR-016) | Specification §3.1 | advisory scenarios (3) and concurrency cases C-3 to C-5 | TBD-new (split of WW-44), ADVISORY | A, I |
| Agreement search = booking (FR-017, SC-003) | Jira AC1 "actually book"; BR rules | `WW-29-search-booking-agreement.feature` (9, 21 rows); shared with WW-30, related Tests WW-108, WW-111, WW-113, WW-114 | TBD-new (split of WW-44), AGREEMENT | A, P, I |
| Page, accessibility, SLO8 (FR-019) | Jira WW-29 tests; SLO8 | Playwright with axe (no Gherkin; design in the test-design README) | TBD-new (split of WW-44), E2E | E |
| SLO2 latency (FR-021) | Table 4.2 | [test-design/performance-slo2-design.md](test-design/performance-slo2-design.md), k6 on the WW-84 dataset | TBD-new (split of WW-44), PERF | Perf |
| Concurrency and isolation cases | ADR 0016, XD-16 | [test-design/concurrency-and-isolation.md](test-design/concurrency-and-isolation.md): 12 concurrency or failure cases, 11 isolation cases | with the rows above | I, P |

## Implementation evidence (2026-12-14)

Executed on a composed tree that contains the dependency PRs (#109, #113, #106, #119) and WW-30's booking slice. The branch is stacked for review; the composition is not a pull request. Local result, not a staging or official SLO result.

| Criterion | Executable evidence | What it proves |
|---|---|---|
| AC1 filters, battery, ranking | `AvailabilitySearchIT` (ranking with no internal ids, inactive/maintenance/retired/in-use/relocating exclusions, eligibility), `features/booking/availability-search.feature` (AC1 scenario), `Bookings.test.ts` | Only active, eligible vehicles at the requested hub are listed; the battery is shown or flagged unknown |
| AC2 turnaround | `AvailabilitySearchIT.turnaroundIsTheSameAsBookingElevenOhNineRefusedElevenTenAccepted`, Cucumber AC2 | 11:09 is refused, 11:10 is accepted, and `nextFreeStart` follows the same rule |
| AC3 stale / unknown battery | `AvailabilitySearchIT.immediateBatteryThresholdAndFreshnessFollowTheBookingRules`, Cucumber AC3 (`@pending_po`, RQ-02/RQ-03) | 19% is refused for `now`, 20% accepted, stale and never-reported readings are `batteryUnknown` for later starts and refused for `now` |
| AC4 nothing available | `AvailabilitySearchIT.quotaExceededTakesPrecedenceAndOffersNoOtherHub`, `otherHubsAreNearestFirstAndNeverCrossTheTenantBoundary`, Cucumber AC4 (`@pending_po`, RQ-04) | Quota wins before vehicle availability, no other hub is offered on quota, nearest other hubs are bounded and ordered |
| AC5 invalid input | `AvailabilitySearchIT.validatesEveryParameterBeforeAnyLookupAndRefusesOtherRoles`, Cucumber AC5 | All bad fields together, 422 before 404, `MAX_DURATION` only after syntax checks, 30-day horizon, `now` |
| AC6 isolation and roles | same IT (foreign hub 404, two tenants, inventory unchanged), Cucumber AC6, `OpenApiIT` | EMPLOYEE only, 403 for other roles and for an employee without a department, no cross-tenant alternatives |
| Advisory, no reservation | `AvailabilitySearchIT.concurrentSearchAndBookingNeverFailAndTheFinalSearchReflectsTheBooking`, search/booking agreement assertions in the ranking test | A search writes nothing; a booking after a search re-checks and can win; the next search reflects it |
| Page and SLO8 | `app/e2e/tests/bookings.spec.ts` (3 Playwright tests, axe, one-screen flow) — result recorded in the PR | Search and confirmation stay on `/app/employee` |
| SLO2 latency | k6 `booking-flow` search step — result recorded in the PR, not in this file | Local p95 only; the official run remains with WW-84 |

Deviations from the task list, kept deliberately:

- There is one availability rule set, inside WW-30's `AvailabilityService`; the search calls `Availability.assign`, `VehicleSelector`, `QuotaPolicy` and the same refusal alternatives instead of adding a second implementation (T010–T025).
- Effective quota is `min(configured, allocated vehicles)`. With one allocated vehicle a fully booked interval therefore reports `QUOTA_EXCEEDED` before `NO_VEHICLE_AVAILABLE`; the turnaround acceptance case adds a second allocated vehicle elsewhere so the turnaround rule is the only variable. The precedence itself is asserted by `quotaExceededTakesPrecedenceAndOffersNoOtherHub`.
- For a quota refusal the next-free probe merges quota end candidates with vehicle `blocked_until` candidates, so a suggested time passes both rules and not only the quota rule.
- The search exposes no `vehicleId`; the employee confirms the same four body values and the system selects the vehicle (BR20).

## Umbrella Tests to split (QA decision)

WW-44 must be split into AC1, AC2, AC3, AC4, AC5, AC6, INVENTORY, ADVISORY, AGREEMENT, E2E and PERF. Which convention an umbrella follows (new Tests per criterion versus repurposing the umbrella as AC1, as WW-87 proposes) is QA's single decision for the family. The alternatives oracle is owned here (AC4 on the search route); WW-30's AC7 (Test WW-114) covers the same data on the booking 409 body, and the two must stay consistent.

## Conflicts between WW-44 and the story

- **Scenario 2** says the adjacent slot [11:00, 12:00) after a booking [10:00, 11:00) is accepted. With the approved 10-minute turnaround it is refused; 11:10 is the first free start (its own "coverage refinement 27 Nov" note, AC2, BR22). Must not be reused as an oracle.
- **No scenario** for AC3 (stale telemetry) or AC4 (alternatives). Both need new Tests; AC3 depends on RQ-02.
- **Scenario 4** ("invalid start and end times") speaks of an end; the request has a start and a duration (RQ-06).
- **Scenario 5** says "using its department identifier"; the request has no department parameter, the department comes from the caller, so the test uses the hub id plus an ignored extra parameter.
- Scenario 1 says "within my department"; department matters through eligible types and quota, organization through allocation and tenant scope.
