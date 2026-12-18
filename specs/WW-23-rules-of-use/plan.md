> Status: Draft — review consolidated 2026-12-07, team answers incorporated 2026-12-11; not approved (QA Manual §2.3 approval of spec and plan pending). Pending: see [spec.md](spec.md) status line.

# Implementation Plan: WW-23 — Configure quotas and rules of use

**Branch:** `WW-23-rules-of-use` | **Date:** 2026-12-07 (review consolidated the same day) | **Spec:** [spec.md](spec.md)
**Input:** spec.md, [research.md](research.md), [data-model.md](data-model.md), [contracts/](contracts/), [review-questions.md](review-questions.md), cross-cutting register XD-01..XD-20.

Engineering choices below are **Engineering recommendations** unless labelled otherwise. Product values still open are listed in review-questions.md and are not decided here.

## Summary

Add to the existing `organization` module: per-organization rule values with Table 3.1 defaults, a configured quota on each department (effective quota computed as min(configured, F)), a per-department vehicle-type deny-list, and the client's rule capacity on WW-105's hub row. Publish `UseRulesApi` in `organization.api` on day 1 (rules, resolved allowed types, quota read and lock, Organisation-scope defaults) so that WW-29, WW-30, WW-31, WW-87, WW-24, WW-105 and WW-118 can build against it. Add client-manager HTTP endpoints and a backoffice screen. Rule-capacity changes go through WW-105's capacity contract; nothing is enforced on bookings here.

## Technical context (from the code on `origin/main` @ cf86b0f)

- **Language/stack:** Java 21, Spring Boot 4, PostgreSQL 18 (Testcontainers in tests), Flyway; React + Vite frontend; Playwright E2E in `app/e2e/`.
- **Organization module today** is flat, not hexagonal: `organization/Organizations.java` (JdbcClient; `createClient` inserts the organization and its General department, lines 22-38), `JdbcMembershipService`, `TenantScope`, `TenantTransactionManager`, `web/ProvisioningController` (+ `Conflict`, `ProvisioningExceptionHandler` → 409). Public API: `organization/api/{MembershipService, Membership, Role, TenantContext}`.
- **Tenant isolation:** `TenantTransactionManager` sets `app.organization_id` / `app.cross_organization` per transaction; RLS policies exist only for `vehicle` and `vehicle_attribute` (`V7__tenant_row_level_security.sql`). `organization` and `department` have no RLS; WW-22 adds it (XD-16).
- **Schema:** `organization`, `department` (`V3__identity.sql:12-17`), `department.is_default` (`default_department` migration), `vehicle.organization_id` = allocation (`V1__vehicle.sql`). No hub table yet (WW-105). `main` has V1–V8; open PR #84 takes the next number.
- **Roles and routes:** gates in `iam/SecurityConfiguration.java` (e.g. lines 132-137); `CLIENT_MANAGER` scope = its membership's organization (`TenantContextFilter`, ADR 0016 addendum).
- **Errors:** RFC 9457 with `code`; 422 `VALIDATION_FAILED` with `fields` (`fleet/adapter/web/VehicleExceptionHandler.java:28-29`); 409 for state-dependent refusals (XD-14).
- **Vehicle types:** `fleet/domain/VehicleType.java` {ELECTRIC_BIKE, CARGO_BIKE}, marked PROPOSED; used by `fleet/domain/Vehicle.java`.
- **Architecture tests:** `ArchitectureTest.java` (fleet domain purity; other modules only use `fleet.api` and `organization.api`).
- **Frontend:** client area is `ClientArea` in `app/frontend/src/pages/Areas.tsx` (~line 209). No axe dependency in `app/e2e` or `app/frontend` yet.
- **Performance/SLO:** no SLO names these endpoints. `lockQuota` sits on SLO1's path (`POST /api/v1/bookings`, owned by WW-30); it is one indexed row lock plus one count through WW-105's port.

## Constitution check

