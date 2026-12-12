# WW-105 (register hubs and their capacity). Copied from specs/WW-105-hubs/test-design/WW-105.feature, the independent
# test design of 2026-12-11, without changing any scenario, example or expected value. Implementation went ahead on the
# developer's authorization with the QA Manual §2.3 approval of spec.md and plan.md still pending (see the handoff);
# these scenarios do not stand in for that approval.
#
# Oracles come from the requirements, never from code:
#   - BR11 per hub: capacity 5 holding 5 refuses a 6th (Jira AC2), 4 accepts a 5th.
#   - BR23 aggregate: Product Specification §3.2.4 example, F = 60 allocated, A = 0.75 (approved parameter):
#     C = 80 silent, 79 / 70 / 60 warning HUB_MARGIN_LOW, 59 refused HUB_CAPACITY_BELOW_FLEET.
#   - HTTP codes: ADR 0016 + XD-14 (401 / 403 role / 404 unknown or other tenant / 409 state / 422 VALIDATION_FAILED).
# Fixtures: allocation (WW-13), trips (WW-87) and rule capacity (WW-23) have no product operation yet, so vehicles are
# allocated, set IN_USE / MAINTENANCE / RETIRED / inactive and rule capacities are written through the repository
# (test fixture), as in vehicle-registration.feature. Synthetic data only.
# Tags: @REQ_WW-105 on every scenario; @AC<n> = Jira acceptance criterion; @RULE_<id> = a decided rule without its own
# Jira AC; @TEST_pending until QA creates the per-criterion Xray Tests (replace before import: the Xray import refuses
# scenarios without a real key). @pending_po = official rule kept while a PO decision is pending (proposal in comment).
# @concurrency = the Gherkin view only; the deterministic proof is the integration test in concurrency-and-isolation.md.
@REQ_WW-105
Feature: Register hubs and their capacity (WW-105)
  As a fleet manager (operator)
  I want to register the hubs of each client organization with a physical capacity and place vehicles at them
  So that no hub ever holds more vehicles than it can and every organization always has room for its whole fleet

  Background:
    Given the client organizations "Client A" and "Client B" exist

  # ---------------------------------------------------------------------------------------------------------------
  # AC1 - register a hub; visible to its organization only (and to operator roles, ADR 0016)
  # ---------------------------------------------------------------------------------------------------------------

  @REQ_WW-105 @AC1 @TEST_pending
  Scenario: Operator registers a hub for a client organization and only that organization sees it
    Given I am signed in as a fleet manager
    When I register a hub for "Client A" named "North", location "North car park, Building 3", latitude 40.6303, longitude -8.6575 and physical capacity 25
    Then the response status is 201
    And the hub "North" belongs to "Client A" with physical capacity 25, no rule capacity, effective capacity 25 and current count 0
    And the response has no warnings
    And a client manager of "Client A" sees the hub "North" in the hub list
    And an employee of "Client A" sees the hub "North" in the hub list
    And a technician sees the hub "North" in the hub list
    And a client manager of "Client B" does not see the hub "North" in the hub list
    And an employee of "Client B" does not see the hub "North" in the hub list

  @REQ_WW-105 @AC1 @TEST_pending
  Scenario Outline: Boundary values of a valid hub are accepted
    Given I am signed in as a fleet manager
    When I register a hub for "Client A" named "<name>", location "Gate 1", latitude <latitude>, longitude <longitude> and physical capacity <capacity>
    Then the response status is 201
    And the hub "<name>" belongs to "Client A" with physical capacity <capacity>

    Examples:
      | name        | latitude   | longitude   | capacity   |
      | Minimum     | 0          | 0           | 1          |
      | South Pole  | -90        | -180        | 2          |
      | North Pole  | 90         | 180         | 3          |
      | Six places  | 40.630312  | -8.657512   | 6          |
      | Int maximum | 1          | 1           | 2147483647 |

  @REQ_WW-105 @AC1 @TEST_pending
  Scenario: The same hub name may exist in two organizations
    # FR-001 name uniqueness is per organization (Engineering recommendation).
    Given I am signed in as a fleet manager
    And "Client B" has a hub "Central" with physical capacity 10
    When I register a hub for "Client A" named "Central", location "Main entrance", latitude 40.63, longitude -8.65 and physical capacity 10
    Then the response status is 201
    And "Client A" has exactly 1 hub named "Central"
    And "Client B" has exactly 1 hub named "Central"

  # ---------------------------------------------------------------------------------------------------------------
  # AC2 - a hub never holds more vehicles than its (effective) capacity (BR11, FR-006, FR-015)
  # ---------------------------------------------------------------------------------------------------------------

  @REQ_WW-105 @AC2 @TEST_pending
  Scenario Outline: Placing a vehicle at a hub respects its capacity
    Given I am signed in as a fleet manager
    And "Client A" has a hub "North" with physical capacity 5
    And "Client A" has <parked> vehicles parked at "North"
    And the vehicle "WW-HUB-0100" is allocated to "Client A", AVAILABLE and at no hub
    When I place the vehicle "WW-HUB-0100" at the hub "North"
    Then the response status is <status>
    And the error code is "<code>"
    And the hub "North" holds <after> vehicles
    And the vehicle "WW-HUB-0100" is at <where>

    Examples:
      | parked | status | code     | after | where       |
      | 4      | 200    | (none)   | 5     | hub "North" |
      | 5      | 409    | HUB_FULL | 5     | no hub      |

  @REQ_WW-105 @AC2 @TEST_pending
  Scenario: A full hub refuses the sixth vehicle and still holds five (Jira AC2 verbatim)
    Given I am signed in as a fleet manager
    And "Client A" has a hub "North" with physical capacity 5
    And "Client A" has 5 vehicles parked at "North"
    And the vehicle "WW-HUB-0101" is allocated to "Client A", AVAILABLE and at no hub
    When I place the vehicle "WW-HUB-0101" at the hub "North"
    Then the response status is 409
    And the error code is "HUB_FULL"
    And the hub "North" holds 5 vehicles

  @REQ_WW-105 @AC2 @TEST_pending
  Scenario: The limit is the effective capacity when a client rule capacity is set
    # FR-005, FR-006, XD-03: effective = rule capacity when set. Rule capacity written by fixture (WW-23 not built yet).
    Given I am signed in as a fleet manager
    And "Client A" has a hub "North" with physical capacity 10 and rule capacity 5
    And "Client A" has 5 vehicles parked at "North"
    And the vehicle "WW-HUB-0102" is allocated to "Client A", AVAILABLE and at no hub
    When I place the vehicle "WW-HUB-0102" at the hub "North"
    Then the response status is 409
    And the error code is "HUB_FULL"
    And the hub "North" holds 5 vehicles

  @REQ_WW-105 @AC2 @TEST_pending
  Scenario: Occupancy counts every vehicle at the hub whatever its state, and no vehicle in a trip
    # FR-015, D-05, XD-13: occupancy = vehicles whose current hub is the hub; never filtered by state or active flag.
    Given I am signed in as a fleet manager
    And "Client A" has a hub "North" with physical capacity 5
    And "Client A" has vehicles parked at "North" in states "AVAILABLE, MAINTENANCE, RESERVED, RETIRED" of which 1 is inactive
    And the vehicle "WW-HUB-0103" is allocated to "Client A", IN_USE and at no hub
    And the vehicle "WW-HUB-0104" is allocated to "Client A", AVAILABLE and at no hub
    When I place the vehicle "WW-HUB-0104" at the hub "North"
    Then the response status is 200
    And the hub "North" holds 5 vehicles
    And the hub "North" reports current count 5 and effective capacity 5

  @REQ_WW-105 @RULE_PLACEMENT @TEST_pending
  Scenario Outline: Initial placement accepts only an allocated vehicle at the operator's location
    # FR-010, FR-016 (Reviewer decisions, XD-13); code per vehicle-current-hub.md §2 (VEHICLE_NOT_PLACEABLE).
    Given I am signed in as a fleet manager
    And "Client A" has a hub "North" with physical capacity 5
    And "Client A" has a hub "South" with physical capacity 5
    And the vehicle "WW-HUB-0110" is <vehicle situation>
    When I place the vehicle "WW-HUB-0110" at the hub "North"
    Then the response status is 409
    And the error code is "VEHICLE_NOT_PLACEABLE"
    And the hub "North" holds 0 vehicles
    And the vehicle "WW-HUB-0110" is still <where>

    Examples:
      | vehicle situation                             | where        |
      | unallocated and at no hub                     | at no hub    |
      | allocated to "Client B", AVAILABLE, no hub    | at no hub    |
      | allocated to "Client A", IN_USE, no hub       | at no hub    |
      | allocated to "Client A", parked at "South"    | at "South"   |

  @REQ_WW-105 @RULE_PLACEMENT @TEST_pending
  Scenario: Repeating a placement at the same hub changes nothing, even when the hub is now full
    Given I am signed in as a fleet manager
    And "Client A" has a hub "North" with physical capacity 5
    And "Client A" has 4 vehicles parked at "North"
    And the vehicle "WW-HUB-0111" is allocated to "Client A", AVAILABLE and at no hub
    And I place the vehicle "WW-HUB-0111" at the hub "North"
    When I place the vehicle "WW-HUB-0111" at the hub "North"
    Then the response status is 200
    And the hub "North" holds 5 vehicles
    And the vehicle "WW-HUB-0111" is at hub "North"

  @REQ_WW-105 @RULE_PLACEMENT @TEST_pending
  Scenario Outline: Placement with an unknown vehicle or hub is not found
    Given I am signed in as a fleet manager
    And "Client A" has a hub "North" with physical capacity 5
    And the vehicle "WW-HUB-0112" is allocated to "Client A", AVAILABLE and at no hub
    When I place the vehicle "<vehicle>" at the hub "<hub>"
    Then the response status is 404
    And the error code is "<code>"

    Examples:
      | vehicle         | hub             | code              |
      | WW-HUB-0112     | (random id)     | HUB_NOT_FOUND     |
      | (random id)     | North           | VEHICLE_NOT_FOUND |

  @REQ_WW-105 @RULE_TELEMETRY @TEST_pending
  Scenario: Telemetry reporting a hub never changes the current hub
    # FR-017 (Engineering recommendation, XD-13).
    Given "Client A" has a hub "North" with physical capacity 5
    And the vehicle "WW-HUB-0113" is allocated to "Client A", AVAILABLE and at no hub
    When the simulator reports the vehicle "WW-HUB-0113" at telemetry hub "hub-001"
    Then the vehicle "WW-HUB-0113" is at no hub
    And the hub "North" holds 0 vehicles

  # ---------------------------------------------------------------------------------------------------------------
  # AC3 - BR23: the organization's hubs always hold its whole fleet, warning under the 0.75 margin
  # ---------------------------------------------------------------------------------------------------------------

  @REQ_WW-105 @AC3 @TEST_pending
  Scenario Outline: Physical capacity change against 60 allocated vehicles (Product Specification §3.2.4)
    # Start: "North" 40 + "South" 50 = 90 places, 60 allocated, none parked (BR11 does not interfere).
    Given I am signed in as a fleet manager
    And "Client A" has a hub "North" with physical capacity 40
    And "Client A" has a hub "South" with physical capacity 50
    And "Client A" has 60 allocated vehicles at no hub
    When I change the physical capacity of the hub "South" to <new capacity>
    Then the response status is <status>
    And the response warnings are "<warnings>"
    And the error code is "<code>"
    And the hub "South" has physical capacity <stored>
    And the sum of effective capacities of "Client A" is <sum after>

    Examples:
      | new capacity | sum | status | warnings       | code                     | stored | sum after |
      | 40           | 80  | 200    | (none)         | (none)                   | 40     | 80        |
      | 39           | 79  | 200    | HUB_MARGIN_LOW | (none)                   | 39     | 79        |
      | 30           | 70  | 200    | HUB_MARGIN_LOW | (none)                   | 30     | 70        |
      | 20           | 60  | 200    | HUB_MARGIN_LOW | (none)                   | 20     | 60        |
      | 19           | 59  | 409    | (none)         | HUB_CAPACITY_BELOW_FLEET | 50     | 90        |

  @REQ_WW-105 @AC3 @TEST_pending
  Scenario Outline: Hub registration against 60 allocated vehicles
    Given I am signed in as a fleet manager
    And "Client A" has a hub "North" with physical capacity 40
    And "Client A" has 60 allocated vehicles at no hub
    When I register a hub for "Client A" named "South", location "South gate", latitude 40.62, longitude -8.66 and physical capacity <capacity>
    Then the response status is <status>
    And the response warnings are "<warnings>"
    And the error code is "<code>"
    And "Client A" has <hubs> hubs

    Examples:
      | capacity | sum | status | warnings       | code                     | hubs |
      | 40       | 80  | 201    | (none)         | (none)                   | 2    |
      | 39       | 79  | 201    | HUB_MARGIN_LOW | (none)                   | 2    |
      | 30       | 70  | 201    | HUB_MARGIN_LOW | (none)                   | 2    |
      | 20       | 60  | 201    | HUB_MARGIN_LOW | (none)                   | 2    |
      | 19       | 59  | 409    | (none)         | HUB_CAPACITY_BELOW_FLEET | 1    |

  @REQ_WW-105 @AC3 @TEST_pending
  Scenario: The margin warning reports the numbers it was computed from
    Given I am signed in as a fleet manager
    And "Client A" has a hub "North" with physical capacity 40
    And "Client A" has a hub "South" with physical capacity 50
    And "Client A" has 60 allocated vehicles at no hub
    When I change the physical capacity of the hub "South" to 30
    Then the response status is 200
    And the warning "HUB_MARGIN_LOW" reports 70 effective places for 60 allocated vehicles

  @REQ_WW-105 @AC3 @TEST_pending
  Scenario: Every allocated vehicle counts, whatever its state or active flag
    # XD-02 (official BR23 "allocated"): 60 = 50 AVAILABLE + 3 MAINTENANCE + 2 IN_USE + 2 RESERVED + 1 RETIRED + 2 inactive AVAILABLE.
    Given I am signed in as a fleet manager
    And "Client A" has a hub "North" with physical capacity 40
    And "Client A" has a hub "South" with physical capacity 50
    And "Client A" has allocated vehicles at no hub: 50 AVAILABLE, 3 MAINTENANCE, 2 IN_USE, 2 RESERVED, 1 RETIRED, 2 inactive AVAILABLE
    When I change the physical capacity of the hub "South" to 19
    Then the response status is 409
    And the error code is "HUB_CAPACITY_BELOW_FLEET"
    And the hub "South" has physical capacity 50

  @REQ_WW-105 @AC3 @TEST_pending
  Scenario: An organization without vehicles registers a hub with no warning
    Given I am signed in as a fleet manager
    And "Client A" has 0 allocated vehicles
    When I register a hub for "Client A" named "North", location "Gate 2", latitude 40.63, longitude -8.65 and physical capacity 1
    Then the response status is 201
    And the response has no warnings

  @REQ_WW-105 @AC3 @TEST_pending
  Scenario Outline: A capacity decrease never goes below the vehicles parked at the hub
    # FR-007, BR11, XD-03. "South" 40 keeps BR23 out of the way (C stays >= 55 >= F = 15).
    Given I am signed in as a fleet manager
    And "Client A" has a hub "North" with physical capacity 20
    And "Client A" has a hub "South" with physical capacity 40
    And "Client A" has 15 vehicles parked at "North"
    When I change the physical capacity of the hub "North" to <new capacity>
    Then the response status is <status>
    And the error code is "<code>"
    And the hub "North" has physical capacity <stored>

    Examples:
      | new capacity | status | code                         | stored |
      | 15           | 200    | (none)                       | 15     |
      | 14           | 409    | HUB_CAPACITY_BELOW_OCCUPANCY | 20     |
      | 10           | 409    | HUB_CAPACITY_BELOW_OCCUPANCY | 20     |

  @REQ_WW-105 @AC3 @TEST_pending
  Scenario Outline: Physical capacity never goes below an explicit client rule capacity, and never edits it
    # FR-007a (Reviewer decision, XD-03). Rule capacity written by fixture.
    Given I am signed in as a fleet manager
    And "Client A" has a hub "North" with physical capacity 20 and rule capacity 15
    And "Client A" has 0 allocated vehicles
    When I change the physical capacity of the hub "North" to <new physical>
    Then the response status is <status>
    And the error code is "<code>"
    And the hub "North" has physical capacity <stored physical>, rule capacity 15 and effective capacity 15

    Examples:
      | new physical | status | code                    | stored physical |
      | 15           | 200    | (none)                  | 15              |
      | 14           | 409    | HUB_CAPACITY_BELOW_RULE | 20              |
      | 25           | 200    | (none)                  | 25              |

  @REQ_WW-105 @AC3 @TEST_pending
  Scenario: A capacity change with a stale version is refused and the other change is kept
    Given I am signed in as a fleet manager
    And "Client A" has a hub "North" with physical capacity 20
    And I change the physical capacity of the hub "North" to 22
    When I change the physical capacity of the hub "North" to 30 with version 0
    Then the response status is 409
    And the error code is "HUB_VERSION_CONFLICT"
    And the hub "North" has physical capacity 22

  @REQ_WW-105 @AC3 @pending_po @TEST_pending
  Scenario: An organization already below BR23 cannot register a hub that still leaves it below (literal BR23)
    # XD-04, Pending PO approval. Official rule applied literally: any registration leaving C < F is refused.
    # Proposal A (story author): while C < F allow registrations and increases (this registration would be 201).
    # Proposal B (recommended): no exception; register the hubs together or in the seed step. Note: hubs-rest-api.md has
    # no batch registration endpoint, so option B is only reachable through the seed today (README finding F-04).
    Given I am signed in as a fleet manager
    And "Client A" has no hubs and 48 allocated vehicles at no hub
    When I register a hub for "Client A" named "Ward 1", location "Ward 1 entrance", latitude 40.63, longitude -8.65 and physical capacity 30
    Then the response status is 409
    And the error code is "HUB_CAPACITY_BELOW_FLEET"
    And "Client A" has 0 hubs

  @REQ_WW-105 @AC3 @TEST_pending
  Scenario: An organization already below BR23 may register one hub that covers its fleet
    # Same under XD-04 options A and B: C = 48 >= F = 48; 0.75 x 48 = 36 < 48, so the warning is returned.
    Given I am signed in as a fleet manager
    And "Client A" has no hubs and 48 allocated vehicles at no hub
    When I register a hub for "Client A" named "Ward 1", location "Ward 1 entrance", latitude 40.63, longitude -8.65 and physical capacity 48
    Then the response status is 201
    And the response warnings are "HUB_MARGIN_LOW"

  @REQ_WW-105 @AC2 @pending_po @TEST_pending
  Scenario: No exceptional capacity: a hub at its effective capacity refuses another vehicle while physical space exists
    # XD-05, Pending PO approval. Official model (BR11 hard limit, ADR 0011): only physical and effective capacity.
    # Proposal: an "exceptional" tier (e.g. normal 12, exceptional 17, physical 20) usable only by returns (WW-88).
    # Initial placement is not a return, so even under the proposal this outcome would hold; the return case is WW-88's.
    Given I am signed in as a fleet manager
    And "Client A" has a hub "North" with physical capacity 20 and rule capacity 12
    And "Client A" has 12 vehicles parked at "North"
    And the vehicle "WW-HUB-0120" is allocated to "Client A", AVAILABLE and at no hub
    When I place the vehicle "WW-HUB-0120" at the hub "North"
    Then the response status is 409
    And the error code is "HUB_FULL"
    And the hub "North" holds 12 vehicles

  # ---------------------------------------------------------------------------------------------------------------
  # AC4 - invalid input reports each invalid field and stores nothing
  # ---------------------------------------------------------------------------------------------------------------

  @REQ_WW-105 @AC4 @TEST_pending
  Scenario Outline: Invalid hub registrations fail with field errors and store nothing
    Given I am signed in as a fleet manager
    When I register a hub with organization "<organization>", name "<name>", location "<location>", latitude "<latitude>", longitude "<longitude>" and physical capacity "<capacity>"
    Then the response status is 422
    And the error code is "VALIDATION_FAILED"
    And the error lists field "<field>"
    And no hub was stored

    Examples:
      | organization          | name        | location  | latitude   | longitude   | capacity   | field            |
      | Client A              |             | Gate 1    | 40.63      | -8.65       | 10         | name             |
      | Client A              | (spaces)    | Gate 1    | 40.63      | -8.65       | 10         | name             |
      | Client A              | (121 chars) | Gate 1    | 40.63      | -8.65       | 10         | name             |
      | Client A              | North       |           | 40.63      | -8.65       | 10         | location         |
      | Client A              | North       | (201 ch.) | 40.63      | -8.65       | 10         | location         |
      | Client A              | North       | Gate 1    | 40.63      | -8.65       | 0          | physicalCapacity |
      | Client A              | North       | Gate 1    | 40.63      | -8.65       | -1         | physicalCapacity |
      | Client A              | North       | Gate 1    | 40.63      | -8.65       | 2147483648 | physicalCapacity |
      | Client A              | North       | Gate 1    | 40.63      | -8.65       | 1.5        | physicalCapacity |
      | Client A              | North       | Gate 1    | 40.63      | -8.65       | (missing)  | physicalCapacity |
      | Client A              | North       | Gate 1    | 90.000001  | -8.65       | 10         | latitude         |
      | Client A              | North       | Gate 1    | -90.000001 | -8.65       | 10         | latitude         |
      | Client A              | North       | Gate 1    | (missing)  | -8.65       | 10         | latitude         |
      | Client A              | North       | Gate 1    | 40.63      | 180.000001  | 10         | longitude        |
      | Client A              | North       | Gate 1    | 40.63      | -180.000001 | 10         | longitude        |
      | Client A              | North       | Gate 1    | 40.63      | (missing)   | 10         | longitude        |
      | (operator Work Wheels)| North       | Gate 1    | 40.63      | -8.65       | 10         | organizationId   |
      | (missing)             | North       | Gate 1    | 40.63      | -8.65       | 10         | organizationId   |

  @REQ_WW-105 @AC4 @TEST_pending
  Scenario: Several invalid fields are all reported at once
    Given I am signed in as a fleet manager
    When I register a hub with organization "Client A", name "", location "Gate 1", latitude "91", longitude "-8.65" and physical capacity "0"
    Then the response status is 422
    And the error code is "VALIDATION_FAILED"
    And the error lists fields "name, latitude, physicalCapacity"
    And no hub was stored

  @REQ_WW-105 @AC4 @pending_po @TEST_pending
  Scenario: An unknown organization in the registration body is a field error (Jira AC4)
    # Official: Jira AC4 lists "an unknown organization" among invalid input reported with field errors -> 422.
    # Proposal (WW-153 story-level item, recommended Accept): report it as 404 ORGANIZATION_NOT_FOUND like every other
    # unknown id (XD-14). If accepted, this scenario changes to 404 and moves to AC5-style "not found" checks.
    Given I am signed in as a fleet manager
    When I register a hub with organization "(random id)", name "North", location "Gate 1", latitude "40.63", longitude "-8.65" and physical capacity "10"
    Then the response status is 422
    And the error code is "VALIDATION_FAILED"
    And the error lists field "organizationId"
    And no hub was stored

  @REQ_WW-105 @AC4 @TEST_pending
  Scenario Outline: A duplicate name in the same organization, also by case or whitespace, is refused
    # 409 HUB_NAME_TAKEN, not 422: it depends on existing data (XD-14).
    Given I am signed in as a fleet manager
    And "Client A" has a hub "North Gate" with physical capacity 10
    When I register a hub for "Client A" named "<duplicate>", location "Elsewhere", latitude 40.62, longitude -8.66 and physical capacity 5
    Then the response status is 409
    And the error code is "HUB_NAME_TAKEN"
    And "Client A" has exactly 1 hub named "North Gate" with physical capacity 10

    Examples:
      | duplicate        |
      | North Gate       |
      | north gate       |
      | "  North Gate  " |

  @REQ_WW-105 @AC4 @TEST_pending
  Scenario Outline: Invalid capacity changes fail with field errors and change nothing
    Given I am signed in as a fleet manager
    And "Client A" has a hub "North" with physical capacity 20
    When I send a capacity change for the hub "North" with physical capacity "<capacity>" and version "<version>"
    Then the response status is 422
    And the error code is "VALIDATION_FAILED"
    And the error lists field "<field>"
    And the hub "North" has physical capacity 20

    Examples:
      | capacity   | version   | field            |
      | 0          | current   | physicalCapacity |
      | -5         | current   | physicalCapacity |
      | 2147483648 | current   | physicalCapacity |
      | (missing)  | current   | physicalCapacity |
      | 25         | (missing) | version          |

  # ---------------------------------------------------------------------------------------------------------------
  # AC5 - hubs are tenant-isolated: other organizations get "not found" and no data, even by id
  # ---------------------------------------------------------------------------------------------------------------

  @REQ_WW-105 @AC5 @TEST_pending
  Scenario Outline: A user of another organization reading a hub by id gets the same not found as for a random id
    Given "Client A" has a hub "North" with physical capacity 10
    And I am signed in as <role> of "Client B"
    When I read the hub "North" by its id
    Then the response status is 404
    And the error code is "HUB_NOT_FOUND"
    And the response does not mention "North"
    And the response equals, apart from "instance", the response for reading a random hub id
    And the response equals, apart from "instance", the response for reading the hub id "not-a-uuid"

    Examples:
      | role             |
      | a client manager |
      | an employee      |

  @REQ_WW-105 @AC5 @TEST_pending
  Scenario Outline: A user of another organization never sees the hub in a list, also when filtering by its organization
    Given "Client A" has a hub "North" with physical capacity 10
    And "Client B" has a hub "Harbour" with physical capacity 8
    And I am signed in as <role> of "Client B"
    When I list hubs <filter>
    Then the response status is 200
    And the response does not mention "North"
    And every listed hub belongs to "Client B"

    Examples:
      | role             | filter                                   |
      | a client manager | without a filter                         |
      | a client manager | with organizationId of "Client A"        |
      | an employee      | without a filter                         |
      | an employee      | with organizationId of "Client A"        |

  @REQ_WW-105 @AC5 @TEST_pending
  Scenario Outline: A user of another organization cannot change a hub or place a vehicle at it, and learns nothing
    # AC5 says "reported as not found (404)". The authorization matrix (hubs-rest-api.md) refuses these operations to
    # every client role with 403 before any lookup (XD-14), so over HTTP the observable outcome is 403 with a body that
    # does not depend on whether the id exists. The 404 path is proven at contract level under a "Client B" scope
    # (concurrency-and-isolation.md, I-3). README finding F-01 asks QA/PO to align the AC text.
    Given "Client A" has a hub "North" with physical capacity 10
    And I am signed in as <role> of "Client B"
    When I <operation> the hub "North"
    Then the response status is 403
    And the response does not mention "North"
    And the response equals, apart from "instance", the response for the same operation on a random hub id
    And the hub "North" has physical capacity 10 and holds 0 vehicles

    Examples:
      | role             | operation                                       |
      | a client manager | change to physical capacity 20                  |
      | a client manager | place the vehicle "WW-HUB-0130" of "Client B" at |
      | an employee      | change to physical capacity 20                  |
      | an employee      | place the vehicle "WW-HUB-0130" of "Client B" at |

  @REQ_WW-105 @RULE_AUTHZ @TEST_pending
  Scenario Outline: Only the fleet manager registers hubs, changes physical capacity and places vehicles
    # Authorization matrix (Reviewer decision D-WW105-17); ADMIN has no business permission (XD-15).
    Given "Client A" has a hub "North" with physical capacity 10
    And the vehicle "WW-HUB-0140" is allocated to "Client A", AVAILABLE and at no hub
    And I am signed in as <role>
    When I <operation>
    Then the response status is <status>
    And "Client A" still has exactly the hub "North" with physical capacity 10 and 0 vehicles

    Examples:
      | role                          | operation                                                   | status |
      | an operator technician                  | register a hub "South" for "Client A" with capacity 5       | 403    |
      | an operator technician                  | change the physical capacity of the hub "North" to 20       | 403    |
      | an operator technician                  | place the vehicle "WW-HUB-0140" at the hub "North"          | 403    |
      | a client manager of "Client A"| register a hub "South" for "Client A" with capacity 5       | 403    |
      | a client manager of "Client A"| change the physical capacity of the hub "North" to 20       | 403    |
      | an employee of "Client A"     | place the vehicle "WW-HUB-0140" at the hub "North"          | 403    |
      | a platform admin only         | register a hub "South" for "Client A" with capacity 5       | 403    |
      | a platform admin only         | read the hub "North" by its id                              | 403    |
      | a platform admin only         | list hubs without a filter                                  | 403    |
      | an anonymous caller           | list hubs without a filter                                  | 401    |

  # ---------------------------------------------------------------------------------------------------------------
  # AC6 - two placements on the last free place: exactly one succeeds
  # ---------------------------------------------------------------------------------------------------------------

  @REQ_WW-105 @AC6 @concurrency @TEST_pending
  Scenario: Two placements on the last free place at the same time
    # Gherkin view of the criterion. The proof is VehiclePlacementConcurrencyIT (C-1: 50 runs of 2 + 1 run of 20, latch
    # start, persisted count asserted), linked to the same Xray Test through the JUnit mapping.
    Given "Client A" has a hub "North" with physical capacity 5
    And "Client A" has 4 vehicles parked at "North"
    And the vehicles "WW-HUB-0150" and "WW-HUB-0151" are allocated to "Client A", AVAILABLE and at no hub
    When two fleet managers place "WW-HUB-0150" and "WW-HUB-0151" at the hub "North" at the same time
    Then exactly one placement succeeds with status 200
    And the other is refused with status 409 and code "HUB_FULL"
    And the hub "North" holds 5 vehicles
