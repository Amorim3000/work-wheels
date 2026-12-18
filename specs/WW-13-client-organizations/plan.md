> Status: Draft — review consolidated 2026-12-07, team answers incorporated 2026-12-11; not approved (QA Manual §2.3 approval of spec and plan pending). Pending: XD-06 (AC rewording, PO), XD-07 (General quota, PO), XD-04 (PO via WW-105), XD-01/XD-02/XD-17 (WW-105 capacity contract, developer contract), WW-15/WW-36 Xray correction (QA).

## As built (2026-12-12; read before the plan below, which is kept as written)

- `VehicleAllocationService` in fleet: client check → `HubCapacity.admitAllocation` (locks the organization) → optional count guard → candidates ordered by `VehicleTicketGuard.inLockOrder` → maintenance locks and row locks in chunks, only as many as needed → one `VehicleService.allocate` per vehicle, which writes the `ALLOCATED` history entry. There is **no bulk update**: it would skip the history that WW-91 introduced.
- The port has a second method, `inLockOrder`, which takes no lock.
- No migration and no new `fleet.api` method besides it.
- The body is read as a JSON tree so that 1.5 is refused instead of truncated.
- Frontend: an allocation panel in Fleet → Organizations.

# Implementation Plan: WW-13 — Create client organizations and allocate vehicles

**Branch:** `WW-13-client-organizations` | **Date:** 2026-12-07 | **Spec:** [spec.md](spec.md)
**Input:** spec.md (staged flow, XD-06); decisions in [review-questions.md](review-questions.md) and [research.md](research.md).

Each choice carries its provenance (see spec.md, "How decisions are labelled"). Engineering recommendations need developer agreement only; nothing here is approved yet.

## Summary

Add one operation, **allocate k vehicles to an existing client organization**, in the `fleet` module, in one PostgreSQL transaction: ask WW-105's `HubCapacity.admitAllocation` (which locks the organization and checks BR23 with F + k), then pick and lock k eligible vehicles in the order of their maintenance locks, re-check them, and update their organization with a version bump. Refuse the whole request on shortage or BR23. Organization creation and invitations are reused unchanged; the frontend links the steps.

## Technical Context (from the code on `origin/main` @ cf86b0f)

- **Language / framework:** Java 21, Spring Boot 4, JdbcClient and JPA; PostgreSQL with Flyway (V1–V8 on main); React + Vite; Playwright E2E.
- **Organizations today:** `Organizations.createClient(name)` inserts the organization and the "General" department in one transaction; duplicate name → `Conflict("ORGANIZATION_EXISTS")`. `POST /api/v1/organizations` takes `{name}` (`@NotBlank @Size(max=120)`), gate `FLEET_MANAGER` (iam/SecurityConfiguration.java). Validation errors there are `400 INVALID_REQUEST` today (organization/web/ProvisioningExceptionHandler.java); WW-13 does not change that endpoint (see research R7).
- **Unallocated vehicles:** `vehicle.organization_id` nullable, no foreign key (V1); NULL = unallocated, visible only in operator scope (V7). New vehicles are unallocated (fleet/domain/Vehicle.java); `Vehicle.allocatedTo(org)` exists and is used only by the seed.
- **Optimistic locking:** `VehicleEntity` has `@Version`; a vehicle edit copies `organizationId` from its own earlier read (PostgresVehicleRepository.java), hence the version bump (risk R2).
- **Module dependencies:** Table 4.4 allows fleet → organization, not organization → fleet. `fleet` already imports `organization.api` (TenantContext, MembershipService, Role).
- **Tenant scope:** `FLEET_MANAGER` gets the cross-organization scope in the request filter (iam/TenantContextFilter.java), bound when the transaction begins (organization/TenantTransactionManager.java); never switched inside the transaction (XD-16).
- **Invitations:** `FLEET_MANAGER` may invite a `CLIENT_MANAGER` into a client organization's "General" department (organization/InvitationService.java); Authentik calls are compensated on rollback.
- **Frontend:** Fleet area has `CreateOrg` (name only), `Orgs` list and `InviteForm` (app/frontend/src/pages/Areas.tsx).
- **Hubs and capacity:** not on main; WW-105 (`organization.api.HubCapacity`, `HubOccupancy`).
- **Testing:** JUnit (Surefire), `*IT` with Testcontainers on the production PostgreSQL image (Failsafe), Cucumber under `app/backend/src/test/resources/features/`, Playwright + axe under `app/e2e/tests/`, ArchUnit in `ArchitectureTest`.
- **Performance goal:** none; allocation is a rare operator action, no SLO.

## Constitution Check

| Principle | Status | Note |
| --- | --- | --- |
| 1. QA process | PASS with pending items | ACs in Given/When/Then; AC1, AC2, AC3, AC6 follow the staged flow whose wording is Pending PO approval (XD-06). |
| 2. Domain isolation | PASS (design) | Allocation in `fleet`; BR23 reached only through `organization.api` (Table 4.4 direction). Eligibility is a pure predicate in `fleet.domain`. |
| 3. Feature scope | PASS | No hubs, placement, activation, deallocation, wizard or new provisioning path. |
| 4. Testing integrity | PASS | Oracles are counts before/after and the XD-01 boundary table, not the SQL. |
| 5. Secrets & privacy | PASS | Synthetic fixtures only. |