| Principle | Status | Note |
| --- | --- | --- |
| 1. QA process (Gherkin, unit tests for domain logic, integration for adapters) | PASS (planned) | test-strategy.md; Gherkin in traceability.md. Selective TDD for the quota rule (QA Manual: quotas are a critical rule). |
| 2. Domain isolation (no Spring/JPA in domain; cross-module via `api`) | PASS (planned) | New domain classes in `organization/domain` are pure. F comes through WW-105's port (fleet implements an `organization.api` interface; XD-02). The type catalogue moves to `organization.api` (fleet → organization is the allowed direction of Table 4.4). |
| 3. Feature scope | PASS | No enforcement; consumers' work stays in WW-29/WW-30/WW-31/WW-87. Only the four AC2 parameters are editable. |
| 4. Testing integrity | PASS | Boundary tests derived from BR2/BR11/BR23/AC4 and the §3.2.4 example, not from the implementation. |
| 5. Secrets and privacy | PASS | Synthetic organizations, departments and hubs only. |
| Open product decisions | **FAIL (recorded)** | Pending PO approval: RQ-01..RQ-04 limits (XD-21), XD-07 General-at-0 consequence, XD-09 eligibility preservation, RQ-08 deny-list. See review-questions.md. |

## Module placement

```text
app/backend/src/main/java/pt/ua/workwheels/organization/
├── api/
│   ├── UseRulesApi.java          # day-1 contract (contracts/organization-api-rules-and-quota.md)
│   ├── UseRules.java
│   ├── DepartmentQuota.java      # configured, allocated (F), effective
│   ├── RuleDefaults.java         # single source of Table 3.1 Organisation-scope defaults
│   └── VehicleTypeCatalogue.java # port to the fleet's VehicleType catalogue (implemented 2026-12-12 instead of the move; fleet owner to confirm)
├── domain/                        # new; no Spring/JPA
│   ├── QuotaPolicy.java           # 0 ≤ configured ≤ F; effective = min(configured, F)
│   ├── RuleChange.java            # technical domain now; product limits after RQ-01..04
│   └── Eligibility.java           # catalogue minus restrictions
├── UseRulesService.java           # implements UseRulesApi, JdbcClient, @Transactional
├── HubRuleCapacityService.java    # calls WW-105 HubCapacity.changeRuleCapacity, maps outcomes to codes
└── web/RulesController.java       # contracts/rules-http-api.md
app/backend/src/main/resources/db/migration/V13__department_quota.sql + V14__rules_of_use.sql   # numbers fixed 2026-12-12 (foundation.md)
app/frontend/src/pages/ClientRules.tsx (or inside Areas.tsx ClientArea, following the existing pattern)
```

Rationale: the module is flat today; a small `domain` package for the pure rules keeps the existing style and satisfies principle 2. An ArchUnit rule for `organization.domain` purity is added next to the fleet one.

**Vehicle-type catalogue (Engineering recommendation; Developer contract with the fleet owner).** Move `VehicleType` from `fleet.domain` to `organization.api`. Table 4.4 lets fleet depend on organization, so fleet's domain reads the shared enum and organization validates eligibility without depending on fleet: one catalogue, no duplicate list, no cycle, and the existing ArchUnit rules already allow it. The values stay the two current ones, still marked "proposed, not confirmed by the PO". Alternative if the fleet owner objects: a shared-kernel package (Table 4.4 names one for iam) with an ArchUnit rule that lets every module read it.

**Allocated count F (XD-02).** Read only through WW-105's `HubOccupancy.vehiclesAllocatedTo(organizationId)` (port in `organization.api`, implemented by fleet; name as drafted in WW-105). It counts every vehicle with `organization_id` = the organization, whatever its state or `active` flag. WW-23 never counts vehicles itself.

## Migrations (XD-20)

One migration named by purpose, `rules_of_use`, taking **the next free Flyway number at rebase time**. Order: after WW-105's hub migration (which adds `hub.rule_capacity`; this migration does not touch `hub`) and after WW-22's department RLS migration if that lands first (no hard dependency).

- `use_rules` table (one row per client organization) with RLS (`ENABLE` + `FORCE` + policy like `vehicle_tenant`); backfill a defaults row for every existing `CLIENT` organization.
- `department.quota` integer NOT NULL, `CHECK (quota >= 0)`; backfill = F of the department's organization at migration time (Engineering recommendation, XD-07). The backfill sets `SET LOCAL app.cross_organization = 'on'` first (V7 forces RLS on the owner; Flyway runs as owner; without it F reads as 0).
- `department_vehicle_type_restriction` table with `organization_id` and RLS (deny-list).
- Not here: `hub.rule_capacity` is added by WW-105's migration; WW-23 only writes it through `changeRuleCapacity` (XD-03; Developer contract with WW-105, coordinator resolution 2026-12-07).

