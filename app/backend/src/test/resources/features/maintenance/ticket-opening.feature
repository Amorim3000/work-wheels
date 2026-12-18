@REQ_WW-116
Feature: Open and assign maintenance tickets (US24)
  As a fleet operator
  I want to open maintenance tickets with a priority and an SLA deadline and assign them to a technician
  So that a blocking problem takes the vehicle out of service until it is fixed

  # Contract: REST resources /api/v1/tickets and /api/v1/technicians (specs/WW-116-maintenance-tickets/spec.md). SLA hours are
  # the approved defaults of BR16 (P1 4 h, P2 24 h, P3 72 h); fault categories are those of the telemetry catalogue. Every
  # scenario carries the @TEST_<key> of the atomic Xray Test of its criterion: AT-US24-AC1 to AC6 are WW-139 to WW-144 (the
  # Xray import refuses untagged scenarios). An IN_USE vehicle is put in place by writing the row through the
  # repository because trips do not exist yet. Synthetic data only.

  Background:
    Given I am signed in as a fleet manager

  @TEST_WW-139 @AC1
  Scenario Outline: A new ticket starts Open with the SLA deadline of its priority
    Given a registered vehicle with identifier "<vehicle>", type "ELECTRIC_BIKE" and attributes "model=Test-E1"
    When I open a "REPAIR" ticket with priority "<priority>", fault category "COSMETIC_BODY" and blocking "false" for vehicle "<vehicle>"
    Then the response status is 201
    And the ticket status is "OPEN"
    And the ticket priority is "<priority>"
    And the ticket deadline is <hours> hours after its creation

    Examples:
      | vehicle      | priority | hours |
      | WW-TKT-0001  | P1       | 4     |
      | WW-TKT-0002  | P2       | 24    |
      | WW-TKT-0003  | P3       | 72    |

  @TEST_WW-139 @AC1
  Scenario: A ticket with an invalid kind and priority is refused and nothing is stored
    Given a registered vehicle with identifier "WW-TKT-0004", type "ELECTRIC_BIKE" and attributes "model=Test-E1"
    When I open a "FIX" ticket with priority "P9", fault category "BRAKES" and blocking "true" for vehicle "WW-TKT-0004"
    Then the response status is 422
    And the error code is "VALIDATION_FAILED"
    And the error lists field "kind"
    And the error lists field "priority"
    And vehicle "WW-TKT-0004" has 0 tickets

  @TEST_WW-140 @AC2
  Scenario: A blocking ticket puts the vehicle in maintenance
    Given a registered vehicle with identifier "WW-TKT-0005", type "ELECTRIC_BIKE" and attributes "model=Test-E1"
    When I open a "REPAIR" ticket with priority "P1", fault category "BRAKES" and blocking "true" for vehicle "WW-TKT-0005"
    Then the response status is 201
    And the vehicle "WW-TKT-0005" has state "MAINTENANCE"

  @TEST_WW-140 @AC2
  Scenario: A cosmetic ticket leaves the vehicle available
    Given a registered vehicle with identifier "WW-TKT-0006", type "ELECTRIC_BIKE" and attributes "model=Test-E1"
    When I open a "REPAIR" ticket with priority "P3", fault category "COSMETIC_BODY" and blocking "false" for vehicle "WW-TKT-0006"
    Then the response status is 201
    And the vehicle "WW-TKT-0006" has state "AVAILABLE"

  @TEST_WW-140 @AC2 @D2
  Scenario: A blocking ticket on a vehicle in use does not interrupt the trip
    Given a vehicle "WW-TKT-0007" in state "IN_USE"
    When I open a "REPAIR" ticket with priority "P1", fault category "BRAKES" and blocking "true" for vehicle "WW-TKT-0007"
    Then the response status is 201
    And the vehicle "WW-TKT-0007" has state "IN_USE"
    And vehicle "WW-TKT-0007" has 1 tickets

  @TEST_WW-140 @AC2 @D4
  Scenario: A ticket for a retired vehicle is refused
    Given a vehicle "WW-TKT-0008" in state "RETIRED"
    When I open a "REPAIR" ticket with priority "P1", fault category "BRAKES" and blocking "true" for vehicle "WW-TKT-0008"
    Then the response status is 409
    And the error code is "VEHICLE_RETIRED"
    And vehicle "WW-TKT-0008" has 0 tickets

  @TEST_WW-141 @AC3
  Scenario: Assigning an open ticket to a technician makes it Assigned
    Given a registered vehicle with identifier "WW-TKT-0009", type "ELECTRIC_BIKE" and attributes "model=Test-E1"
    And an open ticket with priority "P1", fault category "BRAKES" and blocking "true" for vehicle "WW-TKT-0009"
    When I assign the ticket to technician "carlos.mendes"
    Then the response status is 200
    And the ticket status is "ASSIGNED"
    And the ticket is assigned to "carlos.mendes"

  @TEST_WW-141 @AC3
  Scenario: A person who is not a technician cannot be assigned and the ticket stays Open
    Given a registered vehicle with identifier "WW-TKT-0010", type "ELECTRIC_BIKE" and attributes "model=Test-E1"
    And an open ticket with priority "P1", fault category "BRAKES" and blocking "true" for vehicle "WW-TKT-0010"
    When I assign the ticket to technician "marta.oliveira"
    Then the response status is 422
    And the error code is "NOT_A_TECHNICIAN"
    And the stored ticket status is "OPEN"

  @TEST_WW-142 @AC4
  Scenario: A second request for the same vehicle and fault category returns the existing ticket
    Given a registered vehicle with identifier "WW-TKT-0011", type "ELECTRIC_BIKE" and attributes "model=Test-E1"
    And an open ticket with priority "P1", fault category "BRAKES" and blocking "true" for vehicle "WW-TKT-0011"
    When I open a "REPAIR" ticket with priority "P3", fault category "BRAKES" and blocking "false" for vehicle "WW-TKT-0011"
    Then the response status is 200
    And the response is the ticket opened first
    And vehicle "WW-TKT-0011" has 1 tickets

  @TEST_WW-142 @AC4
  Scenario: A repeated request that is more urgent and blocking raises the existing ticket instead of creating another
    Given a registered vehicle with identifier "WW-TKT-0021", type "ELECTRIC_BIKE" and attributes "model=Test-E1"
    And an open ticket with priority "P3", fault category "BRAKES" and blocking "false" for vehicle "WW-TKT-0021"
    When I open a "REPAIR" ticket with priority "P1", fault category "BRAKES" and blocking "true" for vehicle "WW-TKT-0021"
    Then the response status is 200
    And the response is the ticket opened first
    And the ticket priority is "P1"
    And the ticket deadline is within 4 hours from now
    And the stored vehicle "WW-TKT-0021" has state "MAINTENANCE"
    And vehicle "WW-TKT-0021" has 1 tickets

  @TEST_WW-142 @AC4
  Scenario: A different fault category on the same vehicle is a separate ticket
    Given a registered vehicle with identifier "WW-TKT-0012", type "ELECTRIC_BIKE" and attributes "model=Test-E1"
    And an open ticket with priority "P1", fault category "BRAKES" and blocking "true" for vehicle "WW-TKT-0012"
    When I open a "REPAIR" ticket with priority "P2", fault category "MOTOR" and blocking "true" for vehicle "WW-TKT-0012"
    Then the response status is 201
    And vehicle "WW-TKT-0012" has 2 tickets

  @TEST_WW-143 @AC5
  Scenario: The operator list shows priority, deadline and time left
    Given a registered vehicle with identifier "WW-TKT-0013", type "ELECTRIC_BIKE" and attributes "model=Test-E1"
    And an open ticket with priority "P1", fault category "BRAKES" and blocking "true" for vehicle "WW-TKT-0013"
    When I list the tickets
    Then the response status is 200
    And the list shows my ticket with priority "P1", a deadline and a time left of at most 4 hours
    And my ticket is not flagged as near its deadline

  @TEST_WW-144 @AC6
  Scenario Outline: Employees and technicians cannot open tickets
    Given a registered vehicle with identifier "<vehicle>", type "ELECTRIC_BIKE" and attributes "model=Test-E1"
    And I am signed in as <persona>
    When I open a "REPAIR" ticket with priority "P1", fault category "BRAKES" and blocking "true" for vehicle "<vehicle>"
    Then the response status is 403
    And vehicle "<vehicle>" has 0 tickets
    And the stored vehicle "<vehicle>" has state "AVAILABLE"

    Examples:
      | vehicle      | persona       |
      | WW-TKT-0014  | an employee   |
      | WW-TKT-0015  | an operator technician  |

  @TEST_WW-144 @AC6
  Scenario Outline: Employees and technicians cannot assign tickets
    Given a registered vehicle with identifier "<vehicle>", type "ELECTRIC_BIKE" and attributes "model=Test-E1"
    And an open ticket with priority "P1", fault category "BRAKES" and blocking "true" for vehicle "<vehicle>"
    And I am signed in as <persona>
    When I assign the ticket to technician "carlos.mendes"
    Then the response status is 403
    And the stored ticket status is "OPEN"

    Examples:
      | vehicle      | persona       |
      | WW-TKT-0016  | an employee   |
      | WW-TKT-0017  | an operator technician  |
