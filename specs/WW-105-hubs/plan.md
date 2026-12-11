> Status: Draft — review consolidated 2026-12-07, team answers incorporated 2026-12-11; not approved (QA Manual §2.3 approval of spec and plan pending).

# Implementation Plan: WW-105 — Register hubs and their capacity

**Branch**: `WW-105-hubs` | **Date**: 2026-12-07 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `specs/WW-105-hubs/spec.md`. Base `origin/main` @ cf86b0f.

## Summary

Add a `hub` table and hub use cases to the `organization` module, a `current_hub_id` on `vehicle` in `fleet`, a per-organization margin `A`, and one capacity check (BR11 per hub, BR23 per organization with the `HUB_MARGIN_LOW` warning) that every story moving vehicles or changing capacity calls. F12 (Engineering recommendation, option A): **organization enforces** the rule and takes the organization and hub locks; **fleet supplies the counts** (occupancy and the single allocated-vehicle count `F`, XD-02) through the `HubOccupancy` port declared in `organization.api`. Locks follow the global order of XD-17. Publish the contracts on day 1, then the REST API, the operator hub page and a new seed profile with four real hubs. Decisions carry their provenance in [spec.md](spec.md); BR23 is applied literally until XD-04 is decided.

## Technical Context

**Language/Version**: Java 21, Spring Boot 4.2.0 (`app/backend/pom.xml:8,16`); React 19 + TypeScript (Vite) frontend; Playwright 1.65 in `app/e2e`.

**Primary Dependencies**: Spring Data JPA (fleet persistence, `VehicleJpaRepository`), `JdbcClient` (organization, `Organizations.java`), Flyway, springdoc (ADR 0016), Cucumber 8.1, ArchUnit, Testcontainers.

**Storage**: PostgreSQL 18, shared schema with row-level security (V7, ADR 0016); app connects as `workwheels_app` (no BYPASSRLS), Flyway as owner.

**Testing**: `make test` (unit), `make integration` (Failsafe + Testcontainers + Cucumber), `make frontend-build`, `make e2e` (Playwright + axe).

**Target Platform**: Linux VM, Docker Compose (ADR 0015).

**Project Type**: web application (modular monolith backend + SPA).

**Performance Goals**: no hub-specific SLO. The count query per placement must stay cheap (index on `current_hub_id`); booking SLO1/SLO2 are not affected because they do not take hub locks.

**Constraints**: domain free of Spring/JPA (constitution §2, `ArchitectureTest`); cross-module calls only via `api` (ADR 0001); RLS on every tenant-owned table (ADR 0016); correctness from the database, no distributed locks (ADR 0003).

**Scale/Scope**: 3 organizations, 4 hubs, 100 seeded vehicles (WW-77 profile); benchmark profile 4 hubs / 60 vehicles (Spec §4.2, ADR 0017).

### Existing code this story touches (checked 2026-12-07)

| Area | Fact | Where |
| --- | --- | --- |
| organization module | flat package, no `domain`/`application` split; `api` holds `Membership`, `MembershipService`, `Role`, `TenantContext` | `organization/`, `organization/api/` |
| organization persistence | `JdbcClient`, `@Transactional` services | `Organizations.java:166-245` |
| tenant scope | thread-local scope bound at transaction begin; `system(...)` for callers without a user | `TenantContext.java`, `TenantTransactionManager.java:132-154` |
| RLS pattern | `ENABLE` + `FORCE` + policy on `app.cross_organization` / `app.organization_id` | `V7__tenant_row_level_security.sql` |
| operator scope | `FLEET_MANAGER`, `TECHNICIAN` cross-organization | `TenantContextFilter.java:38` |
| vehicle | record with state, active, organizationId, version; no hub | `Vehicle.java:16-24`; `VehicleEntity.java` |
| fleet API | `findByIdentifier`, `markUnderMaintenance`, `registerIfAbsent` (system scope per call) | `FleetApi.java`, `SystemFleetApi.java` |
| not found for out-of-scope ids | `get` filters by scope and throws not found | `VehicleService.java:45-52` |
| seed | 4 hub labels as vehicle attribute `hub_id`; vehicles inactive; loader in organization imports `fleet.api` | `SyntheticDataset.java:12-23,82-87`; `SyntheticDataLoader.java:12,159-162` |
| route security | per-route role rules | `iam/SecurityConfiguration.java:84-…` |
| architecture tests | fleet domain purity; fleet internals only via `fleet.api`; organization internals only via `organization.api` | `ArchitectureTest.java` |

