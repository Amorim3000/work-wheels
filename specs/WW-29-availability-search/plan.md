> Status: Draft / Pending independent approval. The local implementation follows this plan where applicable; see [handoff.md](handoff.md) for executable results. The approval status is unchanged.

# Implementation Plan: WW-29 — Search available vehicles

**Branch**: `WW-29-availability-search` | **Date**: 2026-12-13 | **Spec**: [spec.md](spec.md)

## Summary

One read-only HTTP endpoint (`GET /api/v1/availability`) and one search page, both on top of a single availability query inside the `booking` module that WW-30 reuses under locks. The query combines existing reads (hubs, rules, quota, telemetry, freshness) with one new fleet read (hub candidates) and the `booking` table that WW-30 creates. No new table or column. One index, in V23, was added later for the reads (AD-29-05). Search takes no lock.

**Build order (ruling).** The `Availability` service, its reads and the alternatives are **code of WW-30's first pull request**; this plan owns only their text ([contracts/availability-query.md](contracts/availability-query.md)). WW-29's pull request adds the controller and validation, the security entry, the options read, the page, the counters, the SLO2 binding and the k6 change. Reason: any class under `pt.ua.workwheels.booking..` makes `ArchitectureTest` fail until `PersonBookingsPort` and `maintenance.api.VehicleBookingsQuery` are both implemented (`ArchitectureTest.java:116-150`), so WW-29 cannot merge before WW-30's first pull request; the Jira link "WW-29 blocks WW-30" is a request to the team (RQ-08).

## Technical context

- Java 21, Spring Boot 4, modular monolith; domain code framework-free (constitution principle 2); modules talk through `api` packages only.
- PostgreSQL 18 (Testcontainers `postgres:18-alpine` in tests); `timestamptz` and half-open `tstzrange`; exclusion constraint and GiST indexes come from WW-30's migration.
- Tests: JUnit and Testcontainers, Cucumber (`@REQ_WW-29`), jqwik, PICT, Playwright with axe, k6 (planned).
- Performance goal: SLO2 p95 < 300 ms (60 vehicles, 10,000 bookings, 50 users). Planned, not measured.
- Constraints: the search never locks, never writes, never calls `UseRulesApi.lockQuota` (it needs a writable transaction and takes the organization and department locks).

## Constitution check

| Principle | Check |
|---|---|
| QA process | Gherkin per AC in [traceability.md](traceability.md); unit tests for the rules; integration for the reads; approval of spec and plan before code (QA Manual §2.3) is open |
| Domain isolation | rules in `booking.domain` without Spring/JPA; reads reach other modules only through `fleet.api`, `organization.api`, `telemetry.api` |
| Scope integrity | no booking creation, no trip code; the fleet read and the route gate are requested from their owners, not built here |
| Testing integrity | oracles are independent of the implementation (independent test design is a later step, not done here) |
| Secrets and privacy | synthetic data only; no personal data in metrics or logs |

## Module layout (proposed)

```text
app/backend/src/main/java/pt/ua/workwheels/booking/
  domain/       Interval, BlockedInterval, VehicleFacts, BatteryRule, AvailabilityRules, AvailabilityLimits  (pure)
  application/  Availability (service), AvailabilitySearch (use case: validation, hub, rules, department), Alternatives
  adapter/web/  AvailabilityController, AvailabilityResponse, AvailabilityValidation (Problem Details mapping)
  adapter/jdbc/ AvailabilityReads (overlap, previous booking, quota maximum simultaneity)   -- domain, application and jdbc: WW-30's first PR

app/frontend/src/pages/Availability.tsx, availabilityFormat.ts (+ tests)
app/e2e/tests/availability.spec.ts
app/backend/src/test/resources/features/booking/availability.feature
app/load/k6-booking-flow.js  (route, parameters, type, response shape: needs QA approval, RQ-13)
```

