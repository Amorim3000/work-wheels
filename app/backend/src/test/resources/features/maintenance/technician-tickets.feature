@REQ_WW-34
Feature: Technician ticket list (US14)
  As a field technician
  I want to see only the tickets assigned to me, most urgent first, with the vehicle, its hub, its fault and its battery
  So that I can plan my visits and fix things on the first trip

  # Contract: REST resources /api/v1/technician/tickets (specs/WW-34-technician-tickets/spec.md). The Xray Tests of the
  # criteria are AT-US14-AC1 to AC5 = WW-146 to WW-150 (the umbrella Test WW-49 stays linked to the story); every scenario carries
  # the @TEST_ key of the Test of its criterion (the Xray import refuses untagged scenarios). The location of a
  # vehicle is the hub of its latest telemetry (decision W34-D1), flagged stale when the reading is old (W34-D7). The @ACn tags
  # follow the five criteria of the Jira issue, not the AC numbers of US14. Another technician's ticket is a 404, the same answer as an
  # unknown id (W34-D2). Fixed identifiers are unique to this file. Synthetic data only.

  Background:
    Given I am signed in as a fleet manager

  @TEST_WW-146 @AC1
  Scenario: A technician sees only the tickets assigned to them
    Given a registered vehicle with identifier "WW-TECH-0001", type "ELECTRIC_BIKE" and attributes "model=Test-E1"
    And a registered vehicle with identifier "WW-TECH-0002", type "ELECTRIC_BIKE" and attributes "model=Test-E1"
    And a registered vehicle with identifier "WW-TECH-0003", type "ELECTRIC_BIKE" and attributes "model=Test-E1"
    And a ticket with priority "P2" and fault category "BRAKES" for vehicle "WW-TECH-0001" assigned to technician "carlos.mendes"
    And a ticket with priority "P1" and fault category "MOTOR" for vehicle "WW-TECH-0002" assigned to technician "bruno.sousa"
    And a ticket with priority "P1" and fault category "BATTERY" for vehicle "WW-TECH-0003" that is not assigned
    When I am signed in as technician "carlos.mendes" and list my tickets
    Then the response status is 200
    And my list contains the ticket of vehicle "WW-TECH-0001"
    And my list does not contain the ticket of vehicle "WW-TECH-0002"
    And my list does not contain the ticket of vehicle "WW-TECH-0003"

  @TEST_WW-147 @AC2
  Scenario: Tickets are ordered by priority and then by deadline
    Given a registered vehicle with identifier "WW-TECH-0011", type "ELECTRIC_BIKE" and attributes "model=Test-E1"
    And a registered vehicle with identifier "WW-TECH-0012", type "ELECTRIC_BIKE" and attributes "model=Test-E1"
    And a registered vehicle with identifier "WW-TECH-0013", type "ELECTRIC_BIKE" and attributes "model=Test-E1"
    And a registered vehicle with identifier "WW-TECH-0014", type "ELECTRIC_BIKE" and attributes "model=Test-E1"
    And a ticket with priority "P3" and fault category "COSMETIC_BODY" for vehicle "WW-TECH-0011" assigned to technician "bruno.sousa"
    And a ticket with priority "P2" and fault category "MOTOR" for vehicle "WW-TECH-0012" assigned to technician "bruno.sousa"
    And a ticket with priority "P1" and fault category "BRAKES" for vehicle "WW-TECH-0013" assigned to technician "bruno.sousa"
    And a ticket with priority "P1" and fault category "BATTERY" for vehicle "WW-TECH-0014" assigned to technician "bruno.sousa"
    When I am signed in as technician "bruno.sousa" and list my tickets
    Then my tickets appear in this order of vehicles: "WW-TECH-0013", "WW-TECH-0014", "WW-TECH-0012", "WW-TECH-0011"
    And the same order is returned by a second request

  @TEST_WW-148 @AC3
  Scenario: Each ticket carries the hub of its vehicle so the list can be grouped by hub
    Given a registered vehicle with identifier "WW-TECH-0021", type "ELECTRIC_BIKE" and attributes "model=Test-E1"
    And a registered vehicle with identifier "WW-TECH-0022", type "ELECTRIC_BIKE" and attributes "model=Test-E1"
    And a registered vehicle with identifier "WW-TECH-0023", type "ELECTRIC_BIKE" and attributes "model=Test-E1"
    And vehicle "WW-TECH-0021" reported battery 70 percent at hub "HUB-AVEIRO" 5 seconds ago
    And vehicle "WW-TECH-0022" reported battery 40 percent at hub "HUB-PORTO" 5 seconds ago
    And a ticket with priority "P1" and fault category "BRAKES" for vehicle "WW-TECH-0021" assigned to technician "carlos.mendes"
    And a ticket with priority "P2" and fault category "MOTOR" for vehicle "WW-TECH-0022" assigned to technician "carlos.mendes"
    And a ticket with priority "P3" and fault category "COSMETIC_BODY" for vehicle "WW-TECH-0023" assigned to technician "carlos.mendes"
    When I am signed in as technician "carlos.mendes" and list my tickets
    Then the ticket of vehicle "WW-TECH-0021" is at hub "HUB-AVEIRO"
    And the ticket of vehicle "WW-TECH-0022" is at hub "HUB-PORTO"
    And the ticket of vehicle "WW-TECH-0023" has an unknown hub

  @TEST_WW-148 @AC3
  Scenario: The hub of a stale reading is flagged as last seen, never shown as the current location
    Given a registered vehicle with identifier "WW-TECH-0024", type "ELECTRIC_BIKE" and attributes "model=Test-E1"
    And vehicle "WW-TECH-0024" reported battery 70 percent at hub "HUB-PORTO" 900 seconds ago
    And a ticket with priority "P2" and fault category "MOTOR" for vehicle "WW-TECH-0024" assigned to technician "carlos.mendes"
    When I am signed in as technician "carlos.mendes" and list my tickets
    Then the ticket of vehicle "WW-TECH-0024" is flagged as last seen at hub "HUB-PORTO" at least 900 seconds ago

  @TEST_WW-149 @AC4
  Scenario: The ticket detail shows vehicle, hub, fault, battery with its freshness, priority and deadline
    Given a registered vehicle with identifier "WW-TECH-0031", type "ELECTRIC_BIKE" and attributes "model=Test-E1"
    And vehicle "WW-TECH-0031" reported battery 58 percent at hub "HUB-AVEIRO" 5 seconds ago with fault codes "E10"
    And a ticket with priority "P1" and fault category "BRAKES" for vehicle "WW-TECH-0031" assigned to technician "bruno.sousa"
    When I am signed in as technician "bruno.sousa" and open the ticket of vehicle "WW-TECH-0031"
    Then the response status is 200
    And the detail shows vehicle "WW-TECH-0031" at hub "HUB-AVEIRO" with fault category "BRAKES" and priority "P1"
    And the detail lists fault code "E10" in category "BRAKES" as blocking
    And the detail shows battery 58 percent that is not stale with the time of the reading
    And the detail shows a deadline and a positive time left

  @TEST_WW-149 @AC4
  Scenario: A battery reading older than the staleness limit is flagged stale and never shown as fresh
    Given a registered vehicle with identifier "WW-TECH-0032", type "ELECTRIC_BIKE" and attributes "model=Test-E1"
    And vehicle "WW-TECH-0032" reported battery 33 percent at hub "HUB-AVEIRO" 900 seconds ago
    And a ticket with priority "P2" and fault category "MOTOR" for vehicle "WW-TECH-0032" assigned to technician "bruno.sousa"
    When I am signed in as technician "bruno.sousa" and open the ticket of vehicle "WW-TECH-0032"
    Then the detail shows battery 33 percent that is stale with an age of at least 900 seconds

  @TEST_WW-149 @AC4
  Scenario: A vehicle that never reported has an unknown battery and location
    Given a registered vehicle with identifier "WW-TECH-0033", type "ELECTRIC_BIKE" and attributes "model=Test-E1"
    And a ticket with priority "P2" and fault category "MOTOR" for vehicle "WW-TECH-0033" assigned to technician "bruno.sousa"
    When I am signed in as technician "bruno.sousa" and open the ticket of vehicle "WW-TECH-0033"
    Then the detail shows an unknown battery and an unknown hub

  @TEST_WW-150 @AC5
  Scenario: A technician cannot open another technician's ticket through the API
    Given a registered vehicle with identifier "WW-TECH-0041", type "ELECTRIC_BIKE" and attributes "model=Test-E1"
    And a ticket with priority "P1" and fault category "BRAKES" for vehicle "WW-TECH-0041" assigned to technician "bruno.sousa"
    When I am signed in as technician "carlos.mendes" and open the ticket of vehicle "WW-TECH-0041"
    Then the response status is 404
    And the error code is "TICKET_NOT_FOUND"
    And the response does not mention the other technician

  @TEST_WW-150 @AC5
  Scenario Outline: Only a technician may use the technician routes
    Given a registered vehicle with identifier "<vehicle>", type "ELECTRIC_BIKE" and attributes "model=Test-E1"
    And a ticket with priority "P1" and fault category "BRAKES" for vehicle "<vehicle>" assigned to technician "carlos.mendes"
    When I am signed in as a "<role>" and list the technician tickets
    Then the response status is 403

    Examples:
      | role          | vehicle      |
      | employee      | WW-TECH-0051 |
      | fleet manager | WW-TECH-0052 |
