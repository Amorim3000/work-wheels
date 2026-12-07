> Status: Draft for review, not approved. Prepared 2026-12-07.

# Implementation Plan: WW-23 — Configure quotas and rules of use

**Branch:** `WW-23-rules-of-use` | **Date:** 2026-12-07 | **Spec:** [spec.md](spec.md)
**Input:** spec.md, [research.md](research.md), [data-model.md](data-model.md), [contracts/](contracts/), [review-questions.md](review-questions.md).

Every engineering choice below is **proposed, pending review**. Product values still open are listed in review-questions.md and are not decided here.

## Summary

Add to the existing `organization` module: per-organization rule values with Table 3.1 defaults, a quota on each department, per-department vehicle-type eligibility, and the client's rule capacity on each hub. Publish two things on day 1 so that WW-29, WW-30, WW-87 and WW-24 can build against them: the `UseRulesApi` interface in `organization.api` (rules, eligibility, quota read, quota lock) and its record types. Add client-manager HTTP endpoints and a backoffice screen. Rule-capacity changes go through WW-105's BR23 check; nothing is enforced on bookings here.

## Technical context (from the code on `origin/main` @ cf86b0f)

- **Language/stack:** Java 21, Spring Boot 4, PostgreSQL 18 (Testcontainers in tests), Flyway; React + Vite frontend; Playwright E2E in `app/e2e/`.
- **Organization module today** is flat, not hexagonal: `organization/Organizations.java` (JdbcClient; `createClient` inserts the organization and its default 'General' department, lines 22-38), `JdbcMembershipService`, `TenantScope`, `TenantTransactionManager`, `web/ProvisioningController` (+ `Conflict`, `ProvisioningExceptionHandler` → 409). Public API: `organization/api/{MembershipService, Membership, Role, TenantContext}`.
- **Tenant isolation:** `TenantTransactionManager` sets `app.organization_id` / `app.cross_organization` per transaction; RLS policies exist only for `vehicle` and `vehicle_attribute` (`V7__tenant_row_level_security.sql`). `organization` and `department` have no RLS.
- **Schema:** `organization`, `department` (`V3__identity.sql:12-17`), `department.is_default` (`V8`), `vehicle.organization_id` = allocation (`V1__vehicle.sql`). No hub table yet (WW-105). Latest migration V8; V9 taken by PR #84.
- **Roles and routes:** gates in `iam/SecurityConfiguration.java` (e.g. lines 132-137); `CLIENT_MANAGER` scope = its membership's organization (`TenantContextFilter`, ADR 0016 addendum).
- **Errors:** RFC 9457 with `code`; 422 `VALIDATION_FAILED` with `fields` (`fleet/adapter/web/VehicleExceptionHandler.java:28-29`).
- **Vehicle types:** `fleet/domain/VehicleType.java` {ELECTRIC_BIKE, CARGO_BIKE}, marked PROPOSED.
- **Architecture tests:** `ArchitectureTest.java` (fleet domain purity; other modules only use `fleet.api` and `organization.api`).
- **Frontend:** client area is `ClientArea` in `app/frontend/src/pages/Areas.tsx` (~line 209). No axe dependency in `app/e2e` or `app/frontend` yet.
- **Performance/SLO:** no SLO names these endpoints. `lockQuota` sits on SLO1's path (`POST /api/v1/bookings`, owned by WW-30); it is one indexed row lock.

## Constitution check

| Principle | Status | Note |
| --- | --- | --- |
| 1. QA process (Gherkin, unit tests for domain logic, integration for adapters) | PASS (planned) | test-strategy.md; Gherkin in traceability.md. TDD for the quota rule (QA Manual: quotas are a critical rule). |
| 2. Domain isolation (no Spring/JPA in domain; cross-module via `api`) | PASS with open point | New domain classes in `organization/domain` are pure. Vehicle-type list and allocated count cross the organization→fleet direction: RQ-13, RQ-14 (gate recorded, not resolved). |
| 3. Feature scope | PASS | No enforcement; consumers' work stays in WW-29/WW-30/WW-87. Extra Table 3.1 parameters not added (RQ-09). |
| 4. Testing integrity | PASS | Boundary tests derived from BR2/BR23/AC4, not from the implementation. |
| 5. Secrets and privacy | PASS | Synthetic organizations, departments and hubs only. |
| Open product decisions | **FAIL (recorded)** | 16 open items, 11 of them blocking implementation of a part; see review-questions.md. Per instructions, recorded and not resolved. |

## Module placement (proposed, pending review)

