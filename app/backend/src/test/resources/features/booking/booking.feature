@REQ_WW-30 @WW30_booking
Feature: Book a vehicle (WW-30)
  As an employee
  I want to reserve an eligible vehicle for a time interval
  So that I can plan a work trip

  @TEST_WW-108 @AC1
  Scenario: An available fleet vehicle can be booked by a client employee
    Given a client employee has a hub with an available "ELECTRIC_BIKE" vehicle
    When I request a 60 minute booking at that hub
    Then the booking response is 201 and has status "CONFIRMED"
    And my booking list contains 1 booking

  @TEST_WW-109 @AC2
  Scenario: The approved maximum is accepted and maximum plus one minute is refused
    Given a client employee has a hub with an available "ELECTRIC_BIKE" vehicle
    When I request a 90 minute booking at that hub
    Then the booking response is 201 and has status "CONFIRMED"
    When I request a 91 minute booking at that hub
    Then the booking response is 422 with code "MAX_DURATION"
    And exactly 1 bookings were created

  @TEST_WW-110 @AC3
  Scenario: A full quota refuses another simultaneous booking
    Given a client employee has a hub with an available "ELECTRIC_BIKE" vehicle
    And I create a second vehicle for this hub
    And I set the department quota to 1
    When I request a 30 minute booking at that hub
    Then the booking response is 201 and has status "CONFIRMED"
    When I request another 30 minute booking at the same interval
    Then the booking response is 409 with code "QUOTA_EXCEEDED"
    And exactly 1 bookings were created

  @TEST_WW-110 @AC3
  Scenario: Adjacent booking intervals do not consume quota simultaneously
    Given a client employee has a hub with an available "ELECTRIC_BIKE" vehicle
    And I set the department quota to 1
    When I request a 30 minute booking at that hub
    Then the booking response is 201 and has status "CONFIRMED"
    When I request another booking 0 minutes after the first booking ends on a different vehicle
    Then the booking response is 201 and has status "CONFIRMED"
    And exactly 2 bookings were created

  @TEST_WW-111 @AC4
  Scenario: A booking is refused one minute inside turnaround and accepted at its boundary
    Given a client employee has a hub with an available "ELECTRIC_BIKE" vehicle
    When I request a 30 minute booking at that hub
    Then the booking response is 201 and has status "CONFIRMED"
    When I request another booking 9 minutes after the first booking ends
    Then the booking response is 409 with code "OVERLAP"
    When I request another booking 10 minutes after the first booking ends
    Then the booking response is 201 and has status "CONFIRMED"
    And exactly 2 bookings were created

  @TEST_WW-112 @AC5
  Scenario: Two departments competing for the last vehicle produce one committed booking
    Given a client employee has a hub with an available "ELECTRIC_BIKE" vehicle
    When two departments race for the last vehicle
    Then exactly one race request is accepted and one is refused for the vehicle

  @TEST_WW-112 @AC5
  Scenario: Requests competing for the last quota slot produce one committed booking
    Given a client employee has a hub with an available "ELECTRIC_BIKE" vehicle
    When two requests race for the last quota slot
    Then exactly one race request is accepted and one is refused for the quota

  @TEST_WW-113 @AC6
  Scenario: A future start inside the five minute lead is refused
    Given a client employee has a hub with an available "ELECTRIC_BIKE" vehicle
    When I request a booking starting 4 minutes from now
    Then the booking response is 422 with code "VALIDATION_FAILED"
    And the validation response names field "start"

  @TEST_WW-113 @AC6
  Scenario: A start at the five minute lead boundary is accepted
    Given a client employee has a hub with an available "ELECTRIC_BIKE" vehicle
    When I request a booking starting 5 minutes from now for 30 minutes
    Then the booking response is 201 and has status "CONFIRMED"

  @TEST_WW-113 @AC6
  Scenario: An inactive vehicle cannot be booked
    Given a client employee has a hub with an available "ELECTRIC_BIKE" vehicle
    When the available vehicle is inactive
    And I request a 30 minute booking at that hub
    Then the booking response is 409 with code "VEHICLE_UNAVAILABLE"
    And no booking was created

  @TEST_WW-113 @AC6
  Scenario: A vehicle under maintenance cannot be booked
    Given a client employee has a hub with an available "ELECTRIC_BIKE" vehicle
    When the available vehicle is under maintenance
    And I request a 30 minute booking at that hub
    Then the booking response is 409 with code "VEHICLE_UNAVAILABLE"
    And no booking was created

  @TEST_WW-113 @AC6
  Scenario: A vehicle at my hub that is allocated to another organization is never assigned
    Given a client employee has a hub with an available "ELECTRIC_BIKE" vehicle
    When the available vehicle is allocated to another organization
    And I request a 30 minute booking at that hub
    Then the booking response is 409 with code "VEHICLE_UNAVAILABLE"
    And no booking was created
    And the available vehicle has no booking

  @TEST_WW-113 @AC6
  Scenario: Immediate use refuses battery below 20 percent and accepts the threshold
    Given a client employee has a hub with an available "ELECTRIC_BIKE" vehicle
    When the available vehicle battery is 19 percent
    And I request an immediate booking for 30 minutes
    Then the booking response is 409 with code "VEHICLE_UNAVAILABLE"
    And no booking was created
    When the available vehicle battery is 20 percent
    And I request an immediate booking for 30 minutes
    Then the booking response is 201 and has status "CONFIRMED"

  @TEST_WW-113 @AC6
  Scenario: A booking 31 days ahead is refused by the booking horizon
    Given a client employee has a hub with an available "ELECTRIC_BIKE" vehicle
    When I request a booking starting 31 days from now for 30 minutes
    Then the booking response is 422 with code "VALIDATION_FAILED"
    And the validation response names field "start"
    And no booking was created

  @TEST_WW-113 @AC6
  Scenario: A booking exactly 30 days ahead is accepted
    Given a client employee has a hub with an available "ELECTRIC_BIKE" vehicle
    When I request a booking starting 30 days from now for 30 minutes
    Then the booking response is 201 and has status "CONFIRMED"

  @TEST_WW-238 @BR20
  Scenario: BR20 ranks the 90 minute gap candidate before the no-history and 30 minute candidates
    Given a client employee has a hub with an available "ELECTRIC_BIKE" vehicle
    When I create three vehicles with the BR20 example batteries and gaps
    And I request a 30 minute booking at the configured BR20 start
    Then the booking response is 201 and has status "CONFIRMED"
    And the selected vehicle is the BR20 90 minute gap candidate
    When I request another 30 minute booking at the same interval
    Then the booking response is 201 and has status "CONFIRMED"
    And the selected vehicle is the BR20 no-history candidate
    When I request another 30 minute booking at the same interval
    Then the booking response is 201 and has status "CONFIRMED"
    And the selected vehicle is the BR20 30 minute gap candidate

  @TEST_WW-114 @AC7
  Scenario: A suggested next-free start is actually bookable
    Given a client employee has a hub with an available "ELECTRIC_BIKE" vehicle
    When I request the same interval again after filling quota
    Then the booking response is 409 with code "QUOTA_EXCEEDED"
    When I book the suggested next-free alternative
    Then the booking response is 201 and has status "CONFIRMED"

  @TEST_WW-115 @AC8
  Scenario: A booking request cannot use another organization's hub
    Given a client employee has a hub with an available "ELECTRIC_BIKE" vehicle
    When I request a booking at a hub owned by another organization
    Then the booking response is 404 with code "HUB_NOT_FOUND"
