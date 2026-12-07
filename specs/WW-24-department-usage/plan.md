> Status: Draft for review, not approved. Prepared 2026-12-07.

# Implementation Plan: WW-24 — Department usage vs quota

**Branch:** `WW-24-department-usage` | **Date:** 2026-12-07 | **Spec:** [spec.md](spec.md)

## Summary

This plan adds a read-only view in a new `reporting` module. It is one GET endpoint and one frontend page in the client-manager area. The view asks `organization.api` for the caller's departments and their quotas, and asks `booking.api` for the simultaneous-use count of each department and, for a period, the completed trips. It writes nothing and adds no tables.

**Status: blocked until the spec is approved and until WW-22, WW-23 and WW-30 (US1) and WW-88 (US2) publish their contracts.** Every engineering choice below is *proposed, pending review*.

## Technical context (from the real code at cf86b0f)

- **Language and framework:** Java 21 and Spring Boot 4 in `app/backend`, and React/TypeScript with Vite in `app/frontend`.
- **Existing modules:** `api`, `fleet`, `iam`, `organization` and `telemetry` exist under `app/backend/src/main/java/pt/ua/workwheels/`. **`reporting` and `booking` do not exist yet.**
- **Organization API today:** `organization/api` has `Membership`, `MembershipService`, `Role` and `TenantContext` only. There is no department list and no quota query.
- **Membership model:** `Membership` holds a single `departmentId` (`organization/api/Membership.java`). The department attribution in BR19 therefore cannot come from the current membership. It must be the department stored on the booking.
- **Departments:** the `department` table is in `V3__identity.sql:12-17`, with a default department per organization in `V8__default_department.sql`. **It has no RLS policy** (V7 covers `vehicle` and `vehicle_attribute` only, `V7__tenant_row_level_security.sql:8-9,17-18`).
- **Tenant scope:** `TenantContextFilter` (`iam/TenantContextFilter.java:37-40,73-90`) binds `CLIENT_MANAGER` and `EMPLOYEE` to their single organization, binds `FLEET_MANAGER` and `TECHNICIAN` to all organizations, and gives every other role no scope. `TenantTransactionManager` sets `app.organization_id` and `app.cross_organization` when a transaction begins (ADR 0016).
- **Errors:** RFC 9457 through `api/Problems.java`, with a `code` extension (ADR 0016).
- **Architecture tests:** `ArchitectureTest.java` has rules for `fleet` and `organization` only, and none for `reporting`.
- **Frontend:** the route `/app/client` requires `ROLE_CLIENT_MANAGER` (`app/frontend/src/App.tsx:9`). `ClientArea` (`app/frontend/src/pages/Areas.tsx:209-219`) shows a demo `Stats` card from `/api/v1/demo/client`.
- **E2E:** Playwright in `app/e2e/tests`. **There is no axe dependency yet.**
- **Storage:** PostgreSQL 18 (Testcontainers in the integration tests), with the backend connecting as the non-superuser `workwheels_app` (ADR 0016).
- **Performance goal:** SLO5, p95 below 800 ms with 25 concurrent users.
- **Scale:** the SLO population of 3 organizations, 6 departments, 60 vehicles and 10,000 historical bookings.

## Constitution check

| Principle | Status |
| --- | --- |
| 1. QA process: Gherkin ACs, unit tests for domain logic, integration tests for adapters | PASS in the design (see [test-strategy.md](test-strategy.md)). AC2's Gherkin cannot be finalised until Q2 is decided: **recorded, not resolved**. |
| 2. Domain isolation: framework-free domain, cross-module calls only through `api` | PASS in the design. `reporting` calls `organization.api` and `booking.api` only. A new ArchUnit rule is proposed (T005). |
| 3. Feature scope: implement only what is requested; no code for unassigned domains | **At risk.** `booking.api` does not exist. WW-24 must not create the booking module or its queries; it waits for WW-30. Recorded as a blocking dependency. |
| 4. Testing integrity | PASS. The oracles are hand-counted fixture values, independent of the implementation. |
| 5. Secrets and privacy | PASS. Synthetic fixtures only. |