## Module placement (Engineering recommendation)

- **fleet (owner of `vehicle`, and of the allocation operation)**
  - `fleet.domain`: eligibility predicate (`organizationId == null && state == AVAILABLE`, any `active`), result type (`Allocated(ids, warnings)` / shortage).
  - `fleet.application`: `VehicleAllocationService.allocate(organizationId, k)`, `@Transactional`, steps below.
  - `fleet.adapter.web`: `POST /api/v1/organizations/{id}/vehicle-allocations` ([contract](contracts/organization-allocation-api.md)). The path sits under organizations for the user, the handler belongs to fleet.
  - No new `fleet.api` method: nothing outside fleet needs to allocate. The earlier `allocateUnallocated` / `countAllocated` port is withdrawn (organization calling fleet would reverse Table 4.4; the count belongs to WW-105's `HubOccupancy`, XD-02).
- **organization:** unchanged by WW-13. Consumes nothing new; provides `HubCapacity` through WW-105.
- **iam:** one `requestMatchers` line for the new route, `FLEET_MANAGER` only.
- **frontend:** after `CreateOrg` succeeds, link to "register hubs" (WW-105), an allocation form (count field; shortage message with the available number; BR23 refusal; `HUB_MARGIN_LOW` warning), and the existing invite form preset with the new organization.

## Transaction steps (Engineering recommendation; lock order XD-17)

One transaction, begun in operator scope:

1. **Check the organization:** client organization exists, else `404 ORGANIZATION_NOT_FOUND` (operator organization included).
2. **BR23 first:** `HubCapacity.admitAllocation(organizationId, k)` (WW-105, `Propagation.MANDATORY`). It locks the organization row and evaluates BR23 with F + k, where F comes from the shared count (XD-02). `BELOW_ALLOCATED_FLEET` → `409 HUB_CAPACITY_BELOW_FLEET`, nothing changed. `ACCEPTED_WITH_MARGIN_WARNING` → remember the warning. Calling it **before** the update means F + k is not counted twice.
3. **(Optional guard)** If the request carries `expectedAllocatedCount` and it differs from F before the addition (`CapacityDecision.allocatedVehicles`, see contract property 7) → `409 ALLOCATION_CHANGED` (see "Retries").
4. **Pick and lock vehicles:** read the eligible ids without locking and leave out those that already have an unresolved ticket (`VehicleTicketGuard.findWithUnresolvedTickets`); order the rest with `inLockOrder`; then, only as many as are still missing at a time, take their maintenance locks, drop the ticketed ones, lock each row and re-check the predicate (plain locks, no `SKIP LOCKED`). Lock order: organization → maintenance advisory locks (ascending key) → vehicle rows in the same order (XD-17).
5. **Short result:** if fewer than k rows, count eligible vehicles (`available`) → `409 INSUFFICIENT_VEHICLES`; roll back. With the plain form above, a row that a competing allocation took while this query waited should be skipped and the scan should continue to the next eligible row, so no false shortage is expected; concurrency test 5 checks this. A single re-pick after the recount is added **only if** test 5 shows a short result.
6. **Update:** `UPDATE vehicle SET organization_id = :org, version = version + 1 WHERE id = ANY(:ids) AND organization_id IS NULL AND state = 'AVAILABLE'`; row count must equal k, else roll back (defensive; the locks make it unreachable). State, `active` and `current_hub_id` are not touched.
7. **Commit** and return the ids, the new F and the warnings.

Allocation history: WW-91 adds a history write (cause `ALLOCATED`, organization at change time) inside this transaction when it lands; Developer contract with WW-91, nothing built by WW-13.

Locks: organization (by WW-105) → maintenance advisory locks → vehicle rows, both in lock-key order. No hub lock (allocation does not change any hub's occupancy). This matches XD-17 and WW-105's capacity contract (`contracts/capacity-check.md` §5: "A caller holding a vehicle lock must never then ask for the organization lock").

What it serializes:
- two allocations to the **same** organization: on the organization row (scenario 11);
- allocation vs capacity change / hub registration on the same organization: on the organization row (scenario 12);
- two allocations to **different** organizations: on the vehicle rows; step 5 prevents a false shortage (scenario 10).

## Unresolved tickets (FR-014; PO decision in PR #84)

The PO decided that a vehicle with unresolved tickets must not change organization, and the WW-116 developer offered `MaintenanceApi.hasUnresolvedTicket(vehicleId)` ([PR #84](https://github.com/Amorim3000/work-wheels/pull/84#discussion_r4874715818)). The allocation lives in `fleet`, and `fleet` may depend only on `organization` (components.md, Table 4.4), while `maintenance` already depends on `fleet.api`. Calling `MaintenanceApi` from `fleet` would create a cycle. Proposal (Engineering recommendation; Developer contract with the WW-116 developer):

- `fleet.api` declares a port `VehicleTicketGuard` (`inLockOrder`, `findWithUnresolvedTickets` without locks, and `lockAndFindWithUnresolvedTickets`, `Propagation.MANDATORY`); the last takes the maintenance advisory lock of each distinct lock key in ascending key order (two vehicles can share a key, since the key is `UUID.hashCode()`; ascending id could take two keys in opposite orders) and returns the vehicles with an unresolved ticket. This is the same pattern as WW-105's `HubOccupancy` port.
- `maintenance` implements it with its own query (the one behind the offered `hasUnresolvedTicket`). Holding the advisory lock until commit means a ticket opened at the same moment either commits first (the vehicle is skipped) or waits. It records the new organization only if ticket opening reads the vehicle's organization after taking the advisory lock; today `TicketService.open` reads it before, in its own transaction, so such a ticket would be stored with no organization and hidden by RLS. Fix asked of the WW-116 developer; WW-13 adds the concurrency test "allocation vs ticket open" ([WW-153 register, "Engineering review and integration contracts"](https://github.com/Amorim3000/work-wheels/blob/WW-153-consolidated-review-decisions/doc/content/requirements/review-decisions-i4.md#engineering-review-and-integration-contracts-2026-12-11)).
- Evidence: the prototype [`proto/fleet-maintenance-locks`](https://github.com/Amorim3000/work-wheels/tree/proto/fleet-maintenance-locks) replays allocation against WW-35 resolution on PostgreSQL: checking tickets after locking the vehicle rows deadlocks; taking the advisory locks first through the port does not; locking colliding keys in id order deadlocks, in key order does not.
- Until the WW-116 code with the advisory lock (PR #106) is on `main`, WW-13 is not implemented without this port, and no stub goes into production code.

## Retries and accidental duplicates (Engineering recommendation, needs developer agreement)

"Allocate 10" is not idempotent: sent twice it allocates 20 if BR23 and supply allow. Proposal without a new table: the form shows the current F, and the request may carry `expectedAllocatedCount`; the service compares it after the organization lock (step 3). The UI always sends it; a duplicate submit then gets `409 ALLOCATION_CHANGED` with the current count. Not proposed: idempotency keys (need storage), distributed locks. XD-14's "idempotent repeat → 200 with current state" does not fit an additive operation; recorded as an escalation in review-questions.md.

## Migrations (XD-20)

None. Unallocated is already `organization_id IS NULL`; `ix_vehicle_organization` exists (V1). If an index on `(state) WHERE organization_id IS NULL` is ever measured as needed, name it by purpose and take the next free version number at rebase time. No foreign key `vehicle.organization_id → organization.id` (would tie fleet's table to organization's).

## RLS and two-tenant isolation (XD-16)

- The transaction begins in operator scope (request filter for `FLEET_MANAGER`); the vehicle policy's WITH CHECK allows `organization_id` NULL → organization. No `TenantContext.system(...)` inside the transaction.
- Client scopes never see NULL rows, so a client role cannot read the pool even if a route were exposed by mistake.
- Tests run on real PostgreSQL with an application user without BYPASSRLS.

## Risks

- **R1 — WW-105 contract not published:** FR-007 cannot be implemented. No stub BR23 check in production code; implementation waits (blocker).
- **R2 — Lost allocation by a concurrent vehicle edit:** mitigated by the version bump (step 6) and a regression IT.
- **R3 — False shortage under contention:** not expected with the plain `ORDER BY id LIMIT k FOR UPDATE` form (lock applied before the limit); concurrency test 5 checks it. Do not move the `LIMIT` into a subquery or CTE under the lock, where it could return fewer rows.
- **R4 — Organizations already below BR23 (seed):** every allocation to them is refused until XD-04 is decided and applied by WW-105. Demo data must give target organizations hubs first.
- **R5 — General quota stays 0 after allocation (XD-07):** product consequence, Pending PO approval; demo scripts must include "raise quota" (WW-23) or the PO picks option (b).
- **R6 — Merge order with PR #84 (WW-116) and WW-105:** rebase; migrations none.

## Project Structure

```text
specs/WW-13-client-organizations/
├── spec.md  plan.md  research.md  data-model.md  quickstart.md
├── tasks.md  test-strategy.md  traceability.md  review-questions.md
├── contracts/organization-allocation-api.md   (REST, owned by WW-13)
├── contracts/fleet-allocation-port.md         (fleet-internal operation and the WW-105 contract it consumes)
└── checklists/requirements.md

app/backend/src/main/java/pt/ua/workwheels/
├── fleet/domain/                     (eligibility predicate, result type)
├── fleet/application/                (VehicleAllocationService)
├── fleet/adapter/web/                (allocation endpoint)
└── iam/SecurityConfiguration.java    (route gate)
app/backend/src/test/resources/features/organization/organization-allocation.feature
app/frontend/src/pages/Areas.tsx      (allocation form, invite handoff)
app/e2e/tests/organizations.spec.ts   (Playwright + axe)
```

## Complexity Tracking

No constitution violation. No new table, module, state machine, broker or distributed lock.
