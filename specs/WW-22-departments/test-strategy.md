> Status: Draft — review consolidated 2026-12-07; not approved. Pending: XD-15, Q14.

# Test strategy: WW-22

Test designs, planned only: nothing here has run and no evidence exists. Oracles come from the Jira ACs, BR19, BR17, ADR 0014/0016 and the decisions in [spec.md](spec.md#decisions), never from observed behaviour. All data synthetic (organizations "Org A"/"Org B", departments "Cardiology"/"Radiology", subjects as random UUIDs).

## Levels per acceptance criterion

| AC | Unit | Integration (Testcontainers, real PostgreSQL, app role without BYPASSRLS) | Cucumber (API) | Playwright + axe |
| --- | --- | --- | --- | --- |
| AC1 create and list | name validation (trim, 1/120/121 characters) | `DepartmentsIT`: create (quota = F, DEC-20), list ordered, duplicate name 409 (also "cardiology" vs "Cardiology"), concurrent duplicate creates: one 201, one 409 | create then list | create in Client area, see it listed; axe on the page |
| AC2 explicit roles | `MembershipPolicyTest`: full table actor role × target role from XD-15 (CLIENT_MANAGER → EMPLOYEE only; ADMIN → FLEET_MANAGER, CLIENT_MANAGER; FLEET_MANAGER → CLIENT_MANAGER, TECHNICIAN; EMPLOYEE/TECHNICIAN → none); `ADMIN` never assignable; self-change refused (`403 TARGET_NOT_ALLOWED`). WW-22 owns this full matrix test; WW-86 tests only its endpoint | `PlacementIT`: rows after PUT equal the requested `EMPLOYEE` state; other roles untouched; all rows share the department; role removal and (after DEC-09) role addition visible on next request, session and bearer | set roles, then the employee calls routes of each role: allowed exactly for held roles | members panel |
| AC3 BR19 | domain rule test (TDD, RED kept): attribution = department at booking time, independent of later membership | `Br19TransferIT` against the real `booking` table from WW-30 (Q6) | scenario below | not needed |
| AC4 no duplicate | — | same PUT twice: one row per role, second answer 200 with the same state; two concurrent PUTs (two transactions, synchronized start): one row per role, consistent department | repeated submission | — |
| AC5 isolation | — | `OrganizationTenantIsolationIT` (two tenants, below) | foreign ids | manager B sees none of A |

Regression: `ProvisioningIT`, `BrowserSessionTest`, `TenantContextFilterTest`, `TenantIsolationIT`, `ArchitectureTest`, `/api/v1/me` and invitation flows must stay green (RLS change, research R6).

Not tied to one AC (planned, owned by WW-22):
- `LastClientManagerIT` (DEC-08, pending PO approval): removing the last active client manager through the shared service, and the guard called as deactivation calls it → 409 `LAST_CLIENT_MANAGER`, nothing changed; two concurrent removals of the last two managers (independent transactions, synchronized start) → exactly one succeeds. WW-86 tests only its own deactivation calling the guard.
- Deactivated member (DEC-19): listed with `status: DEACTIVATED`; any placement → 409 `ACCOUNT_DEACTIVATED`, nothing changed.
- `EMPLOYEE` removal (DEC-10, XD-15c, pending PO approval): future and open-window bookings cancelled free; trip in progress → 409 `ACTIVE_TRIP`, nothing changed (after WW-30/31/87).
- Q14 refusal: removing a person's only role → 409, nothing changed (provisional).
- RLS with and without tenant context: under no scope, unfiltered `SELECT` on each of the four tables returns no tenant row; app user has no BYPASSRLS.

## Selective TDD

BR19 touches quota and charge attribution, a critical rule under the QA Manual (§ selective TDD: quotas). Write the BR19 rule test first, keep the failing (RED) evidence, then the minimal code (GREEN). Same for `MembershipPolicy` (security rule) and the last-manager guard. Do not reconstruct history.

## Two-tenant test (AC5)

Setup: Org A with "Cardiology" and employee `subA`; Org B with manager `mgrB`. As `mgrB`:
- `GET /departments`, `GET /memberships`: no item of Org A.
- `GET /memberships/{subA}`: 404 `MEMBER_NOT_FOUND`, body equal (except `instance`) to the one for a random unknown subject.
- `PUT /memberships/{subA}`: 404, Org A rows unchanged.
- `PUT /memberships/{own employee}` with `departmentId` of Org A: 404 `DEPARTMENT_NOT_FOUND`, same body as an unknown id; no row changed.
- `POST /departments` with an `organizationId` field of Org A in the body: ignored or rejected; the department is never created in Org A.
- Repository level under Org B scope: unfiltered `SELECT` on `department` returns no Org A row (RLS), and an `UPDATE` of an Org A row affects 0 rows.
- A user holding an operator role and `CLIENT_MANAGER` of Org B: same results (explicit filter, not only RLS).
- Statuses per XD-14 (404 for foreign and unknown ids).

Also: employee, technician, fleet manager and admin get 403 on every route (FR-017); no token 401 (existing WW-85 matrix, consumed).

## BR19 transfer test and the booking fixture

Booking does not exist on `main`. Decision (Q6 outcome):
1. Now: unit rule test, plus `PlacementIT` asserting that a placement issues no statement on any table except `membership` (no cascade, nothing else touched).
2. After WW-30 merges: `Br19TransferIT` and the Cucumber scenario create bookings through WW-30's real implementation (no test-only booking table), move the employee, then assert: the old booking's stored department unchanged, not deleted, not cancelled; WW-30's quota count for the old department still includes it during its interval; a new booking stores the new department. The integration test is owned by WW-22 but runs only with WW-30; charge attribution is asserted by the billing stories (consumer tests).
3. Until step 2 runs, the AC3 Xray Test is not executable and AC3 is not declared verified.

Boundary values: booking ending exactly at the move instant (half-open, counted only while it lasts, BR2/BR19 "until they end"); move with zero bookings; move to the same department.

## Concurrency tests

- Two concurrent placements of one subject: final state equals one of the two requests, never a mix of departments across rows.
- Duplicate department creation race.
- Move versus booking (after WW-30, XD-17): synchronized start; the booking's department is either old or new and consistent with the commit order.
- Two concurrent removals of the last two client managers: exactly one succeeds.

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
    When I set the department of "e1" to "Cardiology" and the role "EMPLOYEE"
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
- Charges per department: billing stories (WW-88/WW-118) own the consumer tests; this story only fixes the attribution rule.
- Usage by stored department: WW-24 consumer tests.
- Deactivation flow and the admin role endpoint: WW-86 (it reuses the shared service tested here).
- Role-removal effects on bookings (DEC-10): owned by WW-22; integration tests once WW-30/WW-31/WW-87 exist.
- Sign-in, 401, CSRF: WW-85.
- k6: no SLO on these routes.
