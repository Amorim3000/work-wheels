> Status: Draft for review, not approved. Prepared 2026-12-07.

# Test strategy: WW-22

Test designs, not executed tests. Oracles come from the Jira ACs, BR19, BR17 and ADR 0014/0016, never from observed behaviour. All data synthetic (organizations "Org A"/"Org B", departments "Cardiology"/"Radiology", subjects as random UUIDs).

## Levels per acceptance criterion

| AC | Unit | Integration (Testcontainers, real PostgreSQL, app role without BYPASSRLS) | Cucumber (API) | Playwright + axe |
| --- | --- | --- | --- | --- |
| AC1 create and list | name validation | `DepartmentsIT`: create, list ordered, duplicate name 409, concurrent duplicate creates: one 201, one 409 | create then list | create in Client area, see it listed; axe on the page |
| AC2 explicit roles | `RoleGrantPolicyTest`: full table caller role x requested role (Q1 values); `ADMIN` never grantable | `PlacementIT`: rows after PUT equal the requested set; all rows share the department; role change visible on next request (call a role-gated route before and after) | set roles, then the employee calls routes of each role: allowed exactly for held roles | members panel |
| AC3 BR19 | domain rule test (TDD, RED kept): attribution = department at booking time, independent of later membership | `Br19TransferIT` against the real `booking` table from WW-30 (Q6) | scenario below | not needed |
| AC4 no duplicate | — | same PUT twice: one row per role; two concurrent PUTs (two transactions, synchronized start): one row per role, consistent department | repeated submission | — |
| AC5 isolation | — | `OrganizationTenantIsolationIT` (two tenants, below) | foreign ids | manager B sees none of A |

Regression: `ProvisioningIT`, `BrowserSessionTest`, `TenantContextFilterTest`, `TenantIsolationIT`, `ArchitectureTest` must stay green (RLS change, research R6).

## Selective TDD

BR19 touches quota and charge attribution, a critical rule under the QA Manual (§ selective TDD: quotas). Write the BR19 rule test first, keep the failing (RED) evidence, then the minimal code (GREEN). Do not reconstruct history.

## Two-tenant test (AC5)

Setup: Org A with "Cardiology" and employee `subA`; Org B with manager `mgrB`. As `mgrB`:
- `GET /departments`, `GET /memberships`: no item of Org A.
- `GET /memberships/{subA}`: 404 `MEMBER_NOT_FOUND`, body equal (except `instance`) to the one for a random unknown subject.
- `PUT /memberships/{subA}`: 404, Org A rows unchanged.
- `PUT /memberships/{own employee}` with `departmentId` of Org A: 404 `DEPARTMENT_NOT_FOUND`, same body as an unknown id; no row changed.
- `POST /departments` with an `organizationId` field of Org A in the body: ignored or rejected; the department is never created in Org A.
- Repository level under Org B scope: unfiltered `SELECT` on `department` returns no Org A row (RLS), and an `UPDATE` of an Org A row affects 0 rows.
- Statuses follow Q9 (proposed 404).

Also: employee, technician and admin get 403 on every route (FR-017); no token 401 (existing WW-85 matrix, consumed).

## BR19 transfer test and the booking fixture

Booking does not exist on `main`. Options are in review-questions.md Q6. Proposed:
1. Now: unit rule test, plus `PlacementIT` asserting that a placement issues no statement on any table except `membership` (no cascade, nothing else touched).
2. After WW-30 merges: `Br19TransferIT` and the Cucumber scenario insert bookings through WW-30's own repository or API (fixture written through the real table, precedent `vehicle-registration.feature` for RESERVED), move the employee, then assert: the old booking's stored department unchanged; WW-30's quota count for the old department still includes it; a new booking stores the new department.
3. Until step 2 runs, the AC3 Xray Test is not executable and AC3 is not claimed.

Boundary values: booking ending exactly at the move instant (half-open, counted only while it lasts, BR2/BR19 "until they end"); move with zero bookings; move to the same department.

## Concurrency tests

- Two concurrent placements of one subject: final state equals one of the two requests, never a mix of departments across rows.
- Duplicate department creation race.
- Move versus booking (after WW-30, Q5): synchronized start; the booking's department is either old or new and consistent with the commit order.

## Proposed Gherkin (for `features/organization/departments.feature`)

```gherkin
@REQ_WW-22
Feature: Manage departments and employees (US02)

  @TEST_pending @AC1
  Scenario: A client manager creates a department and sees it listed
    Given I am signed in as the client manager of "Org A"
    When I create the department "Cardiology"
    Then the department list of "Org A" contains "Cardiology"

  @TEST_pending @AC2
  Scenario: Roles give exactly their permissions
    Given an employee "e1" of "Org A"
    When I set the department of "e1" to "Cardiology" and the roles to "EMPLOYEE"
    Then "e1" may use the employee operations
    And "e1" is refused the client manager operations

  @TEST_pending @AC3 @BR19
  Scenario: Existing bookings keep their department after a move
    Given "e1" of "Cardiology" has a booking from 10:00 to 11:00
    When I move "e1" to "Radiology"
    Then that booking still counts against "Cardiology"
    And a new booking of "e1" counts against "Radiology"

  @TEST_pending @AC4
  Scenario: Submitting the same membership twice creates no duplicate
    Given "e1" holds the role "EMPLOYEE" in "Org A"
    When I submit the same department and roles for "e1" twice
    Then "e1" holds exactly one active "EMPLOYEE" membership

  @TEST_pending @AC5
  Scenario: Another organization's manager cannot see or change them, even by id
    Given I am signed in as the client manager of "Org B"
    When I request the department and the employee "e1" of "Org A" by id
    Then the response is the same as for an unknown id
    And nothing of "Org A" is listed or changed
```

`@TEST_pending` stands for the per-criterion Xray Test keys QA will create; the Xray import refuses untagged scenarios, so real keys are needed before the import.

## Checks that prove it

`make test` (unit, ArchUnit), `make integration` (IT, Cucumber), `make frontend-build`, `make e2e` (Playwright, axe). Real results go in the PR handoff (`qa/handoff-contract.md`).

## Not tested here, and why

- Quota enforcement and refusal codes: WW-23/WW-30 (WW-112 for the last-slot race).
- Charges per department: billing stories; this story only fixes the attribution rule.
- Deactivated accounts: WW-86.
- Sign-in, 401, CSRF: WW-85.
- k6: no SLO on these routes.
