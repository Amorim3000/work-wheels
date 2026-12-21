# WW-90. The fixture and its expected values are specs/WW-90-business-kpis/test-design (organizations A and B, 48 h
# from 2025-12-01); a person other than the implementer still has to check them by hand (D16, task T004).
@REQ_WW-90
Feature: Business KPIs for client managers (WW-90)
  As a client manager
  I want utilization, availability, uses per vehicle-day and repair time for my organization
  So that I can judge the service against the contract

  Background:
    Given organizations A and B with the hand-computed KPI fixture

  @TEST_WW-274 @AC1
  Scenario: Utilization is time in use over active time
    Given I am the KPI client manager of organization A
    When I ask for the business KPIs of the fixture period
    Then the response status is 200
    And utilization is 0.0694
    And utilization is computed from 5.0 over 72.0

  # PO Q-01 and Q-03 (19 Dec): available = active and not in maintenance; the target is per organization, 90 % by default.
  @TEST_WW-275 @AC2
  Scenario: Availability is serviceable time over active time, next to the organization's target
    Given I am the KPI client manager of organization A
    When I ask for the business KPIs of the fixture period
    Then availability is 0.9167
    And availability is computed from 66.0 over 72.0
    And the availability target is 0.9 and it is met

  @TEST_WW-275 @AC2
  Scenario: Without a configured target, no target is shown as 0 % or as a miss
    Given I am the KPI client manager of organization B
    When I ask for the business KPIs of the fixture period
    Then the availability target is unavailable, not a miss

  @TEST_WW-276 @AC3
  Scenario: Uses per active vehicle per day and mean time to repair of fault tickets
    Given I am the KPI client manager of organization A
    When I ask for the business KPIs of the fixture period
    Then usesPerVehicleDay is 1.0
    And usesPerVehicleDay is computed from 3.0 over 3.0
    And meanTimeToRepair is 14.3
    And meanTimeToRepair is computed from 43.0 over 3.0

  @TEST_WW-277 @AC4
  Scenario Outline: Each organization's values match the hand-computed fixture
    Given I am the KPI client manager of organization <organization>
    When I ask for the business KPIs of the fixture period
    Then utilization is <utilization>
    And usesPerVehicleDay is <uses>
    And meanTimeToRepair is <repair>

    Examples:
      | organization | utilization | uses | repair |
      | A            | 0.0694      | 1.0  | 14.3   |
      | B            | 1.0         | 0.0  | 1.0    |

  @TEST_WW-278 @AC5
  Scenario: Without active time the time KPIs are unavailable, never 0
    Given an organization whose only vehicle was inactive the whole period
    And I am the KPI client manager of organization it
    When I ask for the business KPIs of the fixture period
    Then the response status is 200
    And utilization is unavailable because NO_ACTIVE_TIME
    And availability is unavailable because NO_ACTIVE_TIME
    And usesPerVehicleDay is unavailable because NO_ACTIVE_TIME
    And meanTimeToRepair is unavailable because NO_RESOLVED_REPAIR

  @TEST_WW-278 @AC5
  Scenario: A period starting before trips were recorded shows the trip KPIs as unavailable
    Given an organization whose vehicle has been available since "2024-12-01"
    And I am the KPI client manager of organization it
    When I ask for the business KPIs from 2024-12-30 to 2025-01-02
    Then utilization is unavailable because TRIPS_NOT_RECORDED
    And usesPerVehicleDay is unavailable because TRIPS_NOT_RECORDED
    And availability is 1.0

  @TEST_WW-279 @AC6
  Scenario: Naming another organization changes nothing
    Given I am the KPI client manager of organization A
    When I ask for the business KPIs of the fixture period naming organization B
    Then the response status is 200
    And utilization is 0.0694
    And meanTimeToRepair is 14.3

  @TEST_WW-279 @AC6
  Scenario: An employee cannot see the business KPIs
    Given I am signed in as an employee of A
    When I ask for the business KPIs of the fixture period
    Then the response status is 403
