> Status: Draft / Pending independent QA approval. The matrix remains design input; the table "Where each case runs" names the tests that execute it. QA approval is not claimed. Independent test designer, 2026-12-13; implementation evidence added 2026-12-16.

# WW-29: concurrency, isolation, failure and idempotency test design

Integration tests against real PostgreSQL (Testcontainers, production image), application role `LOGIN NOSUPERUSER NOBYPASSRLS`, Flyway as owner. Each test first asserts `rolsuper = false AND rolbypassrls = false` for the connected role; otherwise it fails (RLS would be untested). Clock injected and fixed (default "now" 2026-12-14T09:00:00Z). Invariants are asserted on **committed rows read in a fresh operator-scope transaction after every thread has joined**, never on responses alone.

The search is read-only and takes no lock (public contract). So most "concurrency" here is about the search not interfering with booking, and the booking invariant staying true when search results are stale. The booking race itself belongs to WW-30 (Test WW-112).

Invariants:
- **V1 (BR1, ADR 0003)**: for every vehicle, no two `CONFIRMED`/`STARTED` bookings have overlapping `[start, end + own turnaround)`.
- **V2 (BR2)**: for every department and instant, simultaneous `CONFIRMED`/`STARTED` bookings (unbuffered) <= effective quota.
- **V3 (no-write)**: the search leaves every table bit-identical (row counts + a hash of each tenant table + sequence values).
- **V4 (tenant)**: a response to an organization-A caller never contains an identifier, hub name, count or timing derived from organization B data.

## Concurrency cases

| # | Case | Setup | Attempts and sync | Asserted | Expected | Flakiness control |
|---|---|---|---|---|---|---|
| C-1 | Search never blocks on a held booking write | one free vehicle EB-1; thread W opens a transaction, inserts a booking for EB-1, **does not commit** (latch) | thread S starts a search; test polls `pg_stat_activity` that S is not `wait_event_type = 'Lock'`; S must finish within 2 s | S returned; EB-1 **is listed** (uncommitted invisible); after W commits a new search does not list EB-1 | pass in both orders, run 50 times | latch, not sleep; poll with a timeout; fail with a thread dump |
| C-2 | Search does not take row locks | as C-1 with W holding `FOR UPDATE` on the vehicle and the department row | S runs | S completes; `pg_locks` shows no lock granted to S's backend except `AccessShare`/`RowShare`-free reads (no `FOR UPDATE`/`FOR SHARE`) | no wait, no deadlock | query `pg_locks` while S is parked at a test hook after its reads |
| C-3 | Stale advice: listed vehicle is taken | EB-1 free; Marta searches (lists EB-1); Bruno books EB-1 and commits; Marta books | sequential with a barrier between search and booking | V1 on committed data; Marta's booking is refused as unavailable or assigned another vehicle | never two bookings on EB-1 | deterministic sequence; repeat with the race in both orders |
| C-4 | Many searches during many bookings (informational, not a gate: the 30 s soak is an invented bound) | 60 vehicles, 4 hubs; 20 booking threads, 30 search threads for 30 s | start barrier; fixed random seed (recorded) | V1, V2 at the end; every search ended 200 or an expected 4xx; no 5xx, no `40P01`/`40001`; each response internally consistent: ids unique, ordered by the ranking, count <= vehicles at the hub | zero violations in every run | seed in the report; assert per run, not "most runs" |
| C-5 | Search sees one consistent snapshot | writer toggles EB-1 between booked and free in a loop (commit each) | S repeats; for each response check "alternatives" are consistent with the list in the same response (a vehicle listed is never also the reason for `NO_VEHICLE_AVAILABLE`; `nextFreeStart` > requested start) | no response contradicts itself | zero contradictions over 1 000 searches | single snapshot per search is a property to assert, not assume |
| C-6 | Quota boundary under concurrent booking | quota 1; Marta searches (lists vehicle); two colleagues book in parallel | barrier | V2 holds; exactly one booking succeeds | WW-30 owns; here only asserts the search never writes quota | |
| C-7 | Repeat/idempotency | same search twice, with and without retries after a client timeout | N=100 | V3; identical lists, only `evaluatedAt` differs | identical | |
| C-8 | Telemetry failure injection | stub `LatestTelemetryQuery` throws on one vehicle, on all, then recovers | search ×3 | 500 with no vehicles for first two; 200 after recovery; V3 in all three | fail closed; no cache of the failure | stub, not a real outage |
| C-9 | Rules unknown | organization with no rules row | search | 500 (not "everything allowed") | fail closed | |
| C-10 | Quota read failure | stub throws from the department quota read | search | technical failure must not return partial availability | assert only that no vehicle is listed and nothing is written; status undecided | |
| C-11 | Restart / retry | kill and restart the application between a search and its follow-up booking | sequential | V1; the booking is decided only from committed state; the search left no residue | pass | Testcontainers app restart |
| C-12 | Clock edge | "now" resolved once; a search straddling the second a stale reading crosses the limit | fixed clock, two evaluations at limit and limit+1 s | 50 s fresh, 51 s unknown | deterministic | injected clock, no sleeping |