The fleet read `fleet.api.HubVehicles.candidates` (A1) and the `booking` table are not created here (see Dependencies in the spec and [handoff.md](handoff.md)). An ArchUnit rule for `booking` (domain framework-free, only other modules' `api`) is expected to come with WW-30's first `booking` class. Booking reading `telemetry.api` is outside the arrows of Specification Table 4.4 (RQ-19).

## Request flow

```mermaid
sequenceDiagram
    participant P as Page
    participant C as AvailabilityController
    participant S as AvailabilitySearch
    participant A as Availability
    participant X as Other modules (read only)
    P->>C: GET /api/v1/availability?hubId&type&start&durationMinutes
    C->>S: caller subject
    S->>X: bookingDepartmentOf, department quota org, rulesFor
    S->>S: validate all fields (422 together)
    S->>X: Hubs.find (404 if empty)
    S->>A: search(request)
    A->>X: fleet candidates (A1 of WW-30's required-api-additions)
    A->>X: bookings overlap and previous booking (one statement each)
    A->>X: latest telemetry per surviving candidate
    A->>A: filter, battery rule, rank
    A->>X: quota decision (DepartmentQuotaQuery + max simultaneity)
    alt empty and type allowed
        A->>X: alternatives (probes, other hubs)
    end
    A-->>C: result
    C-->>P: 200 (no-store)
```

### Read budget per search (the SLO2 argument)

| Step | Read | Rows touched (SLO2 population) | Index relied on |
|---|---|---|---|
| department of the caller | membership by subject | 1 | membership key |
| rules and quota | `rulesFor`, `quotaOf` | 1 each | primary keys |
| hub | `Hubs.find` | 1 | hub primary key |
| candidates | fleet read by hub and type | at most about 15 vehicles of one hub (60 vehicles over 4 hubs), fewer per type | `ix_vehicle_current_hub` (V12); `ix_vehicle_organization` |
| overlap | `booking WHERE organization_id = :org AND vehicle_id = ANY(:ids) AND status IN (…) AND tstzrange(start_at, blocked_until,'[)') && :rb` | only bookings near the interval, not the ~170 per vehicle of history | `booking_no_overlap` GiST `(vehicle_id, tstzrange(start_at, blocked_until,'[)'))` partial on status (WW-30; tenant-independent, the explicit `organization_id` predicate is a filter) |
| previous booking (gap) | latest `blocked_until <= :start` per vehicle | one row per candidate | `booking_vehicle_previous (vehicle_id, blocked_until DESC)` partial, in WW-30's index list (RQ-15 only if `EXPLAIN` asks for more) |
| quota maximum simultaneity | overlapping department bookings | a handful | `booking_quota` GiST `(department_id, tstzrange(start_at, quota_end,'[)'))` partial (WW-30) |
| telemetry | `LatestTelemetryQuery.findByVehicleIds` (A7 batch read, single query) | at most about 15 | telemetry state primary key; required upfront for SLO2 (`performance-slo2-design.md:30` forbids N+1) |
| alternatives (empty results only) | up to 20 probe evaluations, up to 10 hubs | bounded | same indexes |

Round trips for a non-empty search: constant `O(1)` (~8–9 statements total, zero N+1). Empty results skip telemetry in `otherHubs` when `!startsNow` and batch `findByVehicleIds` when `startsNow` (bounded by the constants in [contracts/availability-query.md](contracts/availability-query.md) §3.7). The test plan therefore includes an empty-heavy scenario.

## Transactions, locks and failure behaviour

- One read-only transaction per request under the caller's tenant scope (bound before the transaction, because the scope is read at transaction begin). Default isolation; the result is advisory and the booking re-checks under locks.
- Locks taken: **none**. No position in the global order. Global order: `account (SHARE for the acting user, UPDATE for admin) -> membership -> organization (SHARE inside lockQuota, UPDATE for allocation or capacity) -> department (UPDATE) -> maintenance advisory lock -> ticket -> booking -> trip -> vehicle (FOR NO KEY UPDATE) -> hub (FOR UPDATE) -> ledger_entry`; rows of one type ascending by id; `lockQuota` never after a booking, trip, vehicle or hub lock. `lockQuota` is never called from search; `DepartmentQuotaQuery.quotaOf` is used instead.
- `ASSIGN` (WW-30) runs the same rules inside its create transaction after `lockQuota` and the ascending vehicle locks; this plan does not change that order.
- Failure: no partial results. Telemetry or database failure → 500, rollback of nothing (nothing written). Validation and 404 happen before any booking read. A failure of the alternatives step alone gives empty alternatives on both routes; the step has no time limit of its own (RQ-21).
- Concurrency effect: two searches never block each other or a booking. A booking that commits during a search may or may not be seen; both are legal for an advisory answer.

## Data model and migrations

No new table or column. The original no-migration plan was superseded by AD-29-05: V23 adds a quota index and the query compares interval endpoints. Accepted by the PO on 2026-12-16; author-run query-plan and regression [evidence](test-design/performance/README.md) supports the change. Coordinate with WW-30 and renumber in dependency order (XD-20). See [data-model.md](data-model.md).

## Security

Role gate: one `SecurityConfiguration` entry for `GET /api/v1/availability` (and `/options`) with `hasRole("EMPLOYEE")` (iam owner). Department from `MembershipService.bookingDepartmentOf(subject)`. Tenant scope, RLS and the `404` rule as in the spec. `Cache-Control: no-store`. OpenAPI generated from the controller (springdoc), including the Problem Details examples.

## Observability

- `http.server.requests{uri=/api/v1/availability}` measures SLO2 (histogram buckets must include 300 ms; `application.yml` has them). `workwheels.api.requests` has no `uri` tag and is only the aggregate.
- New counter `workwheels.availability.searches{outcome=found|empty|quota|validation|hub_not_found|error}`; no subject, vehicle, hub or organization tag (XD-18).
- Timer `workwheels.availability.alternatives` (only for empty results) so the p95 of the common path and of the expensive path can be told apart.

## Frontend

`Availability.tsx`: form (hub select from `GET /api/v1/hubs`, type select from the options read, start "now" or date-time with offset handled in the browser's time zone, duration), `fields[]` mapped to inline messages tied to inputs with `aria-describedby`, result table, empty state, alternative buttons that refill the form, a visible "not a reservation" sentence. Pure formatting in `availabilityFormat.ts` with unit tests. The hand-over to the booking page is WW-30's (RQ-17). Navigation entry for EMPLOYEE follows the frontend's current navigation convention.

## Implementation order and integration

1. Contracts agreed (route and gate, fleet read A1, query contract, options read).
2. **WW-30's first pull request merges first**: `booking` table and migration, both ports, fleet read A1, and the `Availability` service (pure rules, ranking, reads, `search`, `assign`, alternatives) with their unit and integration tests.
3. WW-29: controller, validation and Problem Details; OpenAPI; security entry; options read.
4. Page and Playwright with axe.
5. k6 and `EXPLAIN` on the WW-84 dataset (WW-84 owns the run).

Build order of the family: WW-30, then WW-29, WW-31 and WW-87, then WW-88; WW-85 is independent.

Branch policy: implementation starts from the composed integration tree and rebases once Francisco's stack merges (WW-105, WW-23, WW-22 are prerequisites that are not on `main`).

## Risks

| Risk | Mitigation |
|---|---|
| Search and booking drift apart | one implementation, agreement test (spec SC-003) |
| `GET /api/v1/vehicles` gives a false SLO2 result today | the k6 probe would pass on the inventory with a client-manager token because parameters are ignored and a 200 array comes back; employees get 403. Change the script with the route (RQ-13) |
| Seeded telemetry becomes stale after 50 seconds, so a load run measures only the "unknown" path | the SLO2 run needs live simulator readings or a refresh step ([test-strategy.md](test-strategy.md)) |
| History of 10,000 bookings is all in the past, so overlap is never exercised | dataset must contain future bookings (proposed mix in test-strategy) |
| Per-candidate telemetry reads dominate latency | measure; then the batch telemetry read (WW-30 `required-api-additions.md` A7, owner Nuno) |
| Vehicles out on a trip are never offered for future starts | stated limit, RQ-05 |
| WW-29 merged before WW-30's first pull request turns the build red (ArchUnit) | order above; WW-29 branches from WW-30's merged result |
| Migration numbers collide | WW-29 has none; WW-30's number is taken at rebase |

## Complexity tracking

| Choice | Why | Simpler option rejected |
|---|---|---|
| New route instead of filters on the inventory route | keeps inventory semantics and roles; EMPLOYEE access | filters on `/vehicles`, see [research.md R1](research.md) |
| Alternatives computed by bounded probes | answers AC4 without a scheduler | none; an unbounded scan |
| One shared query with two purposes | prevents drift | two implementations |
