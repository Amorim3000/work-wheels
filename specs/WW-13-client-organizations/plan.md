> Status: Draft for review, not approved. Prepared 2026-12-07.

# Implementation Plan: WW-13 — Create client organizations and allocate vehicles

**Branch:** `WW-13-client-organizations` | **Date:** 2026-12-07 | **Spec:** [spec.md](spec.md)
**Input:** spec.md (draft, with open decisions RQ-1 to RQ-8 in [review-questions.md](review-questions.md)).

Every engineering choice below is **proposed, pending review**. Where a choice depends on an open product decision, both branches are described and the dependency named.

## Summary

Add an allocation operation that moves k unallocated vehicles to a client organization in one database transaction: lock, check availability, check BR23 through the WW-105 check, update, or roll back and report the available number. Extend the existing organization creation (`Organizations.createClient`, `POST /api/v1/organizations`) and the Fleet area form. Reuse the existing invitation flow for the first client administrator. The exact request shape waits on RQ-1 (one step vs create-then-allocate).

## Technical Context (from the code on `origin/main` @ cf86b0f)

- **Language / framework:** Java 21, Spring Boot 4, JdbcClient and JPA; PostgreSQL with Flyway (V1–V8); React + Vite frontend; Playwright E2E.
- **Organizations today:** `Organizations.createClient(name)` inserts the organization and a default department "General" in one transaction; duplicate name → `Conflict("ORGANIZATION_EXISTS")` (organization/Organizations.java:22-38). `POST /api/v1/organizations` takes `{name}` only, `@NotBlank @Size(max=120)` (organization/web/ProvisioningController.java:40, 70-75); route gate `FLEET_MANAGER` only (iam/SecurityConfiguration.java:134-135). Errors: Problem Details with `code` (api/Problems.java; organization/web/ProvisioningExceptionHandler.java:15, 41-47).
- **Unallocated vehicles today:** `vehicle.organization_id` is nullable and has **no foreign key** to `organization` (V1__vehicle.sql:1,7); NULL = unallocated, visible only in operator scope (V7__tenant_row_level_security.sql:7-14). The operator organization (V4) owns no vehicles. New vehicles are unallocated (fleet/domain/Vehicle.java:35); `Vehicle.allocatedTo(org)` exists (Vehicle.java:110) and is only used by the seed.
- **Current allocation path:** demo data only: `SyntheticDataLoader` → `FleetApi.registerIfAbsent(identifier, type, attributes, organizationId)` (organization/SyntheticDataLoader.java:67-70; fleet/api/FleetApi.java:21-25), with about a quarter of seeded vehicles left NULL (organization/SyntheticDataset.java:73-77). There is no runtime allocation of existing vehicles.
- **Optimistic locking on vehicles:** `VehicleEntity` has `@Version` (fleet/adapter/persistence/VehicleEntity.java:33). A vehicle edit copies the organization from its own read into the entity (fleet/adapter/persistence/PostgresVehicleRepository.java:86).
- **Tenant scope:** `FLEET_MANAGER` and `TECHNICIAN` get the cross-organization scope (iam/TenantContextFilter.java:37); the scope is bound when a transaction begins (organization/TenantTransactionManager.java), so a call to `SystemFleetApi` inside an already open transaction keeps the outer scope.
- **Invitations:** a `FLEET_MANAGER` may invite a `CLIENT_MANAGER` into a client organization's default department (organization/InvitationService.java:203, 243-257); Authentik calls are compensated on rollback.
- **Frontend:** Fleet area has `CreateOrg` (name only), `Orgs` list and `InviteForm` with `CLIENT_MANAGER` (app/frontend/src/pages/Areas.tsx:139-169, 197-207).
- **Hubs:** not on main. Owned by WW-105 (table, RLS, hub query, BR23 check, F12).
- **Testing:** JUnit unit tests (Surefire), `*IT` with Testcontainers on the production PostgreSQL image (Failsafe), Cucumber features under `app/backend/src/test/resources/features/`, Playwright + axe under `app/e2e/tests/`, ArchUnit in `ArchitectureTest`.
- **Performance goal:** none specific; allocation is a rare operator action. No SLO applies.
- **Constraints:** module boundaries (ADR 0001), RLS safety net (ADR 0016), correctness from the database (ADR 0003).