## Isolation cases

| # | Case | Setup | Assertion |
|---|---|---|---|
| I-1 | Cross-tenant 404 equality | org B hub vs random id | status 404, same JSON body except `instance`/echoed id; same `Cache-Control`; response size within 0 bytes after normalising the echoed id (no size side channel) |
| I-2 | RLS safety net | non-BYPASSRLS role, no tenant scope bound | the availability read returns zero vehicle, booking and hub rows; with scope A it returns only A rows; with scope B only B rows |
| I-3 | Same hub name in both orgs (corrected 2026-12-16: vehicle identifiers are unique across organizations, `uq_vehicle_identifier_ci`) | hub "Central" in A and B, different batteries, B booked | A's list shows A's vehicle and ignores B's booking; B's likewise |
| I-4 | Alternatives | B hub 100 m from A's hub with free vehicles | never named, counted or used for `nextFreeStart` |
| I-5 | System-scope reads (`FleetApi.findById`, `LatestTelemetryQuery` open system scope) | A passes only ids it read under its own scope | assert via a spy that the ids handed to those reads were all returned by the scoped read; a foreign id injected into the spy test is never fed back into a result |
| I-6 | Request parameters cannot widen scope | `organizationId`, `departmentId`, `hubId` of B in query and headers | ignored or 404; result unchanged |
| I-7 | Cross-user within one org | Marta, Bruno, same department | search reveals no booking id, owner, department or trip of another user; booking only reduces the list |
| I-8 | Cross-department within one org | Pediatrics and Rehabilitation both have quota | Pediatrics employee sees ELECTRIC_BIKE if all vehicle rules pass; unknown catalogue type is 422 |
| I-9 | Cache poisoning | A and B request the same URL within 1 s | different bodies; `no-store`; no shared cache key by URL only (check at the HTTP layer with a caching proxy in the test) |
| I-10 | Sessions | B's token with A's hub id | 404 identical to unknown; A's token after A is deactivated gets 401/403 per XD-14 (@pending_po) |
| I-11 | Logs and metrics | grep captured logs and the metric tags for the hub name, vehicle identifier, organization id | none (FR-023, XD-18) |

## Where each case runs (2026-12-16)

Classes are in `app/backend/src/test/java/pt/ua/workwheels/booking/availability/` unless another story is named. "Differs" says what the test does not do as designed above.

| Case | Test | Differs |
|---|---|---|
| C-1, C-2 | `SearchConcurrencyIT.aSearchNeitherWaitsForNorSeesAnUncommittedBooking` | the writer holds the locks until the search has answered, so waiting would time out; no polling of `pg_locks` |
| C-3 | `SearchConcurrencyIT.aVehicleTakenAfterTheSearchIsNotBookedTwice` | |
| C-4 | `SearchConcurrencyIT.searchesAndBookingsTogetherKeepTheBookingRules` | bounded by requests, not by 30 s |
| C-5 | `SearchConcurrencyIT.anAnswerNeverContradictsItselfWhileBookingsChange`, 1,000 searches | the list and the alternatives are two transactions: the test checks the property, the design does not guarantee one snapshot |
| C-6 | WW-30 `BookingConcurrencyIT` | owned by WW-30 |
| C-7 | `SearchConcurrencyIT.repeatingASearchGivesTheSameAnswerAndWritesNothing` | |
| C-8 | `AvailabilityFailureIT.telemetryFailingForOneVehicleOrForAllFailsTheSearchUntilItRecovers` | |
| C-9 | `AvailabilityFailureIT.anOrganizationWithoutRulesDoesNotAllowEverything` | |
| C-10 | `AvailabilityFailureIT.anUnreadableQuotaIsNotTreatedAsFullNorAsFree` | the status is now decided: 500 `INTERNAL_ERROR` |
| C-11 | `AvailabilityRestartIT` | the Spring context restarts, not the process |
| C-12 | `SearchDecisionTest.aReadingGoesStaleBetweenTwoSearches` | |
| I-1 | `AvailabilityApiIT.aForeignHubCannotBeToldFromAnUnknownOne` | |
| I-2 | `AvailabilityApiIT.withoutATenantScopeTheDatabaseReturnsNoRows` | |
| I-3 | `AvailabilityApiIT.twoOrganizationsWithTheSameHubNameEachSeeOnlyTheirOwn` | |
| I-4 | `AvailabilityApiIT.aNearerHubOfAnotherOrganizationIsNeverSuggestedOrCounted` | |
| I-5 | `AvailabilityFailureIT.telemetryIsAskedOnlyAboutTheCallersVehicles` | |
| I-6 | `AvailabilityApiIT.parametersCannotChangeTheOrganizationOrTheDepartment` | |
| I-7 | `AvailabilityApiIT.aColleaguesBookingHidesTheVehicleAndNothingElseIsToldAboutIt` | |
| I-8 | `AvailabilityApiIT.anotherDepartmentsBookingsDoNotUseMyQuota` | |
| I-9 | `Cache-Control: no-store` asserted in `AvailabilitySearchIT` and `AvailabilityApiIT` | **not run** with a caching proxy |
| I-10 | `AvailabilityApiIT.aDeactivatedAccountCannotSearch` | 403; the oracle is still `@pending_po` |
| I-11 | `AvailabilityApiIT.logsAndMetricsCarryNoIdentifiers` | |
| P1 to P11 | `AvailabilityPropertiesTest`; P1 and P2 also on PostgreSQL in `AvailabilityAgreementIT` | |

