> Status: Draft — review consolidated 2026-12-07, team answers incorporated 2026-12-11; not approved (QA Manual §2.3 approval pending). Pending: XD-07, XD-19, XD-22, PO-24-1 to PO-24-4; developer contracts with WW-30, WW-23, WW-22, WW-88.

# Implementation Plan: WW-24 — Department usage vs quota

**Branch:** `WW-24-department-usage` | **Date:** 2026-12-07 | **Spec:** [spec.md](spec.md)

## Summary

A read-only view in the `reporting` module: one GET endpoint and one page in the client-manager area. It asks `organization.api` for the caller's departments and their configured and effective quotas, and `booking.api` for (Phase 1) the quota usage of each department at one instant and (Phase 2) the completed trips that overlap a period. It writes nothing and adds no tables, migrations, caches, async jobs or services.

Delivered in two phases of one story (reviewer decision, Q4):

- **Phase 1, current quota usage:** AC1, AC3, AC4, AC5. Needs WW-22, WW-23, WW-30.
- **Phase 2, historical usage:** AC2. Also needs WW-87 and WW-88.

Intermediate PRs are allowed; the story is done only when all five ACs are implemented and verified.

**Status:** blocked until the spec is approved and the producer contracts below exist. Choices below are Engineering recommendations unless labelled otherwise.

## Technical context (from the real code at cf86b0f)

