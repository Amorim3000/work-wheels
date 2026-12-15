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
    When I request a 121 minute booking at that hub
    Then the booking response is 422 with code "MAX_DURATION"
