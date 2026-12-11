> Status: Draft — review consolidated 2026-12-07, team answers incorporated 2026-12-11; not approved (QA Manual §2.3 approval of spec and plan pending).

# Implementation Plan: WW-91 — Activate, deactivate and retire vehicles

**Branch:** `WW-91-vehicle-activation` | **Date:** 2026-12-07 | **Spec:** [spec.md](spec.md) | **Base:** `origin/main` @ cf86b0f

Engineering choices below are **Engineering recommendations** unless labelled otherwise. Product decisions and their provenance are in [spec.md](spec.md#decisions-consolidated-2026-12-07) and [review-questions.md](review-questions.md).

## Summary

The fleet module gains three operations (activate, deactivate, retire) on the existing `Vehicle` aggregate. It also gains an append-only lifecycle history written in the same transaction as every state/flag change, and a `fleet.api` signal that tells booking a vehicle was withdrawn. The reassignment is one operation inside the booking module (XD-11). WW-91 owns its behaviour and acceptance tests; who writes the booking code and the exact C4 shape are a developer contract with Afonso (WW-30 developer). No WW-30 branch exists on `origin` (2026-12-07), so C4 is not validated against booking code. The Vehicles page from PR #79 gains the lifecycle actions.

## Technical context (from the code on main)

- **Language/stack:** Java 21, Spring Boot 4, Spring Data JPA, Flyway, PostgreSQL 18 (Testcontainers), ArchUnit, Cucumber, JUnit 5. React/Vite frontend; Playwright e2e.
- **Vehicle aggregate:** `fleet/domain/Vehicle.java`. It is an immutable record with `state`, `active`, `organizationId` and `version`.
  - `register` creates the vehicle AVAILABLE and inactive (`:38-65`).
  - `edit` refuses RETIRED with `VehicleNotEditableException` and checks the version (`:72-107`).
  - `markUnderMaintenance` is idempotent and a no-op for MAINTENANCE/RETIRED (`:114-131`).
  - There is no activation method yet (javadoc `:12-13`).
- **States:** `VehicleState` has AVAILABLE, RESERVED, IN_USE, MAINTENANCE, RETIRED (`fleet/domain/VehicleState.java`; DB check in `V1__vehicle.sql`).
- **Active flag:** `V5__vehicle_active_and_identifier_key.sql` (default false; existing rows inactive).
- **Persistence:** `PostgresVehicleRepository.update` copies the mutable fields and maps `OptimisticLockingFailureException` to `VehicleVersionConflictException` (`PostgresVehicleRepository.java:47-56`, catch at `:53`). `VehicleEntity` has `@Version` (`:33`).
- **Service:** `fleet/application/VehicleService.java` (`@Transactional`). System-facing calls go through `SystemFleetApi`, which binds `TenantContext.system` before the transaction (`SystemFleetApi.java`).
- **Web:** `VehicleController` (`/api/v1/vehicles`).
  - FLEET_MANAGER gets the null (all-organization) scope; CLIENT_MANAGER is limited to its own organization (`:74-88`).
  - Errors are mapped in `VehicleExceptionHandler` (Problem Details, `fields` extension at `VehicleExceptionHandler.java:31`).
- **Security:**
  - `iam/SecurityConfiguration.routes` gives POST/PUT vehicles to FLEET_MANAGER and ends in `denyAll()` (`:118-139`).
  - CORS allows GET, POST, PUT and OPTIONS (`:161`).
  - `TenantContextFilter` gives FLEET_MANAGER and TECHNICIAN cross-organization scope (`:37-38`).
- **RLS:** `V7__tenant_row_level_security.sql` has the `vehicle_tenant` policy. `app.cross_organization` or `app.organization_id` must be set, otherwise the policy fails closed.
- **Boundaries:** `ArchitectureTest.java` covers a framework-free fleet domain and "others use only fleet.api". There is **no rule forbidding fleet → booking** yet.
- **Not on main:** a `booking` module (no WW-30 branch on origin either), any notification mechanism, a `Clock` in fleet (one exists in `organization/OrganizationConfiguration.java:14` and in `TelemetryService`), and hub placement (WW-105).
- **Open PRs that touch the same files:**
  - **PR #84 (WW-116):** `FleetApi`, `SystemFleetApi` (retry loop with `VehicleBusyException`), `VehicleService`, `SecurityConfiguration`, and a new migration (`maintenance_ticket`).
  - **PR #79 (WW-25 screens):** `app/frontend/src/pages/Vehicles.tsx`, `api.ts`.
- **Performance goals:** no SLO covers these operations (SLO1/SLO2 are booking and search). Deactivation with N bookings runs N booking transactions; N is small in the seed.

## Constitution check (`.specify/memory/constitution.md`)

| Principle | Result |
| --- | --- |
| 1. QA process: Gherkin ACs, unit and integration tests | PASS by design: [test-strategy.md](test-strategy.md). AC3 end-to-end scenarios wait for WW-30 and the C4 contract; AC3 part 2's outcome waits for PO approval of P3/A |
| 2. Domain isolation | PASS by design. The domain stays pure, and cross-module traffic goes only through `fleet.api` / `booking.api`. Fleet → booking is avoided by the C2 signal. A new ArchUnit rule is proposed |
| 3. Feature scope | **AT RISK, recorded:** the reassignment and the booking warning live in WW-30's module. WW-91 owns the behaviour; the implementation split is a developer contract with WW-30 |
| 4. Testing integrity | PASS: independent oracles (decision table from the spec, not from the code) |
| 5. Secrets and privacy | PASS: synthetic data; the history stores the OIDC subject only |

**Gate:** the plan may proceed for the fleet side (operations, history, signal, UI after PR #79). AC3's booking side fails the gate until the C4 developer contract is agreed and WW-30 code exists. That failure is recorded here, not resolved.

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
booking/... (C4)                     reassignment, warning, recovery sweep: developer contract with WW-30;
                                       WW-91 supplies the acceptance tests
```

- **Actor** (proposed): the web adapter passes the OIDC subject (`iam.Identity.subject`, already used in `VehicleController:79`). The `SystemFleetApi` paths pass `SYSTEM` plus a cause.
- **Time:** an injected `Clock` bean in fleet configuration (CONTRIBUTING: "use an injected Clock").
- **Frontend:** extend `app/frontend/src/pages/Vehicles.tsx` (PR #79): "Activation status" column, actions per state, retire confirmation, conflict message with the current state. After PR #79 merges.
- **Existing system path:** `VehicleService.markUnderMaintenance` (and PR #84's `markUnderMaintenanceUnlessInUse`) must go through the same `apply`, so FR-010 holds for paths owned by other stories.

## Data and migrations

- **New table** `vehicle_lifecycle_change`: see [data-model.md](data-model.md). It has the RLS policy of the V7 pattern, plus an append-only guard.
- **Migration:** "vehicle lifecycle history table with RLS and BASELINE backfill"; next free Flyway number at rebase, after PR #84's migration (XD-20). Never hard-code the number.
- **Backfill:** one `BASELINE` row per existing vehicle (Q11, Reviewer decision).
- **No change** to the `vehicle` table.

## RLS and two-tenant isolation

- History rows carry `organization_id` at the time of the change. The policy is identical to `vehicle_tenant`.
- Operations reuse `VehicleService.get`-style scoping: an organization-scoped caller gets "not found". The routes are FLEET_MANAGER-only anyway.
- Test: two organizations, two client managers, and assertions on both the API (403 / 404) and raw RLS (no rows visible), following the `fleet/TenantIsolationIT` pattern.

## Concurrency and locking (ADR 0003)

Lock order follows XD-17 (proposal; deadlock freedom is not proven, concurrency tests check each operation): tx 1 (fleet) locks the vehicle only and reads no bookings; tx 2 (booking, after `VehicleWithdrawn`) locks the booking, then the vehicles involved in ascending id.

1. **Vehicle changes:** optimistic version on the row (existing). The UPDATE takes the row lock, so a booking transaction that locks the vehicle row (`SELECT ... FOR UPDATE`, ADR 0003) is serialized with deactivate or retire.
   - Booking first: deactivation waits, then the committed booking is found by reassignment.
   - Deactivation first: the booking reads `active=false` under its lock and refuses. **WW-30 must re-check `active` after locking**; this is recorded as a cross-story requirement.
2. **Retire vs trip start (WW-87):** both update the same row with the version check. Only one commits; the loser gets a version conflict. The domain decides "In use → refuse" on the state it read in the same transaction (FR-007).
3. **System paths** keep PR #84's bounded retry on version conflict; user paths return 409 and do not retry.
4. **Reassignment:** one transaction per booking; lock the booking, then the vehicles in ascending id; re-check the booking (still Confirmed, not started, not expired) and the withdrawn vehicle (still not offerable) under lock, else no-op; exclusion constraint as the final guard (C4, booking side). For an open-window booking, the old vehicle goes Reserved → Available and the new one Available → Reserved in the same transaction (WW-87 transitions, recorded in the history).
5. **Recovery:** the booking-side sweep processes Confirmed, not-started bookings on inactive or retired vehicles that are not yet handled (not maintenance: WW-28/WW-32 own that trigger). A technical failure leaves the booking unhandled; nothing is stored, and the derived warning may show until recovery swaps it (FR-018).
6. **Tenancy:** tx 2 binds the event's organization before it starts (XD-16); never switches to system scope inside a running transaction.

## Risks

| Risk | Mitigation |
| --- | --- |
| Merge conflicts with PR #84 (`FleetApi`, `SystemFleetApi`, `VehicleService`, `SecurityConfiguration`, its migration) | Rebase after #84 merges; take the next free Flyway version; route PR #84's `markUnderMaintenanceUnlessInUse` through `apply` |
| A system path bypasses the history | Single `apply` in `VehicleService`, plus the SC-003 count test across all paths, plus a review check |
| The after-commit signal is lost on crash | Booking-side recovery sweep over persisted vehicle state (Q13); SC-007 test |
| AC3 cannot be accepted in I4 (WW-30 not started; C4 not agreed; P3/A pending PO) | Deliver the fleet side with signal tests; keep the AC3 scenarios pending, not faked |
| C4 drafted without booking code | Validate C4 against the WW-30 code that actually exists before implementation |
| WW-90 needs a history shape not agreed | Agree C3 with the WW-90 owner before the migration (Q11) |
| UI conflicts with PR #79 | UI tasks only after PR #79 merges (Q12) |
| XD-12 approved (2026-12-09): removal confirmation added | Separate operation after retirement (FR-006a), vehicle-row lock after the maintenance advisory lock; the ticket check goes through WW-13's `fleet.api.VehicleTicketGuard` port, implemented by `maintenance` (no `fleet` → `maintenance` dependency; WW-116 developer). Lock order checked on PostgreSQL in the prototype [`proto/fleet-maintenance-locks`](https://github.com/Amorim3000/work-wheels/tree/proto/fleet-maintenance-locks) |

## Complexity tracking

- One new table and one new `fleet.api` event and query.
- No new module, framework or scheduler on the fleet side.
- No outbox in fleet; recovery is a booking-side sweep unless the WW-30 owner prefers an outbox. No broker.
