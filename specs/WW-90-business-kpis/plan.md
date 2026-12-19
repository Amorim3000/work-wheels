# Implementation Plan: WW-90 — Business KPIs for client managers

**Spec:** [spec.md](spec.md) | **Status:** Draft for approval (not approved) | **Date:** 2026-12-18

## Approach

Everything is read-only and lives in `reporting`, which reads other modules only through their `api` packages (AGENTS.md). The KPI arithmetic is a pure domain class, so the hand-computed fixture can test it without Spring or a database.

1. **Domain** `reporting.domain.BusinessKpis`: input = per-vehicle timelines (intervals of state and active flag, clipped to the period and to my allocation) and repair spans; output = the four KPIs, each `available` or not with a reason, plus numerator and denominator. No Spring, no JPA.
2. **Timelines** `reporting.domain.VehicleTimeline`: built from `fleet.api.VehicleLifecycleHistory.latestBefore(from)` (state at the start) and `changesBetween(from, to)` (changes inside), as C3 documents. A vehicle with no entry before a time has unknown, not active, time (FR-008). A `DEALLOCATED` entry ends my part of the timeline.
3. **Repair spans:** a new read port in maintenance, `maintenance.api.RepairTimes.resolvedBetween(from, to)` returns `(ticketId, openedAt, resolvedAt)` for `REPAIR` tickets whose `RESOLVED` event is inside the period, in the caller's scope (RLS). JDBC adapter on `maintenance_ticket` and `ticket_event` (the V10 comment already names this read).
4. **Application** `reporting.application.BusinessKpiQuery`: parses the period like `DepartmentUsageQuery` (same `UsagePeriod`), opens one read-only transaction in the caller's tenant scope, reads both sources, and turns a source failure into "unavailable" for the KPIs that need it (the WW-24 pattern).
5. **Web** `GET /api/v1/business-kpis` in `reporting.adapter.web`, gated like `/api/v1/department-usage` (`ReportingAccess.MANAGED_ORGANIZATION`), problem+json for 403/422, OpenAPI annotations.
6. **Target (Q-03):** if option A, a nullable `availability_target_percent` in `use_rules` with the PO's default, read through `organization.api.UseRulesApi`. The migration number is taken at implementation time, after the versions open PRs claim.
7. **Frontend:** "Business KPIs" section in the client manager area (same sectioned layout as Department usage), four tiles, period picker, "unavailable" with its reason, target next to availability.

## What each answer changes (prepared 2026-12-18, so the work starts as soon as the PO answers)

The answers to the open questions change one place each, so they do not block the rest. The domain takes them as parameters, and tests for both readings are written first, with the chosen one kept.

| Question | Option | Code change | Test change |
|---|---|---|---|
| Q-01 "time available" | A: literal `AVAILABLE` | `BusinessKpis.AvailabilityRule.LITERAL`: count only `AVAILABLE` intervals | the fixture expects 83.3 % |
| | B: serviceable (active, not `MAINTENANCE`) | `AvailabilityRule.SERVICEABLE`, plus ADR 0013 amended (team) | the fixture expects 91.7 % |
| Q-02 utilization before trips | A: history; "unavailable" until trips ship | `BusinessKpiQuery` marks utilization and uses per day unavailable when the period has no `IN_USE` interval and trips are not deployed (a feature flag removed when #162 merges) | a Cucumber row for "unavailable (trips not recorded yet)" |
| | B: trips module | `reporting` reads `booking.api.TripReads` for those two KPIs | a consistency IT: trip count equals the `IN_USE` entries |
| Q-03 target | A: per organization | migration: `use_rules.availability_target_percent` (nullable, default from the PO); `UseRulesApi` getter; WW-23 form field | an IT reads the default and an organization's value |
| | B: global | `RuleDefaults.AVAILABILITY_TARGET_PERCENT`; no migration | a unit test reads the constant |
| | C: none | the tile shows no target | none |
| Q-05 MTTR | resolved / opened | the `RepairTimes` query filters on the `RESOLVED` or the `OPENED` event | the fixture row for a repair that crosses the period edge |

#162 merged on 19 Dec, before the PO answered Q-02. So option A's "unavailable until trips ship" branch and its feature flag are not needed: only the history path is built. Q-02 still decides the source (lifecycle history or trip records).

## Module boundaries

`reporting` → `fleet.api.VehicleLifecycleHistory`, `maintenance.api.RepairTimes` (new), `organization.api.UseRulesApi`. Nothing else reaches into `reporting`. ArchUnit (`ReportingArchitectureTest`) already enforces it.

## Performance (SLO5)

One history read per request, bounded by the period (`ix_vehicle_lifecycle_organization_time`); one ticket read with an index on `ticket_event (event_type, occurred_at)` if the plan shows a scan. k6 scenario in WW-84 with 25 users, p95 < 800 ms.

## Tests

See [test-design/README.md](test-design/README.md). The order of work: domain tests from the hand-computed fixture first (they are the oracle), then the port and the IT, then Cucumber per criterion, then the page with Playwright and axe.

## Risks

- Q-01 and Q-02 change the numbers; implementing before they are answered means rewriting the oracle.
- Trips do not exist on `main`: the utilization path can be tested only with history rows written by the test, until WW-87/88 land.
