# WW-89 "My mobility" through the real trip flow of WW-87/WW-88. Fixture-heavy cases (charges of every kind, a 45-trip
# pagination walk, foreign cursors) are in MyMobilityIT; the page itself in app/e2e/tests/my-mobility.spec.ts.
@REQ_WW-89
Feature: My trips and charges (WW-89)
  As an employee
  I want to see my active trip, my upcoming bookings and what my past trips cost
  So that I know where I stand without asking anyone

  Background:
    Given an employee with an open booking for a vehicle at the hub

  @TEST_WW-269 @AC3
  Scenario: A confirmed booking that starts later is listed as upcoming
    Given my booking starts in 3 hours instead
    When I open my mobility
    Then the response status is 200
    And my upcoming bookings list 1 booking at "Campus" for "ELECTRIC_BIKE"
    And I have no active trip and no past trips

  # PO Q-05 (19 Dec): "upcoming" means a start still in the future.
  @TEST_WW-269 @AC3
  Scenario: A booking whose start time has passed is no longer upcoming
    When I open my mobility
    Then the response status is 200
    And my upcoming bookings list 0 bookings

  @TEST_WW-267 @AC1
  Scenario: A started trip is my active trip, with its start hub and return-by time
    Given I start my booked trip
    When I open my mobility
    Then my active trip is "IN_PROGRESS" from "Campus" with a return-by time
    And my upcoming bookings list 0 bookings

  @TEST_WW-268 @AC2
  Scenario: A trip returned on time reads "No charge"; the deposit hold and release are not listed
    Given I start my booked trip
    And I end the trip at the other hub
    When I open my mobility
    Then my latest past trip went from "Campus" to "Station" with no charge
    And I have no active trip

  @TEST_WW-270 @AC4
  Scenario: A colleague never sees my trip or my booking
    Given I start my booked trip
    And another employee of the organization without a booking
    When I open my mobility
    Then I have no active trip and no past trips
    And my upcoming bookings list 0 bookings

  @TEST_WW-270 @AC4
  Scenario: A history cursor cannot be invented
    When I ask for my past trips after the cursor "made-up"
    Then the response status is 400
    And my mobility refuses it with code "INVALID_CURSOR"
