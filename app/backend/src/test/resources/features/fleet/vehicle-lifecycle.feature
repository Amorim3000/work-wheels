@REQ_WW-91
Feature: Activate, deactivate and retire vehicles (US22)
  As a fleet operations manager
  I want to activate, deactivate and retire vehicles
  So that only usable vehicles are offered and their history can be followed

  # Executable subset of specs/WW-91-vehicle-activation/test-design. Scenarios that need booking (WW-30) are not here:
  # moving bookings and notifying users is not implemented and is not claimed.

  Background:
    Given I am signed in as a fleet manager

  @TEST_pending @AC1-partial
  Scenario: Activating a newly registered vehicle leaves it available
    Given a registered vehicle with identifier "WW-LC-1", type "ELECTRIC_BIKE" and attributes "model=Test-E1"
    When I activate vehicle "WW-LC-1"
    Then the response status is 200
    And the vehicle "WW-LC-1" is active
    And the vehicle "WW-LC-1" has state "AVAILABLE"

  @TEST_pending @AC2
  Scenario: Activating a vehicle in maintenance keeps it in maintenance
    Given a vehicle "WW-LC-2" in state "MAINTENANCE"
    When I activate vehicle "WW-LC-2"
    Then the response status is 200
    And the vehicle "WW-LC-2" is active
    And the vehicle "WW-LC-2" has state "MAINTENANCE"

  @TEST_pending @AC3-partial
  Scenario: Deactivating clears the flag and keeps the state
    Given a vehicle "WW-LC-3" in state "RESERVED"
    And I activate vehicle "WW-LC-3"
    When I deactivate vehicle "WW-LC-3"
    Then the response status is 200
    And the vehicle "WW-LC-3" is inactive
    And the vehicle "WW-LC-3" has state "RESERVED"

  @TEST_pending @AC4
  Scenario: A vehicle in use cannot be retired and the error says what it is
    Given a vehicle "WW-LC-4" in state "IN_USE"
    When I retire vehicle "WW-LC-4"
    Then the response status is 409
    And the error code is "VEHICLE_LIFECYCLE_CONFLICT"
    And the error says the current state is "IN_USE"
    And the vehicle "WW-LC-4" has state "IN_USE"

  @TEST_pending @AC4
  Scenario: A retired vehicle accepts no later change
    Given a registered vehicle with identifier "WW-LC-5", type "CARGO_BIKE" and attributes "model=Test-C1"
    And I retire vehicle "WW-LC-5"
    When I activate vehicle "WW-LC-5"
    Then the response status is 409
    And the error says the current state is "RETIRED"

  @TEST_pending @AC5
  Scenario: Every change of state or flag is recorded with who made it
    Given a registered vehicle with identifier "WW-LC-6", type "ELECTRIC_BIKE" and attributes "model=Test-E1"
    And I activate vehicle "WW-LC-6"
    And I deactivate vehicle "WW-LC-6"
    And I deactivate vehicle "WW-LC-6"
    When I retire vehicle "WW-LC-6"
    Then the lifecycle history of vehicle "WW-LC-6" is "REGISTER,ACTIVATE,DEACTIVATE,RETIRE"
    And every entry of vehicle "WW-LC-6" names the signed-in user

  @TEST_pending @AC6
  Scenario: A client manager cannot operate a vehicle
    Given a registered vehicle with identifier "WW-LC-7", type "ELECTRIC_BIKE" and attributes "model=Test-E1"
    And I am signed in as a client manager of an unrelated organization
    When I retire vehicle "WW-LC-7"
    Then the response status is 403
    And I am signed in as a fleet manager
    And the vehicle "WW-LC-7" has state "AVAILABLE"
