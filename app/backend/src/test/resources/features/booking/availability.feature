# Executable acceptance criteria of WW-29. The wider design (test-design/features) awaits QA approval; every value that has
# a boundary is also checked row by row in AvailabilityAgreementIT and AvailabilityApiIT.
# Xray (WW-294): one @TEST_ key per scenario, WW-296 (AC1) to WW-301 (AC6), split from umbrella WW-44.
@REQ_WW-29
Feature: Search available vehicles by hub, type and time (WW-29)
  As an employee
  I want to see which vehicles I could really book
  So that I choose a plan the booking will accept

  Background:
    Given it is "2026-12-14T09:00:00Z"
    And Marta is an employee of a department with a quota of 10 vehicles

  @AC1 @TEST_WW-296
  Scenario: Only a vehicle that satisfies every condition is listed, with its battery
    Given the hub "Outpatient Clinic" has these vehicles:
      | vehicle | type          | state       | active | battery |
      | EB-1    | ELECTRIC_BIKE | AVAILABLE   | yes    | 80      |
      | EB-2    | ELECTRIC_BIKE | AVAILABLE   | no     | 80      |
      | EB-3    | ELECTRIC_BIKE | MAINTENANCE | yes    | 80      |
      | EB-4    | ELECTRIC_BIKE | RETIRED     | yes    | 80      |
      | CB-1    | CARGO_BIKE    | AVAILABLE   | yes    | 80      |
    And the hub "Main Building" has an electric bike "EB-9"
    When Marta searches "Outpatient Clinic" for an electric bike from "2026-12-15T14:00:00Z" for 60 minutes
    Then she is offered "EB-1" with 80 percent battery and nothing else

  @AC1 @TEST_WW-296
  Scenario Outline: The minimum battery of 20 percent only applies to an immediate start
    Given the hub "Outpatient Clinic" has an electric bike "EB-1" with <battery> percent battery
    When Marta searches "Outpatient Clinic" for an electric bike from "<start>" for 60 minutes
    Then she is offered <offer>

    Examples:
      | battery | start                | offer                          |
      | 19      | now                  | no vehicle                     |
      | 20      | now                  | "EB-1" with 20 percent battery |
      | 19      | 2026-12-14T09:00:00Z | no vehicle                     |
      | 19      | 2026-12-14T09:05:00Z | "EB-1" with 19 percent battery |
      | 19      | 2026-12-15T14:00:00Z | "EB-1" with 19 percent battery |

  @AC1 @TEST_WW-296
  Scenario Outline: The vehicle the booking would assign comes first (BR20, revision 2 of 2026-12-16)
    Given the hub "Outpatient Clinic" has an electric bike "EB-1" with 95 percent battery
    And the hub "Outpatient Clinic" has an electric bike "EB-2" with 60 percent battery
    And the hub "Outpatient Clinic" has an electric bike "EB-3" with 90 percent battery
    And "EB-1" is booked from "2026-12-15T12:00:00Z" to "<previous end>"
    And "EB-2" is booked from "2026-12-15T12:00:00Z" to "2026-12-15T12:30:00Z"
    When Marta searches "Outpatient Clinic" for an electric bike from "2026-12-15T14:00:00Z" for 60 minutes
    Then she is offered "<order>" in this order
    And her booking of the same period is accepted on "<assigned>"

    Examples:
      | previous end         | order            | assigned |
      | 2026-12-15T13:01:00Z | EB-3, EB-2, EB-1 | EB-3     |
      | 2026-12-15T13:00:00Z | EB-1, EB-3, EB-2 | EB-1     |

  @AC1 @TEST_WW-296
  Scenario Outline: A full department quota leaves nothing to offer, even with a free vehicle
    Given Marta is an employee of a department with a quota of 1 vehicle
    And the hub "Outpatient Clinic" has an electric bike "EB-1"
    And the hub "Main Building" has an electric bike "EB-2"
    And her department has booked "EB-2" from "2026-12-15T14:00:00Z" to "2026-12-15T15:00:00Z"
    When Marta searches "Outpatient Clinic" for an electric bike from "<start>" for 60 minutes
    Then she is offered <offer>
    And her booking of the same period is <booking>

    Examples:
      | start                | offer                                  | booking                       |
      | 2026-12-15T14:30:00Z | no vehicle because of "QUOTA_EXCEEDED" | refused with "QUOTA_EXCEEDED" |
      | 2026-12-15T15:00:00Z | "EB-1"                                 | accepted on "EB-1"            |

  @AC2 @TEST_WW-297
  Scenario Outline: A vehicle needs ten minutes between two uses
    Given the hub "Outpatient Clinic" has an electric bike "EB-1"
    And "EB-1" is booked from "2026-12-15T10:00:00Z" to "2026-12-15T11:00:00Z"
    And "EB-1" is booked from "2026-12-15T12:00:00Z" to "2026-12-15T13:00:00Z"
    When Marta searches "Outpatient Clinic" for an electric bike from "<start>" for <minutes> minutes
    Then she is offered <offer>
    And her booking of the same period is <booking>

    Examples:
      | start                | minutes | offer      | booking                |
      | 2026-12-15T11:09:00Z | 30      | no vehicle | refused with "OVERLAP" |
      | 2026-12-15T11:10:00Z | 30      | "EB-1"     | accepted on "EB-1"     |
      | 2026-12-15T11:10:00Z | 40      | "EB-1"     | accepted on "EB-1"     |
      | 2026-12-15T11:10:00Z | 41      | no vehicle | refused with "OVERLAP" |

  @AC3 @TEST_WW-298
  Scenario Outline: A battery reading older than 50 seconds is unknown and shows no number
    Given the hub "Outpatient Clinic" has an electric bike "EB-1" with 70 percent battery read <age> seconds ago
    When Marta searches "Outpatient Clinic" for an electric bike from "<start>" for 60 minutes
    Then she is offered <offer>

    Examples:
      | age | start                | offer                          |
      | 50  | 2026-12-15T14:00:00Z | "EB-1" with 70 percent battery |
      | 51  | 2026-12-15T14:00:00Z | "EB-1" with an unknown battery |
      | 51  | now                  | no vehicle                     |

  @AC4 @TEST_WW-299
  Scenario: When nothing is free, the next free start and another hub are suggested and can be booked
    Given the hub "Outpatient Clinic" has an electric bike "EB-1"
    And the hub "Main Building" has an electric bike "EB-2"
    And "EB-1" is booked from "2026-12-15T14:00:00Z" to "2026-12-15T15:00:00Z"
    When Marta searches "Outpatient Clinic" for an electric bike from "2026-12-15T14:00:00Z" for 60 minutes
    Then she is offered no vehicle because of "NO_VEHICLE_AVAILABLE"
    And the next free start is "2026-12-15T15:10:00Z"
    And the other hubs are "Main Building"
    And her booking from the next free start is accepted on "EB-1"

  @AC4 @TEST_WW-299
  Scenario: The next free start waits for the department quota as well
    Given Marta is an employee of a department with a quota of 1 vehicle
    And the hub "Outpatient Clinic" has an electric bike "EB-1"
    And the hub "Main Building" has an electric bike "EB-2"
    And "EB-1" is booked from "2026-12-15T14:00:00Z" to "2026-12-15T15:00:00Z"
    And her department has booked "EB-2" from "2026-12-15T15:00:00Z" to "2026-12-15T17:00:00Z"
    When Marta searches "Outpatient Clinic" for an electric bike from "2026-12-15T14:00:00Z" for 60 minutes
    Then she is offered no vehicle because of "NO_VEHICLE_AVAILABLE"
    And the next free start is "2026-12-15T17:00:00Z"

  @AC4 @TEST_WW-299
  Scenario: Nothing is suggested when the fleet has no such vehicle
    Given the hub "Outpatient Clinic" has an electric bike "EB-1"
    When Marta searches "Outpatient Clinic" for a cargo bike from "2026-12-15T14:00:00Z" for 60 minutes
    Then she is offered no vehicle because of "NO_VEHICLE_AVAILABLE"
    And there is no next free start
    And there are no other hubs

  @AC5 @TEST_WW-300
  Scenario Outline: Wrong input is explained on its field
    Given the hub "Outpatient Clinic" has an electric bike "EB-1"
    When Marta searches "Outpatient Clinic" for an electric bike from "<start>" for <minutes> minutes
    Then the search is refused with "<code>" on "<fields>"

    Examples:
      | start                | minutes | code              | fields                |
      | 2026-12-15T14:00:00Z | 121     | MAX_DURATION      | durationMinutes       |
      | 2026-12-15T14:00:00Z | 0       | VALIDATION_FAILED | durationMinutes       |
      | 2026-12-14T08:59:59Z | 60      | VALIDATION_FAILED | start                 |
      | 2026-12-14T09:04:59Z | 60      | VALIDATION_FAILED | start                 |
      | 2027-01-13T09:00:01Z | 60      | VALIDATION_FAILED | start                 |
      | 2026-12-15T14:00:00  | 121     | VALIDATION_FAILED | durationMinutes,start |

  @AC6 @TEST_WW-301
  Scenario: Another organization's vehicles and hubs are invisible
    Given the hub "Outpatient Clinic" has an electric bike "EB-1"
    And the hub "North Depot" of another organization, 100 metres away, has an electric bike "NV-1"
    And "EB-1" is booked from "2026-12-15T14:00:00Z" to "2026-12-15T15:00:00Z"
    When Marta searches "Outpatient Clinic" for an electric bike from "2026-12-15T14:00:00Z" for 60 minutes
    Then she is offered no vehicle because of "NO_VEHICLE_AVAILABLE"
    And there are no other hubs
    And the answer does not mention "NV-1" or "North Depot"
    When Marta searches "North Depot" for an electric bike from "2026-12-15T14:00:00Z" for 60 minutes
    Then the hub is not found, exactly as a hub that does not exist
