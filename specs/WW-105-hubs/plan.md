> Status: Draft for review, not approved. Prepared 2026-12-07.

# Implementation Plan: WW-105 — Register hubs and their capacity

**Branch**: `WW-105-hubs` | **Date**: 2026-12-07 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `specs/WW-105-hubs/spec.md`. Base `origin/main` @ cf86b0f.

## Summary

Add a `hub` table and hub use cases to the `organization` module, a `current_hub_id` on `vehicle` in `fleet`, and one capacity check (BR11 per hub, BR23 per organization with the 0.75 margin warning) that every story moving vehicles or changing capacity calls. Proposed F12 answer: **organization enforces** the rule and takes the hub and organization locks; **fleet supplies the counts** through a port declared in `organization.api`; one global lock order makes it deadlock-free and safe under concurrency (PR #80 review point 3). Publish three contracts on day 1, then the REST API, the operator hub page and the seed with four real hubs. All engineering choices are **proposed, pending review**. Open product questions block parts of the implementation (see "Gates").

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
| 2. Domain isolation: no Spring/JPA in domain; cross-module only via `api` | PASS for the design (pure `CapacityRule`, `Hub`; `HubOccupancy` port in `organization.api`). **Pre-existing violation recorded:** `SyntheticDataLoader` (organization) imports `fleet.api`, against Table 4.4; with option A this becomes a package cycle. Proposed fix in this story (move the loader), pending review |
| 3. Feature scope: only requested features | PASS: no return, relocation, rule capacity, allocation or activation operation is built; contracts only |
| 4. Testing integrity | PASS: oracle values come from the Spec (5/6, 60/80/70/59), not from the implementation |
| 5. Secrets and privacy | PASS: synthetic seed only, fictitious hub names |

**Gates failing because of open decisions (recorded, not resolved):**
- AC3 behaviour for an organization already below BR23 (RQ-02) — blocks the BR23 part of the implementation.
- Per-hub hard limit physical vs effective, and effective capacity without a client rule (RQ-03) — blocks AC2 implementation detail.
- Same-organization placement and unallocated vehicles at hubs (RQ-04, D-05 wording difference) — blocks the vehicle constraint and the count scope.
- Which vehicles count as allocated (RQ-05) — blocks the BR23 count.
- Hub field formats (RQ-06) — blocks AC4 validation details.
- F12 and lock order (RQ-01) — engineering review, blocks implementation.

## Module placement (proposed, pending review)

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
│   ├── api/      VehicleHubs.java, VehiclePlacement.java, PlacementResult.java   # day 1
│   ├── domain/   Vehicle.java (+ currentHubId, placeAt, leaveHub)
│   ├── application/ VehiclePlacementService.java, FleetHubOccupancy.java (implements organization.api.HubOccupancy)
│   └── adapter/  persistence (current_hub_id), web/VehicleController.java (PUT /{id}/current-hub)
└── seed/ (proposed new location) SyntheticDataset.java, SyntheticDataLoader.java   # moved from organization
app/backend/src/main/resources/db/migration/V<next>__hubs_and_current_hub.sql
app/frontend/src/pages/Hubs.tsx (operator page)
app/e2e/… hub page journey + axe
```

The new `organization/domain|application|adapter` sub-packages follow the fleet layout; existing flat organization classes are not moved (out of scope). New `ArchitectureTest` rules: organization domain purity; `organization.api` must not depend on `fleet`.

## Concurrency and locking (ADR 0003, ADR 0011, review point 3)

- Lock order (one for all stories): organization → department → vehicles (id asc) → hubs (id asc). Table and proof in [research.md R2](research.md); consumer obligations in [contracts/capacity-check.md](contracts/capacity-check.md).
- `HubCapacity` methods are `Propagation.MANDATORY`; the caller writes its change in the same transaction. Scope is the caller's (bound before the transaction, ADR 0016 addendum limit).
- Placement into a hub: lock vehicle, lock hub, count, compare, write `current_hub_id`, commit.
- Capacity change: lock organization, lock hub, check BR11 against the count, check BR23 against the new sum, write, commit.
- Concurrency tests run real parallel transactions on PostgreSQL (Testcontainers) and assert I1–I3 on persisted rows afterwards ([data-model.md](data-model.md)).

## RLS and two-tenant isolation

- `hub`: RLS as V7. Client roles see their organization's hubs; operator roles all; no scope none.
- Endpoints answer 404 for hubs outside the scope, same as unknown ids. Placement checks the hub through `HubCapacity` under the caller's scope, so a hub of another organization is `HUB_NOT_FOUND`.
- Two-organization tests at repository level (RLS) and API level (`@REQ_WW-105` Cucumber).

## Migration

**Next free Flyway version at merge time (V9 is taken by PR #84).** Contents: `hub` table + RLS; `vehicle.current_hub_id` + index + (if RQ-04 confirms) composite FK and CHECK; (if RQ-07 chooses it) `organization.hub_margin`. `FlywayUpgradeIT` must pass from the previous version.

## Delivery order

1. Day 1: contracts (`organization.api` `Hubs`/`HubView`, `HubCapacity`/`CapacityDecision`, `HubOccupancy`; `fleet.api` `VehicleHubs`) with javadoc, merged early so consumers compile against them. Implementation can follow.
2. Migration, domain rule (TDD), persistence, capacity service, concurrency ITs.
3. REST API, Cucumber.
4. Operator page, Playwright + axe.
5. Seed change (after RQ-10).

## Risks

| Risk | Mitigation |
| --- | --- |
| Consumers (WW-88, WW-33) call the check outside a transaction or in the wrong scope | `MANDATORY` propagation fails fast; contract text; one integration test per consumer in their stories |
| Lock order broken by a later story | contract table; review checklist item; deadlock surfaces as a retryable error, never a partial write |
| Seed change breaks staging re-runs (`VehicleService.java:79-84`) | RQ-10; new profile on reset staging DB |
| Package cycle organization ↔ fleet | move the seed loader; ArchUnit rule |
| PR #84 conflicts in `FleetApi` and migration numbering | rebase after #84; next free version at merge |
| Open product answers change the rule late | `CapacityRule` is one pure function with a boundary table; answers change one place |
| Composite FK across modules | documented trade-off (R3); fallback application-only check |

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
