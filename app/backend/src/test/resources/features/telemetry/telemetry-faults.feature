@REQ_WW-28
Feature: Maintenance tickets for telemetry faults (US08)
  As a fleet manager
  I want a fault reported by telemetry to take the vehicle out of service when it is unsafe and to open its maintenance ticket
  So that no unsafe vehicle is offered and every fault is followed up within its deadline

  # Contract: the telemetry ingestion port and the fault outbox (specs/WW-28-telemetry-faults/spec.md, decision E2). The Xray
  # Tests of the criteria are AT-US08-AC1 to AC7 = WW-43 and WW-167 to WW-172, plus AT-US08-R4 = WW-239 (GPS position,
  # R-4); every scenario carries the @TEST_ key of the Test of its criterion. AC1 and the booking move of AC2 run against
  # the real search and booking (WW-29, WW-30) since 2026-12-18; AC6 is pending a PO decision (W28-D3), so it has no
  # scenario yet. Priorities
  # follow the owner's proposal W28-D1, pending PO approval. Readings enter through the same inbound port as MQTT, the
  # second-source path of AC7 (ADR 0006); the MQTT path itself is covered by TelemetryFaultTicketIT. Synthetic data only.

  Background:
    Given I am signed in as a fleet manager

  @TEST_WW-43 @AC1
  Scenario: Below the organization's minimum battery the vehicle stays available but is not offered
    Given a client employee has a hub with an available "ELECTRIC_BIKE" vehicle
    When telemetry reports the available vehicle at 19 percent battery
    Then the available vehicle is still "AVAILABLE" and is not offered for a start now
    When telemetry reports the available vehicle at 20 percent battery
    Then the available vehicle is offered for a start now

  @TEST_WW-167 @AC2
  Scenario: A blocking telemetry fault moves a future booking to an equivalent vehicle
    Given a client employee has a hub with an available "ELECTRIC_BIKE" vehicle
    And I create a second vehicle for this hub
    When I request a 60 minute booking at that hub
    And telemetry reports a blocking fault on my booked vehicle
    Then my booking is now on another vehicle and shows no warning

  @TEST_WW-167 @AC2
  Scenario Outline: A blocking fault takes the vehicle out of service; a cosmetic fault only opens a ticket
    Given a registered vehicle with identifier "<vehicle>", type "ELECTRIC_BIKE" and attributes "model=Test-E1"
    When telemetry reports fault codes "<code>" for vehicle "<vehicle>" at second 10
    Then the stored vehicle "<vehicle>" has state "<state>"
    And no ticket exists for vehicle "<vehicle>"
    When maintenance picks up the waiting telemetry faults
    Then vehicle "<vehicle>" has exactly one unresolved ticket, opened by telemetry
    And that ticket has category "<category>", priority "<priority>", blocking <blocking> and a deadline <hours> hours after it was opened
    And the stored vehicle "<vehicle>" has state "<state>"
    Examples:
      | vehicle     | code | category      | priority | blocking | hours | state       |
      | WW-TLM-0001 | E10  | BRAKES        | P1       | true     | 4     | MAINTENANCE |
      | WW-TLM-0002 | E20  | BATTERY       | P2       | true     | 24    | MAINTENANCE |
      | WW-TLM-0003 | E30  | MOTOR         | P2       | true     | 24    | MAINTENANCE |
      | WW-TLM-0004 | E42  | SAFETY        | P1       | true     | 4     | MAINTENANCE |
      | WW-TLM-0005 | C01  | COSMETIC_BODY | P3       | false    | 72    | AVAILABLE   |

  @TEST_WW-167 @AC2
  Scenario: An unknown fault code blocks the vehicle and opens a P1 ticket (D-12)
    Given a registered vehicle with identifier "WW-TLM-0006", type "ELECTRIC_BIKE" and attributes "model=Test-E1"
    When telemetry reports fault codes "Z99" for vehicle "WW-TLM-0006" at second 10
    And maintenance picks up the waiting telemetry faults
    Then vehicle "WW-TLM-0006" has exactly one unresolved ticket, opened by telemetry
    And that ticket has category "UNKNOWN", priority "P1", blocking true and a deadline 4 hours after it was opened
    And the stored vehicle "WW-TLM-0006" has state "MAINTENANCE"

  @TEST_WW-168 @AC3
  Scenario: A repeated or same-timestamp message has no second effect
    Given a registered vehicle with identifier "WW-TLM-0011", type "ELECTRIC_BIKE" and attributes "model=Test-E1"
    And telemetry reports fault codes "E10" for vehicle "WW-TLM-0011" at second 10
    When the same reading is delivered again
    And another reading at second 10 with a different battery reports fault codes "E10" for vehicle "WW-TLM-0011"
    And maintenance picks up the waiting telemetry faults
    And the same reading is delivered again
    And maintenance picks up the waiting telemetry faults
    Then vehicle "WW-TLM-0011" has exactly one unresolved ticket, opened by telemetry
    And the stored reading of vehicle "WW-TLM-0011" is the one at second 10 with fault codes "E10"

  @TEST_WW-169 @AC4
  Scenario: A message older than the last stored one is ignored
    Given a registered vehicle with identifier "WW-TLM-0021", type "ELECTRIC_BIKE" and attributes "model=Test-E1"
    And telemetry reports vehicle "WW-TLM-0021" without faults at second 20
    When an older reading at second 10 with fault codes "E10" arrives for vehicle "WW-TLM-0021"
    Then the reading is ignored as older than the stored one
    When maintenance picks up the waiting telemetry faults
    Then the stored reading of vehicle "WW-TLM-0021" is the one at second 20 with no fault codes
    And no ticket exists for vehicle "WW-TLM-0021"
    And the stored vehicle "WW-TLM-0021" has state "AVAILABLE"

  @TEST_WW-170 @AC5
  Scenario: A fault that disappears keeps the vehicle restricted until its ticket is resolved
    Given a registered vehicle with identifier "WW-TLM-0031", type "ELECTRIC_BIKE" and attributes "model=Test-E1"
    And telemetry reports fault codes "E10" for vehicle "WW-TLM-0031" at second 10
    And maintenance picks up the waiting telemetry faults
    When telemetry reports vehicle "WW-TLM-0031" without faults at second 20
    Then the stored vehicle "WW-TLM-0031" has state "MAINTENANCE"
    When technician "carlos.mendes" is assigned the telemetry ticket of vehicle "WW-TLM-0031" and resolves it
    Then the vehicle release is "RELEASED"
    And the stored vehicle "WW-TLM-0031" has state "AVAILABLE"

  @TEST_WW-170 @AC5
  Scenario: A fault still reported keeps the vehicle restricted even after its ticket is resolved
    Given a registered vehicle with identifier "WW-TLM-0032", type "ELECTRIC_BIKE" and attributes "model=Test-E1"
    And telemetry reports fault codes "E10" for vehicle "WW-TLM-0032" at second 10
    And maintenance picks up the waiting telemetry faults
    When technician "carlos.mendes" is assigned the telemetry ticket of vehicle "WW-TLM-0032" and resolves it
    Then the vehicle release is "KEPT_BY_FAULT"
    And the stored vehicle "WW-TLM-0032" has state "MAINTENANCE"

  @TEST_WW-172 @AC7
  Scenario: A source other than MQTT gets the same result through the same inbound port
    Given a registered vehicle with identifier "WW-TLM-0041", type "ELECTRIC_BIKE" and attributes "model=Test-E1"
    When a second telemetry source delivers fault codes "E10" for vehicle "WW-TLM-0041" at second 10
    And maintenance picks up the waiting telemetry faults
    Then vehicle "WW-TLM-0041" has exactly one unresolved ticket, opened by telemetry
    And the stored vehicle "WW-TLM-0041" has state "MAINTENANCE"

  # R-4 (WW-107 / PR #80): telemetry v1 gains an optional GPS position; the recovery flow (WW-32) needs to know that a
  # vehicle stayed at one position for at least a minute after its fault was reported. These readings go through the
  # MQTT contract parser before the inbound port, so the JSON field itself is covered. Precision: W28-D4 (unchanged position, no tolerance in the specification).

  @TEST_WW-239 @R4
  Scenario: A vehicle that keeps reporting the same position counts as stationary a minute after the fault report
    Given a registered vehicle with identifier "WW-TLM-0051", type "ELECTRIC_BIKE" and attributes "model=Test-E1"
    When a telemetry message for vehicle "WW-TLM-0051" at second 0 reports fault codes "E10" and position "40.6303,-8.6575"
    And a telemetry message for vehicle "WW-TLM-0051" at second 30 reports fault codes "E10" and position "40.6303,-8.6575"
    Then vehicle "WW-TLM-0051" is not yet stationary for 60 seconds after second 0
    When a telemetry message for vehicle "WW-TLM-0051" at second 60 reports fault codes "E10" and position "40.6303,-8.6575"
    Then the stored position of vehicle "WW-TLM-0051" is "40.6303,-8.6575"
    And vehicle "WW-TLM-0051" is stationary for 60 seconds after second 0

  @TEST_WW-239 @R4
  Scenario: Moving restarts the stationary time
    Given a registered vehicle with identifier "WW-TLM-0052", type "ELECTRIC_BIKE" and attributes "model=Test-E1"
    When a telemetry message for vehicle "WW-TLM-0052" at second 0 reports fault codes "E10" and position "40.6303,-8.6575"
    And a telemetry message for vehicle "WW-TLM-0052" at second 40 reports fault codes "E10" and position "40.6310,-8.6575"
    And a telemetry message for vehicle "WW-TLM-0052" at second 70 reports fault codes "E10" and position "40.6310,-8.6575"
    Then vehicle "WW-TLM-0052" is not yet stationary for 60 seconds after second 0
    When a telemetry message for vehicle "WW-TLM-0052" at second 100 reports fault codes "E10" and position "40.6310,-8.6575"
    Then vehicle "WW-TLM-0052" is stationary for 60 seconds after second 0

  @TEST_WW-239 @R4
  Scenario Outline: Without a usable position the reading still counts, the position is unknown and nothing is stationary
    Given a registered vehicle with identifier "<vehicle>", type "ELECTRIC_BIKE" and attributes "model=Test-E1"
    When a telemetry message for vehicle "<vehicle>" at second 0 reports fault codes "E10" and position "40.6303,-8.6575"
    And a telemetry message for vehicle "<vehicle>" at second 70 reports fault codes "E10" and raw position <position>
    Then the stored reading of vehicle "<vehicle>" is the one at second 70 with fault codes "E10"
    And the stored position of vehicle "<vehicle>" is unknown
    And vehicle "<vehicle>" is not yet stationary for 60 seconds after second 0
    Examples:
      | vehicle     | position                                      |
      | WW-TLM-0053 | absent                                        |
      | WW-TLM-0054 | null                                          |
      | WW-TLM-0055 | {"latitude": 91, "longitude": -8.6575}        |
      | WW-TLM-0056 | {"latitude": "40.6303", "longitude": -8.6575} |