```text
app/backend/src/main/java/pt/ua/workwheels/organization/
├── api/
│   ├── UseRulesApi.java          # day-1 contract (contracts/organization-api-rules-and-quota.md)
│   ├── UseRules.java
│   └── DepartmentQuota.java
├── domain/                        # new; no Spring/JPA
│   ├── RuleDefaults.java          # the single source of the Table 3.1 defaults
│   ├── RuleChange.java            # validates one change against limits (limits pending RQ-01..05)
│   ├── QuotaPolicy.java           # 0 ≤ quota ≤ allocated (lower bound pending RQ-07)
│   └── Eligibility.java           # resolves configured entries to allowed types (RQ-08)
├── UseRulesService.java           # application service: implements UseRulesApi, JdbcClient, @Transactional
├── HubRuleCapacityService.java    # calls WW-105's BR23 check (per WW-105 plan)
└── web/RulesController.java       # contracts/rules-http-api.md
app/backend/src/main/resources/db/migration/V<next>__rules_of_use.sql
app/frontend/src/pages/ClientRules.tsx (or inside Areas.tsx ClientArea, following the existing pattern)
```

Rationale: the module is flat today; adding only a small `domain` package for the pure rules keeps the existing style and satisfies principle 2 without restructuring WW-25 code. An ArchUnit rule for `organization.domain` purity is added next to the fleet one.

## Migrations

One migration, **next free Flyway version at merge time (V9 is taken by PR #84)**:
- `use_rules` table (one row per client organization) with RLS (`ENABLE` + `FORCE` + policy like `vehicle_tenant`); backfill a defaults row for every existing `CLIENT` organization.
- `department.quota` column (RQ-15; nullability per RQ-07).
- `department_vehicle_type` table with `organization_id` and RLS (semantics RQ-08).
- `hub.rule_capacity` column on WW-105's table if RQ-11 storage option (a) is agreed; then this migration must run after WW-105's.
Details: [data-model.md](data-model.md).

`Organizations.createClient` (lines 22-38) also inserts the defaults row, in the same transaction, for organizations created later (WW-13 path).

## Tenant isolation (RLS) and the two-tenant test

- New tables carry `organization_id` and the same policy pattern as V7; the backend connects as `workwheels_app` (non-owner, `NOBYPASSRLS`), so tests run under RLS.
- `department` has no RLS today. Adding it is WW-22's call (RQ-15) because sign-in reads it; until then every WW-23 query on `department` filters `organization_id` explicitly and checks it with `TenantScope.requireSameOrganization`.
- Two-tenant integration test: organizations A and B with departments, rules, eligibility and hubs; every endpoint and every `UseRulesApi` method under A's scope sees nothing of B, including an unfiltered query.

## Concurrency and locking (ADR 0003)

- **Quota change vs booking:** the quota save runs `SELECT … FROM department WHERE id = ? FOR UPDATE`, then validates against the allocated count, then updates. WW-30's booking calls `lockQuota` (same row lock) before counting. Bookings and quota changes of one department are serialized; no partial view.
- **Quota change vs deallocation (WW-13):** not serialized by this lock; RQ-07 proposes a booking-time cap instead.
- **Rule change vs booking:** rules row is updated with optimistic `version` (stale write → 409). A booking reads the rules once in its transaction and stores the values it needs (RQ-10); a later commit does not affect it. No lock on the rules row is required by the booking (proposed).
- **Rule capacity change vs allocation, relocation and returns:** must be atomic with the BR23 check; the lock is WW-105's F12 decision (PR #80 open point 3). WW-23 calls the check inside the lock WW-105 defines.
- The concurrent "last quota slot" test is WW-112 (WW-30). This story tests only that `lockQuota` blocks a concurrent quota update and requires a transaction.

## Risks

| Risk | Effect | Mitigation |
| --- | --- | --- |
| Open product decisions (RQ-01..RQ-11) | Validation and defaults cannot be finished | Publish the contract with defaults first (safe), keep validation tasks blocked |
| WW-105 not merged (hub table, BR23 check, F12) | AC4 cannot be built | Order: AC1/AC2/AC3 first; AC4 after WW-105; split (b) if needed |
| Module-direction issue for allocated count and types (RQ-13, RQ-14) | ArchUnit or Table 4.4 conflict | Decide with WW-105 before code |
| RLS on `department` breaking sign-in | Provisioning regression | Leave to WW-22; explicit filters here |
| Contract churn after WW-30 starts | Rework in booking | Agree signatures with WW-30 owner on day 1; change control in the contract |
| Lock contention on department row | Bookings of one department serialized | Accepted by ADR 0003; WW-30's k6 run checks SLO1 |

## Optional split (only if Planning Poker gives more than 8)

From Jira: (a) quotas and parameters (AC1, AC2, AC5, AC6 for those values, the whole `UseRulesApi` contract) and (b) type eligibility and hub rule capacity (AC3, AC4, AC6 for those). (a) unblocks WW-30; (b) depends on WW-105 and RQ-08. This is an option only; the team decides (RQ-16).

## Complexity tracking

No constitution violation is introduced by the design. The open module-direction questions (RQ-13, RQ-14) are recorded rather than worked around.