The stateful sketch below was not built: P3 and P4 and the 150 states stored in PostgreSQL cover single changes, not command sequences.

## Property-based (jqwik) statements
Generators: vehicle state/active/relocation/type/hub/org, booking lists (status, interval, own turnaround), rules (max duration, min battery, turnaround), quota, battery and reading age, request. Seeds recorded; shrunk counterexamples saved.
- **P1 oracle equality**: for every generated state and request the search result equals the independent oracle (`AvailabilityOracle`, rules 1-7 of the oracle matrix).
- **P2 agreement**: with no concurrency, `search.size >= 1` iff booking accepted; the assigned vehicle equals `search.first`.
- **P3 monotonicity (metamorphic)**: adding a CONFIRMED booking never adds a vehicle to the result; cancelling one never removes one.
- **P4 turnaround boundary**: for any existing booking end E and request start S: listed iff `S >= E + turnaround` (and symmetric before a later booking).
- **P5 duration shrink (metamorphic)**: if a vehicle is listed for duration d it is listed for every d' in [1, d] at the same start.
- **P6 time shift**: shifting every booking and the request by the same Duration (future only, no battery) leaves the result unchanged.
- **P7 other-org invariance**: adding, removing or changing any data of another organization leaves the response bytes unchanged (except `evaluatedAt`).
- **P8 order independence**: the result does not depend on the insertion order of vehicles and bookings.
- **P9 no-future-battery**: for a future start, changing any battery/telemetry value changes the displayed battery only, never the set of listed vehicles; for "now", the set depends only on fresh battery >= minimum.
- **P10 alternatives soundness**: every suggested next free start, when searched, lists >= 1 vehicle; no earlier start (within the candidate bound) lists one; every suggested other hub, when searched with the requested interval, lists >= 1.
- **P11 idempotence**: search twice gives equal lists.

## Stateful / model-based sketch
Model = (vehicles at hubs, bookings with intervals, department quota, telemetry per vehicle, clock). Commands: `addVehicle`, `setState`, `deactivate`, `relocate`, `book(vehicle, interval)`, `cancel`, `releaseNoShow`, `reportTelemetry(percent, age)`, `advanceClock`, `changeRules`, `search(request)`. After every command run `search` for a generated request and compare the result with the model's oracle (P1); run the booking for the same request in a rollbacked transaction and check P2. Any command sequence is shrunk to a minimal counterexample.

## Mutation-testing targets (PIT), described by rule
Changed or new Java rules only (the booking module's availability rules). Each mutant below must be killed by at least one designed test:
- the half-open overlap comparison (`<` vs `<=`; start/end swapped) -> killed by 11:09/11:10 and 40/41 minute rows;
- adding or omitting the turnaround on either side; using a global instead of the organization's turnaround;
- the freshness comparison (`>` vs `>=`) -> 50 s vs 51 s row;
- the battery threshold (`>=` vs `>`; 19/20) and the "now only" condition;
- the horizon (`<=` vs `<`) and "past" checks;
- status filter (Cancelled/Released counted as blocking; there is no Completed status);
- hub equality, organization equality, caller department quota;
- quota: `>` vs `>=`, counting overlapping bookings instead of simultaneous, including the turnaround in the quota range;
- ranking comparators (gap, 60-minute switch, battery, unknown-last, id);
- alternatives: candidate limit, horizon cut-off, other-org leakage, ordering by distance.
Surviving mutants are reviewed by hand; equivalent mutants are recorded, not hidden.

## PICT
Two models in [pict/](pict/) replace the first one (2026-12-16), which masked faults: only 3 of its 267 rows had a vehicle that could be listed. `availability-valid.pict` combines valid values only, 3-way over the whole model; `availability-single-fault.pict` breaks exactly one rule per row, 2-way. Seed 29. Each row runs as search AND booking, in memory and on PostgreSQL. `pict/coverage.py` measures the covered combinations without using PICT.
