@REQ_WW-26
Feature: Fleet operator dashboard (US06)
  As a fleet operator
  I want to see vehicles by state, type and client, and a summary of open maintenance tickets
  So that shortages and SLA risks are visible early

  # Contract: GET /api/v1/dashboard/fleet and /api/v1/dashboard/tickets (specs/WW-26-operator-dashboard/spec.md). Every
  # scenario carries @TEST_WW-41, the umbrella Xray Test of WW-26, until the atomic Tests AT-US06-AC1 to AC5 exist; the
  # owner then replaces each tag with the key of its criterion (the @ACn tag says which). Exact counts are taken inside
  # client organizations created by the scenario, because the database is shared by every test of the run. A vehicle is
  # put in a lifecycle state, active flag or organization by writing the row through the repository: activation (WW-91),
  # allocation (US01) and bookings do not exist yet. The ticket panel's link and the "unavailable" wording are checked by
  # Playwright (app/e2e/tests/dashboard.spec.ts). Synthetic data only.

  Background:
    Given I am signed in as a fleet manager

  @TEST_WW-41 @AC1
  Scenario: Each vehicle is counted once, in one lifecycle state, and the active flag is shown apart
    Given a client organization "Hospital"
    And these vehicles:
      | identifier   | type          | state       | active | client   |
      | WW-DSH-0001  | ELECTRIC_BIKE | AVAILABLE   | yes    | Hospital |
      | WW-DSH-0002  | ELECTRIC_BIKE | RESERVED    | no     | Hospital |
      | WW-DSH-0003  | CARGO_BIKE    | IN_USE      | yes    | Hospital |
      | WW-DSH-0004  | ELECTRIC_BIKE | MAINTENANCE | no     | Hospital |
      | WW-DSH-0005  | CARGO_BIKE    | RETIRED     | no     | Hospital |
      | WW-DSH-0006  | ELECTRIC_BIKE | MAINTENANCE | yes    | Hospital |
    When I open the fleet dashboard for client "Hospital"
    Then the response status is 200
    And the dashboard counts 6 vehicles
    And the dashboard shows these state counts:
      | state       | count |
      | AVAILABLE   | 1     |
      | RESERVED    | 1     |
      | IN_USE      | 1     |
      | MAINTENANCE | 2     |
      | RETIRED     | 1     |
    And the dashboard shows 3 active and 3 inactive vehicles
    And the dashboard shows 4 "ELECTRIC_BIKE" and 2 "CARGO_BIKE" vehicles

  @TEST_WW-41 @AC1
  Scenario: Across the whole fleet the state counts and the active counts each add up to the total
    Given a client organization "Clinic"
    And these vehicles:
      | identifier   | type          | state       | active | client |
      | WW-DSH-0011  | ELECTRIC_BIKE | IN_USE      | yes    | Clinic |
      | WW-DSH-0012  | CARGO_BIKE    | RETIRED     | no     | none   |
    When I open the fleet dashboard
    Then the response status is 200
    And every lifecycle state is listed and the state counts add up to the total
    And the active and inactive counts add up to the total

  @TEST_WW-41 @AC2
  Scenario: A client filter counts only that client's vehicles and excludes unallocated ones
    Given a client organization "North"
    And a client organization "South"
    And these vehicles:
      | identifier   | type          | state       | active | client |
      | WW-DSH-0021  | ELECTRIC_BIKE | AVAILABLE   | no     | North  |
      | WW-DSH-0022  | CARGO_BIKE    | MAINTENANCE | no     | North  |
      | WW-DSH-0023  | ELECTRIC_BIKE | AVAILABLE   | no     | South  |
      | WW-DSH-0024  | ELECTRIC_BIKE | AVAILABLE   | no     | none   |
    When I open the fleet dashboard for client "North"
    Then the response status is 200
    And the dashboard counts 2 vehicles
    And the dashboard lists only client "North"
    And unallocated vehicles are reported as excluded, not as 0

  @TEST_WW-41 @AC2
  Scenario: A type filter counts only vehicles of that type
    Given a client organization "East"
    And these vehicles:
      | identifier   | type          | state     | active | client |
      | WW-DSH-0031  | ELECTRIC_BIKE | AVAILABLE | no     | East   |
      | WW-DSH-0032  | ELECTRIC_BIKE | IN_USE    | no     | East   |
      | WW-DSH-0033  | CARGO_BIKE    | AVAILABLE | no     | East   |
    When I open the fleet dashboard for client "East" and type "CARGO_BIKE"
    Then the response status is 200
    And the dashboard counts 1 vehicles
    And the dashboard shows these state counts:
      | state       | count |
      | AVAILABLE   | 1     |
      | RESERVED    | 0     |
      | IN_USE      | 0     |
      | MAINTENANCE | 0     |
      | RETIRED     | 0     |

  @TEST_WW-41 @AC2
  Scenario: Without a client filter unallocated vehicles are counted in their own group
    Given I have read the fleet dashboard
    And these vehicles:
      | identifier   | type          | state     | active | client |
      | WW-DSH-0041  | ELECTRIC_BIKE | AVAILABLE | no     | none   |
      | WW-DSH-0042  | CARGO_BIKE    | IN_USE    | no     | none   |
    When I open the fleet dashboard
    Then the response status is 200
    And the unallocated count is 2 higher than before
    And the total is 2 higher than before

  @TEST_WW-41 @AC3
  Scenario: A client with no available vehicle is highlighted as a shortage
    Given a client organization "Short"
    And a client organization "Served"
    And a client organization "Empty"
    And these vehicles:
      | identifier   | type          | state       | active | client |
      | WW-DSH-0051  | ELECTRIC_BIKE | MAINTENANCE | yes    | Short  |
      | WW-DSH-0052  | ELECTRIC_BIKE | RETIRED     | no     | Short  |
      | WW-DSH-0053  | ELECTRIC_BIKE | IN_USE      | yes    | Short  |
      | WW-DSH-0054  | ELECTRIC_BIKE | AVAILABLE   | no     | Served |
      | WW-DSH-0055  | ELECTRIC_BIKE | AVAILABLE   | yes    | none   |
    When I open the fleet dashboard
    Then the response status is 200
    And client "Short" is highlighted as a shortage with 0 available vehicles
    And client "Empty" is highlighted as a shortage with 0 available vehicles
    And client "Served" is not highlighted as a shortage

  @TEST_WW-41 @AC4
  Scenario: The ticket panel counts open, unassigned and near-deadline tickets
    Given I have read the ticket panel
    And a registered vehicle with identifier "WW-DSH-0061", type "ELECTRIC_BIKE" and attributes "model=Test-E1"
    And a registered vehicle with identifier "WW-DSH-0062", type "ELECTRIC_BIKE" and attributes "model=Test-E1"
    And a registered vehicle with identifier "WW-DSH-0063", type "ELECTRIC_BIKE" and attributes "model=Test-E1"
    And an open ticket with priority "P1", fault category "COSMETIC_BODY" and blocking "false" for vehicle "WW-DSH-0061"
    And an open ticket with priority "P1", fault category "COSMETIC_BODY" and blocking "false" for vehicle "WW-DSH-0062"
    And the ticket of vehicle "WW-DSH-0062" has 30 minutes left of its 4 hour SLA
    And an open ticket with priority "P1", fault category "COSMETIC_BODY" and blocking "false" for vehicle "WW-DSH-0063"
    And the ticket of vehicle "WW-DSH-0063" has 30 minutes left of its 4 hour SLA
    And the ticket of vehicle "WW-DSH-0063" is assigned to technician "carlos.mendes"
    When I open the ticket panel
    Then the response status is 200
    And the ticket panel shows 3 more open, 2 more unassigned and 1 more near-deadline tickets than before

  @TEST_WW-41 @AC5
  Scenario: Counts reflect the committed state while vehicles change concurrently
    Given a client organization "Busy"
    And these vehicles:
      | identifier   | type          | state     | active | client |
      | WW-DSH-0071  | ELECTRIC_BIKE | AVAILABLE | no     | Busy   |
      | WW-DSH-0072  | ELECTRIC_BIKE | AVAILABLE | no     | Busy   |
      | WW-DSH-0073  | ELECTRIC_BIKE | AVAILABLE | no     | Busy   |
      | WW-DSH-0074  | ELECTRIC_BIKE | AVAILABLE | no     | Busy   |
      | WW-DSH-0075  | ELECTRIC_BIKE | AVAILABLE | no     | Busy   |
      | WW-DSH-0076  | ELECTRIC_BIKE | AVAILABLE | no     | Busy   |
    When blocking tickets are opened at the same time for every vehicle of client "Busy" while its dashboard is read
    Then every read during the changes counted each of the 6 vehicles exactly once
    And the dashboard for client "Busy" now shows 0 "AVAILABLE" and 6 "MAINTENANCE" vehicles
    And client "Busy" is highlighted as a shortage with 0 available vehicles