## Constitution Check

| Principle | Status | Note |
| --- | --- | --- |
| 1. QA process (Gherkin ACs, unit tests for domain logic, IT for adapters) | PASS with open items | ACs written in Given/When/Then; AC1–AC4 carry [NEEDS CLARIFICATION] markers (RQ-1, RQ-2, RQ-4, RQ-5). Gate recorded as not fully passable until those are answered. |
| 2. Domain isolation | PASS (proposed design) | Allocation logic in `fleet` behind `fleet.api`; organization calls only `fleet.api`; BR23 reached only through `organization` internals or `organization.api` per WW-105. No new Spring/JPA in domain classes. |
| 3. Feature scope | PASS | No hub, relocation, activation, deallocation or invitation mechanics built here. Allocation to an existing organization only if RQ-1 option A is chosen. |
| 4. Testing integrity | PASS | Tests assert the rule (counts before/after, no double allocation), not the SQL used. |
| 5. Secrets & privacy | PASS | Synthetic fixtures only. |

## Module placement (proposed, pending review)

- **fleet (owner of `vehicle`)**
  - `fleet.api.FleetApi`: new operation `allocateUnallocated(organizationId, count)` returning either the allocated vehicle ids or a shortage with the available count, plus `countAllocated(organizationId)` if WW-105's check needs it. Shape: [contracts/fleet-allocation-port.md](contracts/fleet-allocation-port.md). PR #84 also changes `FleetApi`: merge order to be agreed.
  - `fleet.application`: the transactional query/update. Domain rule (eligibility, RQ-3) as a pure predicate in `fleet.domain`.
- **organization (owner of organizations, hubs via WW-105)**
  - Orchestrator `OrganizationAllocation` (name proposed) in the `organization` package: one `@Transactional` method that (1) locks per F12, (2) creates the organization if RQ-1 B, (3) calls `FleetApi.allocateUnallocated`, (4) calls the WW-105 BR23 check with the new allocated count, (5) commits or throws to roll back everything.
  - `ProvisioningController`: request record gets the vehicle count (or a new endpoint, RQ-1 A). Contract: [contracts/organization-allocation-api.md](contracts/organization-allocation-api.md).
- **frontend:** extend `CreateOrg` (count field, shortage message with the available number, BR23 warning/refusal), and after success offer the existing invite form preset to the new organization (RQ-4 A).
- **No change** to iam except, if a new route is added (RQ-1 A), one `requestMatchers` line restricted to `FLEET_MANAGER`.

## Migrations

