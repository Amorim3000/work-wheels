@REQ_WW-30 @WW30_booking
Feature: Book a vehicle (WW-30)
  As an employee
  I want to reserve an eligible vehicle for a time interval
  So that I can plan a work trip

  @TEST_pending @AC1 @AC6
  Scenario: A department vehicle-type deny-list does not block a matching fleet vehicle in the MVP
    Given a client employee has a hub with an available "ELECTRIC_BIKE" vehicle restricted by department
    When I request a 60 minute booking at that hub
    Then the booking response is 201 and has status "CONFIRMED"
    And my booking list contains 1 booking

  @TEST_pending @AC2
  Scenario: A booking longer than the approved maximum is refused
    Given a client employee has a hub with an available "ELECTRIC_BIKE" vehicle restricted by department
    When I request a 121 minute booking at that hub
    Then the booking response is 422 with code "MAX_DURATION"
