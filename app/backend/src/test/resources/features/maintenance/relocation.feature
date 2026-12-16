# WW-33, specs/WW-33-relocate-vehicles. The move's in-transit phase (start frees the origin) is proposal XD-13, pending
# the Product Owner: AC2 and AC3 here are the reformulated criteria, not the Jira text. No Xray keys are assigned.
Feature: Relocate a vehicle between two hubs of its organization

  Background:
    Given an organization with hub "North" of 10 places and hub "South" of 2 places
    And an available vehicle parked at "North"

  @REQ_WW-33 @AC1 @TEST_pending
  Scenario: The fleet manager opens a relocation and assigns it
    When the fleet manager creates a relocation from "North" to "South"
    Then the relocation response status is 201
    And the relocation ticket is "OPEN"
    And the vehicle is at "North"
    When the fleet manager assigns the relocation to the technician
    Then the relocation ticket is "ASSIGNED"

  @REQ_WW-33 @AC2 @TEST_pending @pending_po
  Scenario: Starting the relocation frees the origin and leaves the destination as it was
    Given the relocation from "North" to "South" is assigned
    When the technician starts the relocation
    Then the relocation response status is 200
    And the vehicle is in transit to "South"
    And hub "North" holds 0 vehicles
    And hub "South" holds 0 vehicles

  @REQ_WW-33 @AC3 @TEST_pending @pending_po
  Scenario: Completing the relocation occupies the destination
    Given the relocation from "North" to "South" is in progress
    When the technician completes the relocation
    Then the relocation response status is 200
    And the relocation ticket is "RESOLVED"
    And the vehicle is at "South"
    And hub "South" holds 1 vehicles

  @REQ_WW-33 @AC3 @TEST_pending @pending_po
  Scenario: A full destination keeps the relocation in progress until a place is free
    Given the relocation from "North" to "South" is in progress
    And hub "South" has 2 other vehicles
    When the technician completes the relocation
    Then the relocation is refused with status 409 and code "HUB_FULL"
    And the relocation ticket is "IN_PROGRESS"
    And the vehicle is in transit to "South"
    When a vehicle leaves hub "South"
    And the technician completes the relocation
    Then the relocation ticket is "RESOLVED"
    And hub "South" holds 2 vehicles

  @REQ_WW-33 @AC5 @TEST_pending
  Scenario: Completing twice moves the vehicle once
    Given the relocation from "North" to "South" is in progress
    When the technician completes the relocation
    And the technician completes the relocation
    Then the relocation response status is 200
    And hub "South" holds 1 vehicles

  @REQ_WW-33 @AC4 @TEST_pending
  Scenario Outline: A vehicle that is not available is not relocated
    Given the vehicle's state is "<state>"
    When the fleet manager creates a relocation from "North" to "South"
    Then the relocation is refused with status 409 and code "<code>"
    And the vehicle is at "North"

    Examples:
      | state       | code                    |
      | IN_USE      | VEHICLE_IN_TRIP         |
      | RESERVED    | VEHICLE_NOT_RELOCATABLE |
      | MAINTENANCE | VEHICLE_NOT_RELOCATABLE |
      | RETIRED     | VEHICLE_NOT_RELOCATABLE |