Code changes outside the migration: WW-23 owns the quota column and the initial-value rule (quota = F at creation, `QuotaPolicy`). WW-23 edits `Organizations.createClient` (lines 22-38) to insert the defaults `use_rules` row and create General with quota = F (0 for a new organization; XD-07) in the same transaction (contract with WW-13). WW-23 publishes the initial-quota rule; WW-22's department creation calls it in its own transaction (WW-22's own FR/task; Developer contract with WW-22). WW-23 does not edit WW-22's code. Dependency: WW-22's department creation needs WW-23's migration (the `department.quota` column).

## Tenant isolation (RLS) and the two-tenant test

- New tables carry `organization_id` and the V7 policy pattern; the backend connects as `workwheels_app` (non-owner, `NOBYPASSRLS`), so tests run under RLS (XD-16).
- RLS on `department` is WW-22's (XD-16). Until it lands every WW-23 query on `department` filters `organization_id` explicitly and checks it with `TenantScope.requireSameOrganization`.
- Tenant context is set before each transaction starts; nothing here switches to system scope inside a transaction.
- Two-tenant integration test: organizations A and B with departments, rules, restrictions and hubs; every endpoint and every `UseRulesApi` method under A's scope sees nothing of B, including an unfiltered query.

## Concurrency and locking (ADR 0003, XD-17)

Global order: `account → membership → organization → department → maintenance advisory lock (per vehicle) → ticket → booking → trip → vehicle → hub` (advisory lock agreed with the WW-35 developer, PR #106; WW-23 takes no maintenance lock). Each operation takes only what it needs, in that relative order. The order is a proposal; no deadlock freedom is claimed. Concurrency tests with independent transactions check each operation.

| Operation | Locks (in order) |
| --- | --- |
| Change quota (WW-23) | organization `FOR SHARE` (stabilizes F against WW-13's allocation, which takes organization `FOR UPDATE`) → department `FOR UPDATE` → read F → validate → update |
| Booking quota lock (WW-30 calls `lockQuota`) | department `FOR UPDATE` (WW-30 takes account `FOR SHARE` before it and vehicle after it) |
| Change rule capacity (WW-23) | organization `FOR UPDATE` → hub `FOR UPDATE`, inside WW-105's `HubCapacity.changeRuleCapacity` (`Propagation.MANDATORY`) |
| Change rules (WW-23) | `use_rules` row, optimistic `version`; no lock needed by bookings |
| Change restrictions (WW-23) | department `FOR UPDATE` (serializes two editors of the same department) |

- **Rule change vs booking:** a booking reads the rules once in its transaction and stores the values it needs (XD-09); a later commit does not affect it.
- **F read in `lockQuota` without the organization lock:** a deallocation committing concurrently can make a booking use the F seen at its read. The result equals the serial order "booking, then deallocation", which BR2 allows (lowering F never cancels accepted bookings). Accepted; recorded in research.md R1.
- The concurrent "last quota slot" test is WW-112 (WW-30). This story tests that `lockQuota` requires a transaction and blocks a concurrent quota update, and that a quota change waits for a concurrent allocation.

## Risks

| Risk | Effect | Mitigation |
| --- | --- | --- |
| Configuration limits pending (RQ-01..RQ-04) | Product-limit validation cannot be finished | Ship defaults and the technical domain; add limits and their boundary tests after the PO answers |
| PO chooses option (b) for General at quota 0 (XD-07) | Allocation must touch department quotas | Small change in WW-13's allocation transaction (organization → department order already fits XD-17) |
| WW-105 not merged (hub table, capacity contract, count port) | AC4 and the quota bound cannot be built | Order: AC2/AC3 first; AC1 and AC4 after WW-105's port; split (b) if needed |
| Type catalogue move rejected by the fleet owner | Eligibility validation has no catalogue | Shared-kernel alternative (above) |
| RLS on `department` breaking sign-in | Provisioning regression | WW-22 owns it with the identity-lookup refactor; explicit filters here |
| Contract churn after WW-30 starts | Rework in booking | Agree signatures with the WW-30 owner on day 1; change control in the contract |
| Lock contention on department row | Bookings of one department serialized | Accepted by ADR 0003; WW-30's k6 run checks SLO1 |

## Optional split (only if Planning Poker gives more than 8)

From Jira: (a) quotas and parameters (AC1, AC2, AC5, AC6 for those values, the whole `UseRulesApi` contract) and (b) type eligibility and hub rule capacity (AC3, AC4, AC6 for those). (a) unblocks WW-30; (b) depends on WW-105. This is an option only; the team decides (RQ-16).

## Complexity tracking

No new module, broker, cache, distributed lock or state machine. One new table for rules, one for restrictions, two columns. The effective quota is computed, never stored.