- **Language and framework:** Java 21 and Spring Boot 4 in `app/backend`; React/TypeScript with Vite in `app/frontend`.
- **Existing modules:** `api`, `fleet`, `iam`, `organization`, `telemetry`. **`booking` does not exist yet; `reporting` arrives with WW-26 (PR #107, open on 2026-12-11).**
- **Organization API today:** `Membership`, `MembershipService`, `Role`, `TenantContext` only. `Membership` holds the *current* `departmentId`, so BR19 attribution must come from the booking (XD-08).
- **Departments:** table in `V3__identity.sql`, a default "General" department per organization in `V8__default_department.sql`. No RLS policy yet (V7 covers only vehicle tables); WW-22 adds it (XD-16).
- **Tenant scope:** `TenantContextFilter` binds `CLIENT_MANAGER` and `EMPLOYEE` to one organization and `FLEET_MANAGER`/`TECHNICIAN` to all; `TenantTransactionManager` sets `app.organization_id` when a transaction begins (ADR 0016).
- **Errors:** RFC 9457 via `api/Problems.java`, with `code` (ADR 0016, XD-14).
- **Frontend:** `/app/client` requires `ROLE_CLIENT_MANAGER` (`App.tsx`); `ClientArea` in `pages/Areas.tsx` shows a demo card today.
- **E2E:** Playwright in `app/e2e/tests`; no axe dependency yet.
- **Performance target:** SLO5, p95 < 800 ms with 25 concurrent users, on 3 organizations, 6 departments, 60 vehicles, 10,000 bookings.

## Constitution check

| Principle | Status |
| --- | --- |
| 1. QA process: Gherkin ACs, unit tests for domain logic, integration tests for adapters | PASS in the design ([test-strategy.md](test-strategy.md)). All five ACs have Gherkin. |
| 2. Domain isolation | PASS in the design. `reporting` calls only `organization.api` and `booking.api`; ArchUnit rule proposed (T005). |
| 3. Feature scope | PASS if WW-24 does not build booking queries itself. The usage count and trip query are produced by WW-30/WW-88 (developer contracts). |
| 4. Testing integrity | PASS. Oracles are hand-calculated (spec E1–E8). |
| 5. Secrets and privacy | PASS. Synthetic fixtures only. |

**Gate result:** design passes. Implementation gates: spec approval, PO approval of PO-24-1 (affects WW-30 too) and the producer contracts.

## Module placement

```text
app/backend/src/main/java/pt/ua/workwheels/reporting/
├── domain/        # framework-free: DepartmentUsage, QuotaState, Period (Lisbon dates -> UTC instants), clipping, vehicle-seconds sum
├── application/   # DepartmentUsageQuery: one read-only transaction, calls organization.api + booking.api
└── adapter/web/   # DepartmentUsageController (GET), response records, role check
app/backend/src/test/resources/features/reporting/department-usage.feature
app/frontend/src/pages/DepartmentUsage.tsx (+ test)    # rendered in ClientArea
app/e2e/tests/department-usage.spec.ts
```

- No `reporting.api` package: nothing calls it.
- WW-24 adds its own application service to WW-26's `reporting` module (domain/application/adapter) and extends `ReportingArchitectureTest`; it shares no service with the fleet dashboard or WW-117 (*Developer contract with the WW-26 developer*, [PR #107](https://github.com/Amorim3000/work-wheels/pull/107#discussion_r4874724319)). If WW-24 starts before #107 merges, it is stacked on #107's branch, never copied.
- Quota usage comes from WW-30's counting predicate through `booking.api`; reporting never re-implements Booking's rules (the PO made the same choice for the fleet dashboard, [PR #107](https://github.com/Amorim3000/work-wheels/pull/107#issuecomment-7556478492)).
- The endpoint takes no organization filter, so the `clientId`/`type` convention agreed for reporting views does not apply here.
- Clipping a trip to a period is simple domain arithmetic. If WW-90 already has the same helper, reuse it; do not create a shared abstraction just for this (Q8).

## How each figure is computed

- **`asOf`:** one instant per request, from an injected `Clock`.
- **Quota usage (Phase 1):** one call to the WW-30 `booking.api` read that returns, for the organization's departments at `asOf`, the count under the BR2 enforcement predicate (FR-002, FR-003). WW-24 adds no condition of its own.
- **Quota (Phase 1):** WW-23's read-only `DepartmentQuotaQuery.quotaOf(departmentId)` (split from `UseRulesApi`, which also carries the locking `lockQuota`) → `DepartmentQuota{configuredQuota, allocatedVehicles, effectiveQuota}` (WW-23 contract, commit f8bf3c0) returns configured and effective quota (XD-07). WW-24 uses `effectiveQuota` as given and never recomputes it.
- **State and percentage:** pure functions in `reporting/domain` (FR-005, FR-007).
- **Historical (Phase 2):** the WW-88 read returns Completed trips of the organization with `actualStart < periodEnd` and `actualEnd >= periodStart`, each with actual start/end and booking department. `reporting/domain` clips in whole seconds, sums per department, and counts trips with `periodStart <= actualEnd < periodEnd` (FR-008, FR-009).
- **Period:** `from`/`to` are Lisbon calendar dates; converted with `ZoneId.of("Europe/Lisbon")` at start of day, so DST days are 23 or 25 hours (spec E8).

## Data and migrations

- **No table, column or migration in WW-24.**
- Indexes the count or trip queries need (for example on booking department and interval) belong to WW-30/WW-88 migrations, named by purpose and taking the next free Flyway number at rebase (XD-20).

## Tenant isolation and access

- The endpoint has **no organization parameter**. The organization comes from the caller's Client Manager membership, resolved by `iam` (`ReportingAccess.MANAGED_ORGANIZATION`), never from `TenantContext`, which is a database scope (corrected 2026-12-12); extra parameters such as `organizationId` are ignored (AC5 by construction, XD-16).
- Role check: `CLIENT_MANAGER` only → else 403 `ACCESS_DENIED`; unauthenticated → 401 (XD-14).
- RLS: bookings/trips get policies in WW-30's migration; `department` in WW-22's (XD-16). The two-tenant test runs through HTTP as `workwheels_app` (no BYPASSRLS), so it catches a missing policy or filter.

## Concurrency and consistency

- The endpoint takes **no locks**, in particular not the department row booking locks (ADR 0003, XD-17).
- Quota and usage of the current section are read in one `@Transactional(readOnly = true, isolation = REPEATABLE_READ)` so all departments come from one snapshot; the historical section runs in its own read-only transaction. A failed statement aborts the whole PostgreSQL transaction, so FR-014's partial availability needs one transaction per section, with failures caught outside each boundary. Under READ COMMITTED, a booking committed between the two reads could show a false Over quota. Engineering recommendation, compatible with `TenantTransactionManager` setting the tenant before the transaction starts.
- Booking guarantees BR2; reporting only displays it.

## Unavailable sources

- If the quota or usage read fails, the current section is returned with `available: false` and no numbers. If the trip read fails, the same for the historical section. The other section is still returned. Never 0 (FR-014).

## Risks

| Risk | Mitigation |
| --- | --- |
| View and enforcement count differently | One predicate in WW-30, consumed by WW-24 (developer contract). Cross-check test: book to the quota, view shows Full; the next booking for an equivalent interval that passes every other check is refused with `QUOTA_EXCEEDED`. |
| PO rejects PO-24-1 (early/late return) | Only WW-30's predicate changes; WW-24's code does not. Fixture rows b11–b13 change expected values. |
| Two "utilization" figures | WW-24 never uses the word; labels are `Current quota usage`, `Historical usage`, `Vehicle-hours`, `Completed trips`. |
| Cross-tenant leak through `department` (no RLS yet) | Two-tenant API test as `workwheels_app`; WW-22 owns the policy. |
| BR19 read from the membership | Transfer rows in the fixture fail if the membership is used. |
| SLO5 on 10,000 bookings | Count and trip filter run in the database inside WW-30/WW-88 queries; measured with k6 (target, not yet measured). |

## Complexity tracking

No constitution violations. No new module: `reporting` comes from WW-26.
