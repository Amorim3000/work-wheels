# Key: WW-122 is the umbrella Xray Test of WW-118 until QA splits it per criterion (tasks T005).
# Slice 1 only (US1, US2.1). Oracle values need the independent test design of T004 (D16).
# The booking lasts 30 minutes, so the overdue threshold is 30 minutes after the planned end.
@REQ_WW-118
Feature: Overtime charge of a late return (WW-118)
  As the organization paying for a department's trips
  I want a late return charged per started 15-minute block after the grace, once
  So that overtime is billed fairly and never twice

  Background:
    Given an employee with an open booking for a vehicle at the hub
    And I start my booked trip

  @TEST_WW-122 @US1 @BR13
  Scenario: A return inside the 10-minute grace has no overtime charge
    When I end the trip at the other hub 9 minutes after the planned end
    Then the trip answer is 200 with trip status "COMPLETED"
    And my trip has no overtime charge

  @TEST_WW-122 @US1 @BR13
  Scenario Outline: Each started 15-minute block after the grace costs 2 euros
    When I end the trip at the other hub <late> minutes after the planned end
    Then the trip answer is 200 with trip status "COMPLETED"
    And my trip has one overtime charge of <cents> cents billed to my department, "PENDING"
    When the billing job runs
    Then my trip has one overtime charge of <cents> cents billed to my department, "SUCCEEDED"

    Examples:
      | late | cents |
      | 11   | 200   |
      | 26   | 400   |

  @TEST_WW-122 @US2 @BR25
  Scenario: The charge stops growing at the overdue threshold
    When I end the trip at the other hub 90 minutes after the planned end
    Then my trip has one overtime charge of 400 cents billed to my department, "PENDING"

  @TEST_WW-122 @US1 @SLO7
  Scenario: Repeating the late return records and charges the overtime once
    When I end the trip at the other hub 26 minutes after the planned end
    And I end the trip at the other hub
    And the billing job runs
    And the billing job runs
    Then my trip has one overtime charge of 400 cents billed to my department, "SUCCEEDED"

  # Slices 2 and 3 (US2, US3, R-4). The recovery ticket is the operator's alert (FR-008).
  @TEST_WW-122 @US2 @US3 @BR12 @BR25
  Scenario: An unreturned trip becomes overdue, gets a recovery ticket and is closed with the deposit captured
    When the trip is 31 minutes past its planned end and the overdue job runs
    Then my trip is "OVERDUE" with one open recovery ticket
    When the fleet manager closes the trip after recovery, confirming the fault: no
    Then the trip answer is 200 with trip status "RECOVERED"
    And my trip has one overtime charge of 400 cents billed to my department, "PENDING"
    And my deposit is captured and not released

  @TEST_WW-122 @US3 @R-4 @Q-05
  Scenario: A fault the user reported during the trip, confirmed by the operator, releases the deposit
    Given I reported a fault of the vehicle during the trip
    When the trip is 31 minutes past its planned end and the overdue job runs
    And the fleet manager closes the trip after recovery, confirming the fault: yes
    Then the trip answer is 200 with trip status "RECOVERED"
    And my deposit is released and not captured

  @TEST_WW-122 @US3 @Q-05
  Scenario: Confirming a fault nobody reported still captures the deposit
    When the trip is 31 minutes past its planned end and the overdue job runs
    And the fleet manager closes the trip after recovery, confirming the fault: yes
    Then my deposit is captured and not released
