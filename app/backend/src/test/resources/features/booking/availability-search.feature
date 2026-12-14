# WW-29 acceptance at the HTTP boundary. The oracles follow spec.md and the public contracts.
# @pending_po marks behaviour proposed in spec.md (RQ-02/RQ-03/RQ-04) and not yet approved by
# the Product Owner; it is implemented behind that documented proposal.
# @TEST_TBD-new-split-of-WW-44-*: the umbrella Test WW-44 must be split; no Xray Test key exists
# yet and none is invented here.
@REQ_WW-29
Feature: Search available vehicles by hub, type and time (WW-29)
  As an employee
  I want to see which vehicles I could really book for a whole period
  So that I choose a plan the booking will accept

  Background:
    Given a WW-29 search organization with a hub and an employee
    And the department quota of the WW-29 organization is 5
    And the WW-29 search times start at now plus 2 hours

  @AC1 @TEST_TBD-new-split-of-WW-44-AC1
  Scenario: Only an active, eligible vehicle at the requested hub is listed with its battery
    Given the WW-29 vehicle "A1" of type "ELECTRIC_BIKE" at the searched hub with fresh battery 80
    And the WW-29 vehicle "A2" of type "ELECTRIC_BIKE" at the searched hub with fresh battery 80
    And the WW-29 vehicle "A2" is inactive
    And the WW-29 vehicle "A3" of type "ELECTRIC_BIKE" at the searched hub with fresh battery 80
    And the WW-29 vehicle "A3" is in maintenance
    And the WW-29 vehicle "C1" of type "CARGO_BIKE" at the searched hub with fresh battery 80
    When I search availability for type "ELECTRIC_BIKE" at the base time plus 0 minutes for 60 minutes
    Then the availability response status is 200
    And the listed availability identifiers are exactly "A1"
    And the availability vehicle "A1" shows battery 80
    And the availability response reason is empty

  @AC2 @TEST_TBD-new-split-of-WW-44-AC2
  Scenario: Eleven oh nine is inside the turnaround and eleven ten is free
    Given the WW-29 vehicle "B1" of type "ELECTRIC_BIKE" at the searched hub with fresh battery 80
    And the WW-29 vehicle "B2" of type "ELECTRIC_BIKE" at another WW-29 hub with fresh battery 80
    And the WW-29 employee books the searched hub type "ELECTRIC_BIKE" at the base time for 60 minutes
    When I search availability for type "ELECTRIC_BIKE" at the base time plus 69 minutes for 30 minutes
    Then the availability response status is 200
    And the listed availability identifiers are none
    And the availability response reason is "NO_VEHICLE_AVAILABLE"
    And the availability next free start is the base time plus 70 minutes
    When I search availability for type "ELECTRIC_BIKE" at the base time plus 70 minutes for 30 minutes
    Then the listed availability identifiers are exactly "B1"

  @AC3 @pending_po @TEST_TBD-new-split-of-WW-44-AC3
  Scenario: Stale and never-reported batteries are unknown for later and refused for now
    Given the WW-29 vehicle "S1" of type "ELECTRIC_BIKE" at the searched hub with stale battery 80
    And the WW-29 vehicle "N1" of type "ELECTRIC_BIKE" at the searched hub with no telemetry
    And the WW-29 vehicle "F1" of type "ELECTRIC_BIKE" at the searched hub with fresh battery 19
    When I search availability for type "ELECTRIC_BIKE" at the base time plus 0 minutes for 60 minutes
    Then the listed availability identifiers are exactly "F1, S1, N1"
    And the availability vehicle "S1" shows unknown battery
    And the availability vehicle "N1" shows unknown battery
    And the availability vehicle "F1" shows battery 19
    When I search availability for type "ELECTRIC_BIKE" starting at "now" for 30 minutes
    Then the availability response status is 200
    And the listed availability identifiers are none
    And the availability response reason is "NO_VEHICLE_AVAILABLE"

  @AC1 @AC4 @pending_po @TEST_TBD-new-split-of-WW-44-AC4
  Scenario: The department quota empties the result and another hub is not offered
    Given the department quota of the WW-29 organization is 1
    And the WW-29 vehicle "Q1" of type "ELECTRIC_BIKE" at the searched hub with fresh battery 80
    And the WW-29 vehicle "Q2" of type "ELECTRIC_BIKE" at another WW-29 hub with fresh battery 80
    And the WW-29 employee books the searched hub type "ELECTRIC_BIKE" at the base time for 60 minutes
    When I search availability for type "ELECTRIC_BIKE" at the base time plus 30 minutes for 30 minutes
    Then the availability response status is 200
    And the listed availability identifiers are none
    And the availability response reason is "QUOTA_EXCEEDED"
    And the availability response has no other hubs

  @AC5 @AC6 @TEST_TBD-new-split-of-WW-44-AC5
  Scenario: Invalid input lists every field and a foreign hub is not disclosed
    When I search availability without a hub for type "HOVERBOARD" starting at "not-an-instant" for 0 minutes
    Then the availability response status is 422
    And the availability error code is "VALIDATION_FAILED"
    And the availability error lists fields "hubId, type, start, durationMinutes"
    When I search availability for type "ELECTRIC_BIKE" for the hub "00000000-0000-0000-0000-000000000001" at the base time plus 0 minutes for 60 minutes
    Then the availability response status is 404
    And the availability error code is "HUB_NOT_FOUND"

  @AC1 @AC6
  Scenario: A caller without the employee role is refused before any lookup
    When the WW-29 caller is signed in as a client manager
    And I search availability for type "ELECTRIC_BIKE" at the base time plus 0 minutes for 60 minutes
    Then the availability response status is 403
    And the availability error code is "ACCESS_DENIED"
