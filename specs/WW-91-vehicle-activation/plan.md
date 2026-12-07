> Status: Draft for review, not approved. Prepared 2026-12-07.

# Implementation Plan: WW-91 — Activate, deactivate and retire vehicles

**Branch:** `WW-91-vehicle-activation` | **Date:** 2026-12-07 | **Spec:** [spec.md](spec.md) | **Base:** `origin/main` @ cf86b0f

Every engineering choice below is **proposed, pending review**. Product points stay open in [review-questions.md](review-questions.md).

## Summary

The fleet module gains three operations (activate, deactivate, retire) on the existing `Vehicle` aggregate. It also gains an append-only lifecycle history written in the same transaction as every state/flag change, and a `fleet.api` signal that tells booking a vehicle was withdrawn. The booking-side reassignment is a proposed `booking.api` operation to agree with the WW-30 owner. WW-91 does not write it until [Q1](review-questions.md#q1-who-builds-the-bookingapi-reassignment) is answered.

## Technical context (from the code on main)

- **Language/stack:** Java 21, Spring Boot 4, Spring Data JPA, Flyway, PostgreSQL 18 (Testcontainers), ArchUnit, Cucumber, JUnit 5. React/Vite frontend; Playwright e2e.
- **Vehicle aggregate:** `fleet/domain/Vehicle.java`. It is an immutable record with `state`, `active`, `organizationId` and `version`.
  - `register` creates the vehicle AVAILABLE and inactive (`:38-65`).
  - `edit` refuses RETIRED with `VehicleNotEditableException` and checks the version (`:72-107`).
  - `markUnderMaintenance` is idempotent and a no-op for MAINTENANCE/RETIRED (`:114-131`).
  - There is no activation method yet (javadoc `:12-13`).
- **States:** `VehicleState` has AVAILABLE, RESERVED, IN_USE, MAINTENANCE, RETIRED (`fleet/domain/VehicleState.java`; DB check in `V1__vehicle.sql`).
- **Active flag:** `V5__vehicle_active_and_identifier_key.sql` (default false; existing rows inactive).
- **Persistence:** `PostgresVehicleRepository.update` copies the mutable fields and maps `OptimisticLockingFailureException` to `VehicleVersionConflictException` (`:214-224`). `VehicleEntity` has `@Version` (`:33`).
- **Service:** `fleet/application/VehicleService.java` (`@Transactional`). System-facing calls go through `SystemFleetApi`, which binds `TenantContext.system` before the transaction (`SystemFleetApi.java`).
- **Web:** `VehicleController` (`/api/v1/vehicles`).
  - FLEET_MANAGER gets the null (all-organization) scope; CLIENT_MANAGER is limited to its own organization (`:74-88`).
  - Errors are mapped in `VehicleExceptionHandler` (Problem Details, `fields` extension at `:120`).
- **Security:**
  - `iam/SecurityConfiguration.routes` gives POST/PUT vehicles to FLEET_MANAGER and ends in `denyAll()` (`:118-139`).
  - CORS allows GET, POST, PUT and OPTIONS (`:161`).
  - `TenantContextFilter` gives FLEET_MANAGER and TECHNICIAN cross-organization scope (`:37-38`).
- **RLS:** `V7__tenant_row_level_security.sql` has the `vehicle_tenant` policy. `app.cross_organization` or `app.organization_id` must be set, otherwise the policy fails closed.
- **Boundaries:** `ArchitectureTest.java` covers a framework-free fleet domain and "others use only fleet.api". There is **no rule forbidding fleet → booking** yet.
- **Not on main:** a `booking` module, any notification mechanism, a `Clock` in fleet (one exists in `organization/OrganizationConfiguration.java:14` and in `TelemetryService`), and hub placement (WW-105).
- **Open PRs that touch the same files:**
  - **PR #84 (WW-116):** `FleetApi`, `SystemFleetApi` (retry loop with `VehicleBusyException`), `VehicleService`, `SecurityConfiguration`, migration V9.
  - **PR #79 (WW-25 screens):** `app/frontend/src/pages/Vehicles.tsx`, `api.ts`.
- **Performance goals:** no SLO covers these operations (SLO1/SLO2 are booking and search). Deactivation with N bookings runs N booking transactions; N is small in the seed.

## Constitution check (`.specify/memory/constitution.md`)

| Principle | Result |
| --- | --- |
| 1. QA process: Gherkin ACs, unit and integration tests | PASS by design: [test-strategy.md](test-strategy.md). AC3's scenarios are **pending** Q1 and Q3–Q5 (D-17 confirmation in Q2) (recorded, not resolved) |
| 2. Domain isolation | PASS by design. The domain stays pure, and cross-module traffic goes only through `fleet.api` / `booking.api`. Fleet → booking is avoided by the C2 signal. A new ArchUnit rule is proposed |
| 3. Feature scope | **AT RISK, recorded:** the booking-side reassignment and notification fall in WW-30's domain. They are not built until Q1/Q4 are agreed |
| 4. Testing integrity | PASS: independent oracles (decision table from the spec, not from the code) |
| 5. Secrets and privacy | PASS: synthetic data; the history stores the OIDC subject only |

**Gate:** the plan may proceed for the fleet side. AC3's booking side fails the gate until Q1–Q5 are decided. That failure is recorded here, not resolved.

## Module placement

```text
fleet/domain/
  Vehicle.java                       + activate(v), deactivate(v), retire(v) returning a LifecycleTransition
  LifecycleTransition.java (new)     before/after state+active, cause; pure, no time or actor
  VehicleLifecycleConflictException  (new) carries currentState, active
  VehicleLifecycleChangeRepository   (new port) append(...)
fleet/application/
  VehicleService.java                + activate/deactivate/retire; every state/flag change goes through one private
                                       apply(transition, actor) that updates the vehicle, appends history (same tx),
                                       and registers the C2 signal for after-commit publication
  VehicleLifecycleHistoryService     implements fleet.api.VehicleLifecycleHistory (C3)
fleet/api/
  VehicleWithdrawn.java (C2), VehicleLifecycleHistory.java + VehicleLifecycleChange.java (C3)
fleet/adapter/persistence/
  VehicleLifecycleChangeEntity / JpaRepository / Postgres adapter
fleet/adapter/web/
  VehicleController                  + POST /{id}/activate|deactivate|retire (C1)
  VehicleExceptionHandler            + VEHICLE_LIFECYCLE_CONFLICT with currentState, active; currentState on VEHICLE_NOT_EDITABLE
iam/SecurityConfiguration            + FLEET_MANAGER matchers for the three POST routes
booking/... (C4)                     NOT in this plan until Q1 is answered
```

- **Actor** (proposed): the web adapter passes the OIDC subject (`iam.Identity.subject`, already used in `VehicleController:79`). The `SystemFleetApi` paths pass `SYSTEM` plus a cause.
- **Time:** an injected `Clock` bean in fleet configuration (CONTRIBUTING: "use an injected Clock").
- **Existing system path:** `VehicleService.markUnderMaintenance` (and PR #84's `markUnderMaintenanceUnlessInUse`) must go through the same `apply`, so FR-010 holds for paths owned by other stories.

## Data and migrations

- **New table** `vehicle_lifecycle_change`: see [data-model.md](data-model.md). It has the RLS policy of the V7 pattern, plus an append-only guard.
- **Flyway version:** next free version at merge time (V9 is taken by PR #84). Never hard-code the number.
- **Backfill:** one `BASELINE` row per existing vehicle, if Q11 (c) is accepted.
- **No change** to the `vehicle` table.

## RLS and two-tenant isolation

- History rows carry `organization_id` at the time of the change. The policy is identical to `vehicle_tenant`.
- Operations reuse `VehicleService.get`-style scoping: an organization-scoped caller gets "not found". The routes are FLEET_MANAGER-only anyway.
- Test: two organizations, two client managers, and assertions on both the API (403 / 404) and raw RLS (no rows visible), following the `fleet/TenantIsolationIT` pattern.

## Concurrency and locking (ADR 0003)

1. **Vehicle changes:** optimistic version on the row (existing). The UPDATE takes the row lock, so a booking transaction that locks the vehicle row (`SELECT ... FOR UPDATE`, ADR 0003) is serialized with deactivate or retire.
   - Booking first: deactivation waits, then the committed booking is found by reassignment.
   - Deactivation first: the booking reads `active=false` under its lock and refuses. **WW-30 must re-check `active` after locking**; this is recorded as a cross-story requirement.
2. **Retire vs trip start (WW-87):** both update the same row with the version check. Only one commits; the loser gets a version conflict. The domain decides "In use → refuse" on the state it read in the same transaction (FR-007).
3. **System paths** keep PR #84's bounded retry on version conflict; user paths return 409 and do not retry.
4. **Reassignment:** one transaction per booking; lock the target vehicle; exclusion constraint as the final guard (C4, booking side).

## Risks

| Risk | Mitigation |
| --- | --- |
| Merge conflicts with PR #84 (`FleetApi`, `SystemFleetApi`, `VehicleService`, `SecurityConfiguration`, V9) | Rebase after #84 merges; take the next free Flyway version; route PR #84's `markUnderMaintenanceUnlessInUse` through `apply` |
| A system path bypasses the history | Single `apply` in `VehicleService`, plus the SC-003 count test across all paths, plus a review check |
| The after-commit signal is lost on crash | Booking-side recovery sweep or outbox (Q13) |
| AC3 cannot be accepted in I4 (WW-30 not started, Q1–Q5 open) | Deliver the fleet side with signal tests; keep the AC3 scenarios pending, not faked |
| WW-90 needs a history shape not agreed | Agree C3 with the WW-90 owner before the migration (Q11) |
| UI conflicts with PR #79 | UI tasks only after PR #79 merges (Q12) |

## Complexity tracking

- One new table and one new `fleet.api` event and query.
- No new module, framework or scheduler on the fleet side.
- An outbox is deferred unless Q13 picks it.