**Gate result:** passes for the design. Implementation gates fail on open decisions Q1, Q2, Q5 and Q6 and on missing dependencies. These are recorded, not resolved.

## Module placement (proposed, pending review)

```text
app/backend/src/main/java/pt/ua/workwheels/reporting/
├── domain/                 # framework-free: DepartmentUsage, UsageLevel (below/full/over), Period, period clipping
├── application/            # DepartmentUsageQuery: calls organization.api + booking.api, assembles domain values
└── adapter/web/            # DepartmentUsageController (GET), response records, role check
app/backend/src/test/java/pt/ua/workwheels/reporting/...        # unit + IT
app/backend/src/test/resources/features/reporting/department-usage.feature
app/frontend/src/pages/DepartmentUsage.tsx (+ test)              # rendered inside ClientArea
app/e2e/tests/department-usage.spec.ts
```

- `reporting` has no `api` package of its own, because nothing calls it.
- If WW-89 or WW-90 creates `reporting` first, WW-24 adds to it and does not create a second skeleton.

## Data and migrations

- **No new table and no migration in WW-24.**
- Any index the count or trip queries need, for example on `booking (department_id, start, end)`, belongs to the WW-30 or WW-88 migration, at the next free Flyway version at merge time (V9 is taken by PR #84).
- If review decides that WW-24 must add such an index itself, it uses the "next free Flyway version at merge time" rule. No number is hard-coded.

## RLS and two-tenant isolation

- Bookings and trips get their own `ENABLE` + `FORCE` + policy in WW-30's migration (ADR 0016).
- `department` currently has none (I-5). Until WW-22 adds a policy, the `organization.api` department query must filter by the scope's organization explicitly. WW-24's two-tenant test catches either gap.
- The endpoint takes **no organization parameter**. The organization always comes from `TenantContext.current()`. A client manager therefore cannot even name another organization, and AC5 holds by construction. The two-tenant test proves it through HTTP.
- No per-department endpoint is planned. If one is added, another organization's department id returns 404 with no existence leak (ADR 0016).
- Role check (proposed, pending Q6): `CLIENT_MANAGER` only. Every other role gets 403 `ACCESS_DENIED`, and unauthenticated callers get 401.

## Concurrency and locking (ADR 0003)

- The endpoint is a read. It takes **no locks**, in particular not the department row that booking locks (ADR 0003). Reporting must never serialize behind, or block, booking.
- Proposed, pending review: run the quota read and the count read inside one `@Transactional(readOnly = true, isolation = REPEATABLE_READ)`, so that all departments are read from the same snapshot. Under the default READ COMMITTED, a booking committed between the two reads could show use > quota for a moment, which would trigger a false "over" state.
- Booking guarantees the BR2 invariant. Reporting only displays it.

## Contracts

- **Provided:** [contracts/department-usage-api.md](contracts/department-usage-api.md).
- **Consumed:** each one is cited from its owner and not redefined. See the spec's Dependencies table and [research.md](research.md#consumed-contracts).

## Risks

| Risk | Mitigation |
| --- | --- |
| The view and booking enforcement count differently (Q1) | Consume WW-30's predicate. Run a cross-check integration test that books up to the quota and asserts that the view shows "full" exactly when the next booking is refused with `QUOTA_EXCEEDED`. |
| "Utilization" gets two formulas (Q2, Q8) | WW-90 owns the term. WW-24 uses "Use in period". |
| Cross-tenant leak through `department` (no RLS) | A two-tenant API test runs as `workwheels_app`. Escalate to WW-22. |
| BR19 attribution read from the membership instead of the booking | The fixture includes a transfer with an active booking. The test fails if the membership is used. |
| Late dependencies (WW-30, WW-88) | Split the story (Q4). US1 can be delivered without WW-88. |
| SLO5 on 10,000 bookings | Do the per-department count in the database (in WW-30's query). Measure with k6. |

## Complexity tracking

No constitution violations need justification. The only new structure is the `reporting` module, which ADR 0001 already plans for.
