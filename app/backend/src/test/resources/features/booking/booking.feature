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
  Scenario: A booking longer than the approved maximum is refused
    Given a client employee has a hub with an available "ELECTRIC_BIKE" vehicle
    When I request a 91 minute booking at that hub
    Then the booking response is 422 with code "MAX_DURATION"

  @TEST_WW-110 @AC3
  Scenario: A department with no quota refuses without creating a booking
    Given a client employee has a hub with an available "ELECTRIC_BIKE" vehicle
    When the department quota is zero and I request a 30 minute booking at that hub
    Then the booking response is 409 with code "QUOTA_EXCEEDED"
    And my booking list contains 0 bookings

  @TEST_WW-111 @AC4
  Scenario: A second booking is accepted after the configured turnaround
    Given a client employee has a hub with an available "ELECTRIC_BIKE" vehicle
    When I request a 30 minute booking at that hub
    Then the booking response is 201 and has status "CONFIRMED"
    When I request another 30 minute booking after the turnaround at that hub
    Then the booking response is 201 and has status "CONFIRMED"

  @TEST_WW-112 @AC5
  Scenario: Two departments competing for the last vehicle produce one committed booking
    Given a client employee has a hub with an available "ELECTRIC_BIKE" vehicle
    When two departments race for the last vehicle
    Then exactly one race request is accepted and one is refused for the vehicle

  @TEST_WW-113 @AC6
  Scenario: A future start inside the five minute lead is refused
    Given a client employee has a hub with an available "ELECTRIC_BIKE" vehicle
    When I request a booking starting 4 minutes from now
    Then the booking response is 422 with code "VALIDATION_FAILED"
    And the validation response names field "start"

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
