# Independent test design for WW-29: the inventory endpoint GET /api/v1/vehicles must not change (no silent change).
# Status: designed, never executed. Draft / Pending independent approval.
# Oracle: Jira WW-29 ("Don't change the semantics of the inventory endpoint"), Product Specification section 5.1 (inventory and availability are different behaviours),
# and the BASELINE behaviour recorded in the specification as at origin/main 20e7711: no parameters, ignores any it is given, returns every vehicle in the caller's scope
# including inactive, retired and in-maintenance ones, closed to employees (FLEET_MANAGER and CLIENT_MANAGER only).
# Method: golden-master / characterization. The expected values are captured from main 20e7711 BEFORE the WW-29 change (pre-change run) and replayed after it;
# a difference is a failure unless the PO approves it in writing. The scenarios assert equality with the baseline, not a value derived from the new code.
@REQ_WW-29
Feature: The inventory list does not change when availability search is added (WW-29, FR-018)

  Background:
    Given the organization "Hospital da Ria" has hubs "Outpatient Clinic" and "Main Building"
    And the fleet "Hospital da Ria" holds the vehicles:
      | identifier | type          | state       | active | hub               |
      | EB-1       | ELECTRIC_BIKE | AVAILABLE   | yes    | Outpatient Clinic |
      | EB-2       | ELECTRIC_BIKE | AVAILABLE   | no     | Outpatient Clinic |
      | EB-3       | ELECTRIC_BIKE | MAINTENANCE | yes    | Outpatient Clinic |
      | EB-4       | ELECTRIC_BIKE | RETIRED     | yes    | Main Building     |
      | CB-1       | CARGO_BIKE    | IN_USE      | yes    | none              |
    And "EB-1" has a CONFIRMED booking from "2026-12-15T14:00:00Z" to "2026-12-15T15:00:00Z"

  @REQ_WW-29 @critical @TEST_TBD-new-split-of-WW-44-INVENTORY
  Scenario Outline: Search parameters do not filter the inventory
    Given I am signed in as <role>
    When I list the vehicles with the query "<query>"
    Then the response status is 200
    And the response body equals the baseline inventory response for the same caller

    Examples:
      | role                                  | query                                                               |
      | a fleet manager                       |                                                                     |
      | a fleet manager                       | hub=<Outpatient Clinic id>&type=ELECTRIC_BIKE                       |
      | a fleet manager                       | hub=<Outpatient Clinic id>&type=ELECTRIC_BIKE&start=2026-12-15T14:00:00Z&duration=60 |
      | a fleet manager                       | durationMinutes=500&start=nonsense                                  |
      | a client manager of "Hospital da Ria" |                                                                     |
      | a client manager of "Hospital da Ria" | hub=<Outpatient Clinic id>&type=ELECTRIC_BIKE&start=now&duration=60 |

  @REQ_WW-29 @critical @TEST_TBD-new-split-of-WW-44-INVENTORY
  Scenario: The inventory still lists inactive, retired, maintenance and in-use vehicles, with the same fields as the baseline
    Given I am signed in as a client manager of "Hospital da Ria"
    When I list the vehicles
    Then the listed vehicles are exactly "EB-1", "EB-2", "EB-3", "EB-4", "CB-1" in the baseline order
    And every listed vehicle has exactly the baseline set of fields, with no availability, battery-unknown, reason or alternatives field added

  @REQ_WW-29 @TEST_TBD-new-split-of-WW-44-INVENTORY
  Scenario: Roles are unchanged: an employee still cannot read the inventory
    Given I am signed in as the employee "Marta" of the department "Rehabilitation"
    When I list the vehicles
    Then the response status is 403

  @REQ_WW-29 @TEST_TBD-new-split-of-WW-44-INVENTORY
  Scenario Outline: Single-vehicle read and status codes are unchanged
    Given I am signed in as <role>
    When I read the vehicle "<target>"
    Then the response status is <status>
    And the response body equals the baseline response for that caller and vehicle

    Examples:
      | role                                  | target                  | status |
      | a fleet manager                       | EB-1                    | 200    |
      | a fleet manager                       | EB-2                    | 200    |
      | a client manager of "Hospital da Ria" | EB-4                    | 200    |
      | a client manager of "Camara de Vale Verde" | EB-1 of Hospital da Ria | 404 |
      | not signed in                         | EB-1                    | 401    |

  @REQ_WW-29 @isolation @TEST_TBD-new-split-of-WW-44-INVENTORY
  Scenario: The inventory of one organization still never includes another organization's vehicles
    Given the organization "Camara de Vale Verde" holds the vehicle "NV-1" of type "ELECTRIC_BIKE"
    And I am signed in as a client manager of "Hospital da Ria"
    When I list the vehicles
    Then the listed vehicles do not include "NV-1"

  @REQ_WW-29 @TEST_TBD-new-split-of-WW-44-INVENTORY
  Scenario: The existing inventory tests are not edited by this story
    Given the test files of the vehicle inventory on origin/main 20e7711
    When the WW-29 change is compared with origin/main
    Then no existing inventory test file or inventory assertion is modified or deleted, only added to
