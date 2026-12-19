# Key: WW-95 is the umbrella Xray Test of WW-88 until QA splits it per criterion (specs/WW-88-end-use/xray-mapping.md).
@REQ_WW-88
Feature: End a trip at a hub (WW-88)
  As an employee on a trip
  I want to return the vehicle to a hub with space
  So that my trip ends, my deposit is released and colleagues can use the vehicle

  Background:
    Given an employee with an open booking for a vehicle at the hub
    And I start my booked trip

  @TEST_WW-260 @AC1
  Scenario: Returning to a hub with space completes the trip
    When I end the trip at the other hub
    Then the trip answer is 200 with trip status "COMPLETED"
    And the vehicle is "AVAILABLE" at the other hub
    And my booking has exactly 1 deposit release
    When the billing job runs
    Then the provider holds exactly 0 deposits for my booking

  @TEST_WW-260 @AC1
  Scenario: A vehicle with a blocking ticket is returned into maintenance
    Given a blocking ticket is open for the vehicle
    When I end the trip at the other hub
    Then the trip answer is 200 with trip status "COMPLETED"
    And the vehicle is "MAINTENANCE" at the other hub

  @TEST_WW-261 @AC2
  Scenario: A full hub refuses the return, extends the grace once and suggests hubs with space
    Given the other hub is full
    When I end the trip at the other hub
    Then the trip answer is 409 with code "HUB_FULL"
    And the answer suggests the starting hub
    And I must return by 25 minutes after the planned end
    When I end the trip at the other hub
    Then I must return by 25 minutes after the planned end
    And my trip is still in progress

  @TEST_WW-262 @AC3
  Scenario: Two trips returning to the last place: one completes and the other is refused
    Given the other hub has one free place
    And a colleague is also on a trip
    When we both end our trips at the other hub at the same time
    Then one return is completed and the other is refused with "HUB_FULL"
    And the other hub has no free place and is not above its capacity

  @TEST_WW-263 @AC4
  Scenario Outline: An unknown hub is refused without revealing anything
    When I end the trip at <hub>
    Then the trip answer is 404 with code "HUB_NOT_FOUND"
    And my trip is still in progress
    And my booking has exactly 0 deposit releases

    Examples:
      | hub                           |
      | a hub that does not exist     |
      | a hub of another organization |

  @TEST_WW-264 @AC5
  Scenario: Repeating the return completes the trip once
    When I end the trip at the other hub
    And I end the trip at the other hub
    Then the trip answer is 200 with trip status "COMPLETED"
    And both answers are the same trip
    And my booking has exactly 1 deposit release

  @TEST_WW-265 @AC6
  Scenario: The employee is warned five minutes before the planned end and again when it is reached
    When 6 minutes are left until the planned end
    Then the trip shows no warning
    When 4 minutes are left until the planned end
    Then the trip warns "END_APPROACHING"
    When 0 minutes are left until the planned end
    Then the trip warns "RETURN_BY" with the end of the 10 minute grace

  # BR13 and PO decision Q88-9 (PR #126, 2026-12-17): in-app reminders every 15 minutes while overtime runs.
  @TEST_WW-265 @BR13 @Q88-9
  Scenario: While overtime runs the employee is reminded every 15 minutes
    When the trip has been in overtime for 0 minutes and 30 seconds
    Then the trip reminds about overtime 0 minutes after the return-by time
    When the trip has been in overtime for 14 minutes and 30 seconds
    Then the trip reminds about overtime 0 minutes after the return-by time
    When the trip has been in overtime for 15 minutes and 30 seconds
    Then the trip reminds about overtime 15 minutes after the return-by time
    When the trip has been in overtime for 31 minutes and 0 seconds
    Then the trip reminds about overtime 30 minutes after the return-by time