- **Not required by the base design.** Unallocated is already `organization_id IS NULL`; `ix_vehicle_organization` exists (V1).
- **Optional (proposed):** a partial index `ON vehicle (identifier) WHERE organization_id IS NULL` if the pick query needs it — not justified at 100 vehicles; skip unless measured.
- **Not proposed:** a foreign key `vehicle.organization_id → organization.id` would make `fleet` depend on `organization`'s table; raise separately if wanted.
- Any migration added: **next free Flyway version at merge time (V9 is taken by PR #84)**; WW-105 will also add one.

## RLS and two-tenant isolation

- Allocation runs in operator scope (`app.cross_organization = 'on'`): the vehicle policy's WITH CHECK allows setting `organization_id` from NULL to the new organization. Client scope can never see NULL rows, so a client role cannot read or allocate the pool even if a route were exposed by mistake.
- The orchestrating transaction must **begin** in operator scope (request filter for `FLEET_MANAGER`). Calling `SystemFleetApi` inside it does not re-bind the scope (TenantTransactionManager binds on begin): document it in code.
- Two-tenant test: client A's manager cannot see B's organization, B's vehicles or B's allocation result, and cannot call creation/allocation (403).

## Concurrency and locking (ADR 0003; PR #80 review point 3)

Proposed, pending review and the F12 decision in WW-105:

1. **Serialize BR23 per organization.** Take the lock that F12 designates for the organization's capacity (WW-105 says "lock the hub row"; for a total over all hubs the likely candidate is the organization row, `SELECT … FOR UPDATE`). WW-13 must use exactly the same lock as capacity changes (WW-105/WW-23), relocation (WW-33) and returns (WW-88); otherwise an allocation and a capacity reduction can each pass BR23 alone and break it together.
2. **Pick and lock vehicles in one statement:** `SELECT id FROM vehicle WHERE organization_id IS NULL AND <eligibility> ORDER BY identifier LIMIT k FOR UPDATE SKIP LOCKED`. If fewer than k rows come back, roll back and report the available count (re-counted without SKIP LOCKED so the shown number is the eligible total, see research R3).
3. **Update with version bump:** `UPDATE vehicle SET organization_id = :org, version = version + 1 WHERE id = ANY(:ids) AND organization_id IS NULL`; require the row count to equal k. The version bump makes a concurrent WW-25 edit fail with its existing 409 instead of writing back `organization_id = NULL` (risk R2).
4. **BR23 check last,** in the same transaction, with the allocated count after the update; refusal throws and rolls back steps 2–3 (and the organization if RQ-1 B).
5. Two concurrent requests for overlapping supply: SKIP LOCKED gives them disjoint vehicles; if supply is short one of them gets fewer than k and rolls back. A false shortage can occur when another request holds rows it later releases; acceptable (operator retries), recorded as risk R3.

## Risks

- **R1 — RQ-1 unresolved:** the request shape and half the tests change. Mitigation: build the fleet port and concurrency tests first; they are the same in A and B.
- **R2 — Lost allocation by a concurrent vehicle edit** if the allocation update does not bump `version` (PostgresVehicleRepository.java:86 copies the organization from a stale read). Mitigation: step 3 above plus a regression IT.
- **R3 — False shortage under SKIP LOCKED** while another allocation is in flight. Mitigation: report the recounted available number; document. Alternative: plain `FOR UPDATE` (waits instead of skipping) at the cost of serializing all allocations; fine at this volume — decide in review.
- **R4 — F12 not decided / WW-105 not merged:** WW-13 cannot implement FR-004. Mitigation: implementation blocked on WW-105's published check; no stub check in production code.
- **R5 — PR #84 also changes `FleetApi`:** merge conflict; agree order.
- **R6 — Seed drift:** WW-105 reseeds hubs and places demo vehicles; unallocated seed vehicles must stay unplaced (operator's location, D-05) or WW-13's demo shows wrong availability.

## Project Structure

```text
specs/WW-13-client-organizations/
├── spec.md  plan.md  research.md  data-model.md  quickstart.md
├── tasks.md  test-strategy.md  traceability.md  review-questions.md
├── contracts/organization-allocation-api.md   (owned by WW-13)
├── contracts/fleet-allocation-port.md         (owned by WW-13, to agree with fleet owner)
└── checklists/requirements.md

app/backend/src/main/java/pt/ua/workwheels/
├── fleet/api/FleetApi.java                    (+ allocation operation)
├── fleet/application/                         (allocation service, system scope adapter)
├── fleet/domain/                              (eligibility predicate, result type)
├── organization/                              (allocation orchestrator, calls WW-105 check)
└── organization/web/ProvisioningController.java (+ count / allocation route)
app/backend/src/test/resources/features/organization/organization-allocation.feature
app/frontend/src/pages/Areas.tsx               (CreateOrg + invite handoff)
app/e2e/tests/organizations.spec.ts            (Playwright + axe)
```

## Complexity Tracking

No constitution violation proposed.