## Constitution Check

*GATE: checked before Phase 0, re-checked after Phase 1.*

| Principle (`.specify/memory/constitution.md`) | Status |
| --- | --- |
| 1. QA process: Gherkin ACs, unit tests for domain logic, integration tests for adapters | PASS (planned in [test-strategy.md](test-strategy.md)) |
| 2. Domain isolation: no Spring/JPA in domain; cross-module only via `api` | PASS for the design (pure `CapacityRule`, `Hub`; `HubOccupancy` port in `organization.api`). **Pre-existing violation recorded:** `SyntheticDataLoader` (organization) imports `fleet.api`, against Table 4.4; with option A this becomes a package cycle. Fix in this story: move the loader to an application-level composition package (XD-16, Engineering recommendation) |
| 3. Feature scope: only requested features | PASS: no return, relocation, rule capacity, allocation or activation operation is built; contracts only |
| 4. Testing integrity | PASS: oracle values come from the Spec (5/6, 60/80/70/59), not from the implementation |
| 5. Secrets and privacy | PASS: synthetic seed only, fictitious hub names |

**Gates (2026-12-07):**
- Not blocking WW-105 implementation: XD-04 (literal BR23 applies until the PO decides; data affected is only the opt-in synthetic seed, which the new profile replaces), XD-05 (not implemented), XD-12 (PO decision 2026-12-09; retirement and the removal confirmation are WW-91's, and they only lower `F` and occupancy).
- Relocation-transit marker: decided (`vehicle.relocating_to_hub_id`, added by WW-33's migration; Developer contract WW-105↔WW-33, coordinator resolution 2026-12-07). Not a gate. Merge order (coordinator, 2026-12-07): WW-33 adds the column **and** the transit guard in `placeFromOperatorLocation` with its test. Before WW-33 lands no vehicle can be in transit, so WW-105 ships without the guard.
- Engineering review needed before merge: F12 option A, the lock order (XD-17), the seed transition (RQ-10).
- **Blocking implementation:** human approval of `spec.md` and this plan (QA Manual §2.3, confirmed by the PO in PR #104 on 2026-12-09). Implementation starts only after it.

## Module placement (Engineering recommendation)

```text
app/backend/src/main/java/pt/ua/workwheels/
├── organization/
│   ├── api/
│   │   ├── Hubs.java, HubView.java                 # hub query (day 1)
│   │   ├── HubCapacity.java, CapacityDecision.java # capacity check (day 1)
│   │   └── HubOccupancy.java                       # port, implemented by fleet (day 1)
│   ├── domain/   Hub.java, CapacityRule.java, HubValidationException.java   # pure
│   ├── application/ HubService.java (register, change capacity), HubCapacityService.java (locks + rule)
│   └── adapter/  persistence/JdbcHubRepository.java, web/HubController.java
├── fleet/
│   ├── api/      VehicleHubs.java (placeFromOperatorLocation; WW-33/87/88 add theirs), VehiclePlacement.java, PlacementResult.java   # day 1
│   ├── domain/   Vehicle.java (+ currentHubId, assignHub, clearHub)
│   ├── application/ VehiclePlacementService.java (shared primitives), FleetHubOccupancy.java (implements organization.api.HubOccupancy)
│   └── adapter/  persistence (current_hub_id), web/VehicleController.java (PUT /{id}/current-hub)
└── seed/ (proposed new location) SyntheticDataset.java, SyntheticDataLoader.java   # moved from organization
app/backend/src/main/resources/db/migration/<next free version at rebase>__hubs_and_current_hub.sql
app/frontend/src/pages/Hubs.tsx (operator page)
app/e2e/… hub page journey + axe
```

The new `organization/domain|application|adapter` sub-packages follow the fleet layout; existing flat organization classes are not moved (out of scope). New `ArchitectureTest` rules: organization domain purity; `organization.api` must not depend on `fleet`.

## Concurrency and locking (ADR 0003, ADR 0011, XD-17)

- Global lock order (Engineering recommendation; Developer contract with WW-13, WW-23, WW-30, WW-31, WW-33, WW-87, WW-88; maintenance advisory lock agreed with the WW-35 developer on 2026-12-10): `account → membership → organization → department → maintenance advisory lock (per vehicle) → ticket → booking → trip → vehicle → hub`, rows of one type by ascending id. Per-operation table in [contracts/capacity-check.md §5](contracts/capacity-check.md).
- WW-105 operations: register hub and change physical capacity lock organization → hub; initial placement locks vehicle → hub.
- `HubCapacity` methods are `Propagation.MANDATORY`; the caller writes in the same transaction. Scope is the caller's, bound before the transaction (XD-16).
- Deadlock freedom is not claimed as proven; the planned concurrency tests run real parallel transactions on PostgreSQL and assert I1–I4 on persisted rows ([data-model.md](data-model.md)).

## RLS and two-tenant isolation

- `hub`: RLS as V7. Client roles see their organization's hubs; operator roles all; no scope none.
- Endpoints answer 404 for hubs outside the scope, same as unknown ids. Placement checks the hub through `HubCapacity` under the caller's scope, so a hub of another organization is `HUB_NOT_FOUND`.
- Two-organization tests at repository level (RLS) and API level (`@REQ_WW-105` Cucumber).

## Migration

One migration named "hubs and vehicle current hub", numbered with the **next free version at rebase time** (XD-20; PR #84 takes one first if merged). Contents: `hub` table with `rule_capacity` and coordinates, RLS; `vehicle.current_hub_id` + index + composite FK + CHECK; `organization.hub_margin`. `FlywayUpgradeIT` must pass from the previous version. No data migration: no vehicle has a hub after it.

## Delivery order

1. Day 1: contracts (`organization.api` `Hubs`/`HubView`, `HubCapacity`/`CapacityDecision`, `HubOccupancy`; `fleet.api` `VehicleHubs` with the shared primitives) with javadoc, merged early so WW-13, WW-23, WW-33, WW-87, WW-88 compile against them.
2. Migration, domain rule (TDD), persistence, capacity service, concurrency ITs.
3. REST API, Cucumber.
4. Operator page, Playwright + axe.
5. Seed: new profile on a fresh or explicitly reset database (RQ-10 outcome).

## Risks

| Risk | Mitigation |
| --- | --- |
| Consumers (WW-88, WW-33) call the check outside a transaction or in the wrong scope | `MANDATORY` propagation fails fast; contract text; one integration test per consumer in their stories |
| Lock order broken by a later story | contract table; review checklist item; deadlock surfaces as a retryable error, never a partial write |
| Seed change breaks staging re-runs (`VehicleService.java:79-84`) | new profile, loaded only into a fresh or explicitly reset synthetic database; never an automatic reset |
| Package cycle organization ↔ fleet | move the seed loader; ArchUnit rule |
| PR #84 conflicts in `FleetApi` and migration numbering | rebase after #84; next free version at merge |
| Open product answers (XD-04, XD-05, XD-12) change the rule late | `CapacityRule` is one pure function with a boundary table; answers change one place |
| `placeFromOperatorLocation` used on a vehicle in relocation transit | guard on `relocating_to_hub_id`, added by WW-33 with the column (decided 2026-12-07); if the PO rejects the WW-33 AC2/AC3 rewording, the marker and guard are dropped |
| Composite FK across modules | documented trade-off (R3); fallback application-only check |
| PR #84 maintenance retries copied into capacity operations | capacity operations validate and write in one transaction, no retry loop inside |

## Project Structure

### Documentation (this feature)

```text
specs/WW-105-hubs/
├── spec.md, plan.md, research.md, data-model.md, quickstart.md
├── contracts/ organization-api-hubs.md, capacity-check.md, vehicle-current-hub.md, hubs-rest-api.md
├── tasks.md, test-strategy.md, traceability.md, review-questions.md
└── checklists/requirements.md
```

**Structure Decision**: web application; backend under `app/backend`, frontend under `app/frontend`, E2E under `app/e2e`.

## Complexity Tracking

| Choice | Why needed | Simpler alternative rejected because |
| --- | --- | --- |
| `HubOccupancy` port (dependency inversion) | organization must count fleet rows without importing fleet (Table 4.4) | direct import reverses the dependency; a counter (option C) creates a second source of truth |
| Global lock order including the organization row | two decreases on different hubs can break BR23 together | per-hub lock alone covers BR11 only |
