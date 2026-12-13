# Independent test design for WW-29 (search available vehicles by hub, type and time), 2026-12-13.
# Status: designed, never executed. Draft / Pending independent approval. Do NOT copy under app/ until spec.md and plan.md are approved.
# Designed from: Jira WW-29 (AC1-AC6), Product Specification (FR-U1, UC1, BR1-BR5, BR17, BR20, BR22, BR26, SLO2), approved defaults,
# decisions D-02/P-3 (PR #80, not merged), XD-14/XD-16 (PR #102, pending), ADR 0002/0003/0010/0016 and the PUBLIC contracts in contracts/.
# Not read: plan.md, research.md, data-model.md, test-strategy.md, tasks.md, quickstart.md, handoff.md, review-questions.md.
#
# Fixed data (synthetic). All instants UTC. Clock fixed: "now" = 2026-12-14T09:00:00Z, "tomorrow" = 2026-12-15.
#   Hospital da Ria (org A): hubs "Outpatient Clinic" (hub OC), "Main Building" (hub MB, 850 m from OC), "Annex" (hub AX, 3 000 m from OC);
#     employee Marta, department Rehabilitation (may use ELECTRIC_BIKE and CARGO_BIKE; quota 10 unless a scenario says otherwise).
#   Camara de Vale Verde (org B): hub "North Depot"; employee Rui-B; vehicles of the same types.
#   Default rules (approved parameters): max duration 120 min, min battery 20 percent, turnaround 10 min, horizon 30 days, stale limit L
#   (spec.md says 50 seconds = 5 publish intervals; the tests use "the stale limit" and the table below, see README finding F-09).
# Tags: @REQ_WW-29 on every scenario. @TEST_TBD-new-split-of-WW-44-<n> = Test to be created by splitting umbrella WW-44 (no atomic Test exists;
#   replace before any Xray import). @AC<n> = Jira criterion. @pending_po / @pending_afonso = oracle waits for that person (reason in comment).
#   @derived = follows from an official rule the Jira text leaves implicit.
# Step vocabulary: the existing Cucumber steps (vehicle-registration.feature) cover only the vehicle inventory; every availability step below is NEW.
@REQ_WW-29
Feature: Search available vehicles by hub, type and time (WW-29)
  As an employee
  I want to see which vehicles I could really book at a hub for a given type, start and duration
  So that I choose a plan the booking will accept (the search is advice, not a reservation)

  Background:
    Given the clock is fixed at "2026-12-14T09:00:00Z"
    And the organization "Hospital da Ria" has hubs "Outpatient Clinic", "Main Building" and "Annex"
    And the organization "Hospital da Ria" has the default rules of use
    And the organization "Camara de Vale Verde" has the hub "North Depot"
    And the department "Rehabilitation" of "Hospital da Ria" may use the types "ELECTRIC_BIKE" and "CARGO_BIKE" and has an effective quota of 10
    And I am signed in as the employee "Marta" of the department "Rehabilitation"

  # =================================================================================================================
  # AC1 - only active, right type, right hub, own organization, allowed for my department, free for the whole period
  # =================================================================================================================

  @REQ_WW-29 @AC1 @critical @TEST_TBD-new-split-of-WW-44-AC1
  Scenario: Only the vehicle that satisfies every condition is listed, with its battery
    Given "Outpatient Clinic" holds the vehicles:
      | identifier | type          | state     | active | relocating | battery | reading age |
      | EB-1       | ELECTRIC_BIKE | AVAILABLE | yes    | no         | 80      | 5 s         |
      | EB-2       | ELECTRIC_BIKE | AVAILABLE | no     | no         | 80      | 5 s         |
      | EB-3       | ELECTRIC_BIKE | MAINTENANCE | yes  | no         | 80      | 5 s         |
      | EB-4       | ELECTRIC_BIKE | RETIRED   | yes    | no         | 80      | 5 s         |
      | EB-5       | ELECTRIC_BIKE | AVAILABLE | yes    | yes        | 80      | 5 s         |
      | EB-6       | ELECTRIC_BIKE | IN_USE    | yes    | no         | 80      | 5 s         |
      | CB-1       | CARGO_BIKE    | AVAILABLE | yes    | no         | 80      | 5 s         |
    When I search the hub "Outpatient Clinic", type "ELECTRIC_BIKE", start "2026-12-15T14:00:00Z", duration 60 minutes
    Then the response status is 200
    And the listed vehicles are exactly "EB-1"
    And the vehicle "EB-1" shows battery 80 percent
    And the response reason is empty

  @REQ_WW-29 @AC1 @TEST_TBD-new-split-of-WW-44-AC1
  Scenario: A vehicle that is RESERVED for another window is a candidate when no booking overlaps the requested period
    Given "Outpatient Clinic" holds the vehicle "EB-1" of type "ELECTRIC_BIKE", state "RESERVED", active, battery 80, fresh reading
    And "EB-1" has a CONFIRMED booking from "2026-12-14T09:30:00Z" to "2026-12-14T10:30:00Z"
    When I search the hub "Outpatient Clinic", type "ELECTRIC_BIKE", start "2026-12-15T09:00:00Z", duration 60 minutes
    Then the listed vehicles are exactly "EB-1"

  @REQ_WW-29 @AC1 @TEST_TBD-new-split-of-WW-44-AC1
  Scenario: Vehicles of another hub of the same organization are not listed
    Given "Outpatient Clinic" holds the vehicle "EB-1" of type "ELECTRIC_BIKE", state "AVAILABLE", active, battery 80, fresh reading
    And "Main Building" holds the vehicle "EB-9" of type "ELECTRIC_BIKE", state "AVAILABLE", active, battery 90, fresh reading
    When I search the hub "Outpatient Clinic", type "ELECTRIC_BIKE", start "2026-12-15T14:00:00Z", duration 60 minutes
    Then the listed vehicles are exactly "EB-1"

  @REQ_WW-29 @AC1 @TEST_TBD-new-split-of-WW-44-AC1
  Scenario: A vehicle not yet allocated to any organization is never listed
    Given a vehicle "EB-7" of type "ELECTRIC_BIKE", active, state "AVAILABLE", not allocated to any organization
    When I search the hub "Outpatient Clinic", type "ELECTRIC_BIKE", start "2026-12-15T14:00:00Z", duration 60 minutes
    Then the listed vehicles are none

  @REQ_WW-29 @AC1 @derived @TEST_TBD-new-split-of-WW-44-AC1
  Scenario: A type the department may not use gives an empty answer without alternatives, same as an unknown type
    Given the department "Rehabilitation" may use only the type "ELECTRIC_BIKE"
    And "Outpatient Clinic" holds the vehicle "CB-1" of type "CARGO_BIKE", state "AVAILABLE", active, battery 80, fresh reading
    When I search the hub "Outpatient Clinic", type "CARGO_BIKE", start "2026-12-15T14:00:00Z", duration 60 minutes
    Then the response status is 200
    And the listed vehicles are none
    And the response reason is "NO_VEHICLE_AVAILABLE"
    And the response has no alternatives
    And the body of this response equals the body of a search for the well-formed unknown type "UNICYCLE" except for the type echo

  @REQ_WW-29 @AC1 @TEST_TBD-new-split-of-WW-44-AC1
  Scenario Outline: Overlap with a CONFIRMED or STARTED booking removes the vehicle; other statuses do not
    Given "Outpatient Clinic" holds the vehicle "EB-1" of type "ELECTRIC_BIKE", state "AVAILABLE", active, battery 80, fresh reading
    And "EB-1" has a <status> booking from "<booking start>" to "<booking end>"
    When I search the hub "Outpatient Clinic", type "ELECTRIC_BIKE", start "2026-12-15T14:00:00Z", duration 60 minutes
    Then the vehicle "EB-1" is <outcome>

    Examples:
      | status    | booking start        | booking end          | outcome    |
      | CONFIRMED | 2026-12-15T14:30:00Z | 2026-12-15T15:30:00Z | not listed |
      | STARTED   | 2026-12-15T13:00:00Z | 2026-12-15T14:30:00Z | not listed |
      | CONFIRMED | 2026-12-15T13:00:00Z | 2026-12-15T15:00:00Z | not listed |
      | CONFIRMED | 2026-12-15T14:10:00Z | 2026-12-15T14:50:00Z | not listed |
      | CANCELLED | 2026-12-15T14:30:00Z | 2026-12-15T15:30:00Z | listed     |
      | RELEASED  | 2026-12-15T14:30:00Z | 2026-12-15T15:30:00Z | listed     |
      | COMPLETED | 2026-12-15T14:30:00Z | 2026-12-15T15:30:00Z | listed     |

  @REQ_WW-29 @AC1 @derived @TEST_TBD-new-split-of-WW-44-AC1
  Scenario: A booking of another employee of the same department blocks the vehicle and its owner is not disclosed
    Given "Outpatient Clinic" holds the vehicle "EB-1" of type "ELECTRIC_BIKE", state "AVAILABLE", active, battery 80, fresh reading
    And the employee "Bruno" of "Rehabilitation" has a CONFIRMED booking of "EB-1" from "2026-12-15T14:00:00Z" to "2026-12-15T15:00:00Z"
    When I search the hub "Outpatient Clinic", type "ELECTRIC_BIKE", start "2026-12-15T14:00:00Z", duration 60 minutes
    Then the listed vehicles are none
    And the response body does not mention "Bruno"
    And the response body contains no booking identifier

  @REQ_WW-29 @AC1 @derived @pending_po @TEST_TBD-new-split-of-WW-44-AC1
  # RQ-04: Jira AC1 does not mention quota; spec.md proposes department quota in search. Oracle: BR2 (N accepted, N+1 QUOTA_EXCEEDED; adjacent not simultaneous).
  Scenario Outline: The department quota empties the result (reason QUOTA_EXCEEDED); adjacent intervals do not count
    Given the department "Rehabilitation" has an effective quota of 1
    And "Outpatient Clinic" holds the vehicle "EB-1" of type "ELECTRIC_BIKE", state "AVAILABLE", active, battery 80, fresh reading
    And "Main Building" holds the vehicle "EB-2" of type "ELECTRIC_BIKE", state "AVAILABLE", active, battery 80, fresh reading
    And "EB-2" has a CONFIRMED booking of "Rehabilitation" from "2026-12-15T14:00:00Z" to "2026-12-15T15:00:00Z"
    When I search the hub "Outpatient Clinic", type "ELECTRIC_BIKE", start "<start>", duration 60 minutes
    Then the listed vehicles are <listed>
    And the response reason is <reason>

    Examples:
      | start                | listed | reason           |
      | 2026-12-15T14:30:00Z | none   | "QUOTA_EXCEEDED" |
      | 2026-12-15T14:00:00Z | none   | "QUOTA_EXCEEDED" |
      | 2026-12-15T15:00:00Z | "EB-1" | empty            |
      | 2026-12-15T13:00:00Z | "EB-1" | empty            |
      | 2026-12-15T13:01:00Z | none   | "QUOTA_EXCEEDED" |

  @REQ_WW-29 @AC1 @derived @pending_po @TEST_TBD-new-split-of-WW-44-AC1
  # Quota counts maximum simultaneity, not the number of overlapping bookings (BR2): quota 2, two back-to-back bookings, request across both.
  Scenario: Quota is about simultaneity, not about how many bookings overlap the request
    Given the department "Rehabilitation" has an effective quota of 2
    And "Outpatient Clinic" holds the vehicle "EB-1" of type "ELECTRIC_BIKE", state "AVAILABLE", active, battery 80, fresh reading
    And the department "Rehabilitation" has CONFIRMED bookings on other vehicles from "2026-12-15T09:00:00Z" to "2026-12-15T10:00:00Z" and from "2026-12-15T10:00:00Z" to "2026-12-15T11:00:00Z"
    When I search the hub "Outpatient Clinic", type "ELECTRIC_BIKE", start "2026-12-15T09:30:00Z", duration 60 minutes
    Then the listed vehicles are exactly "EB-1"

  @REQ_WW-29 @AC1 @derived @TEST_TBD-new-split-of-WW-44-AC1
  # BR20 (ranking: most slack after the previous booking, then highest battery). Tie-break by id is a WW-30 design note, so it is asserted only for exact ties.
  Scenario: Listed vehicles come in the order the booking would prefer them
    Given "Outpatient Clinic" holds the vehicles:
      | identifier | type          | state     | active | battery | reading age | previous booking blocked until |
      | EB-A       | ELECTRIC_BIKE | AVAILABLE | yes    | 95      | 5 s         | 2026-12-15T13:50:00Z           |
      | EB-B       | ELECTRIC_BIKE | AVAILABLE | yes    | 60      | 5 s         | 2026-12-15T12:00:00Z           |
      | EB-C       | ELECTRIC_BIKE | AVAILABLE | yes    | 90      | 5 s         | 2026-12-15T12:00:00Z           |
      | EB-D       | ELECTRIC_BIKE | AVAILABLE | yes    | 90      | 5 s         | none                           |
    When I search the hub "Outpatient Clinic", type "ELECTRIC_BIKE", start "2026-12-15T14:00:00Z", duration 60 minutes
    Then the listed vehicles are, in this order, "EB-D", "EB-C", "EB-B", "EB-A"

  @REQ_WW-29 @AC1 @TEST_TBD-new-split-of-WW-44-AC1
  Scenario: The response exposes only the public view of a vehicle
    Given "Outpatient Clinic" holds the vehicle "EB-1" of type "ELECTRIC_BIKE", state "AVAILABLE", active, battery 80, fresh reading
    When I search the hub "Outpatient Clinic", type "ELECTRIC_BIKE", start "2026-12-15T14:00:00Z", duration 60 minutes
    Then each listed vehicle has only the fields "identifier", "type", "batteryPercent", "batteryUnknown", "batteryObservedAt"
    And the response carries "evaluatedAt" "2026-12-14T09:00:00Z"
    And the resolved interval is from "2026-12-15T14:00:00Z" to "2026-12-15T15:00:00Z"

  # =================================================================================================================
  # AC2 - turnaround: booked until 11:00 shows as available from 11:10, not 11:09
  # =================================================================================================================

  @REQ_WW-29 @AC2 @critical @TEST_TBD-new-split-of-WW-44-AC2
  Scenario Outline: Boundary of the 10-minute turnaround after an existing booking
    Given "Outpatient Clinic" holds the vehicle "EB-1" of type "ELECTRIC_BIKE", state "AVAILABLE", active, battery 80, fresh reading
    And "EB-1" has a CONFIRMED booking from "2026-12-15T10:00:00Z" to "2026-12-15T11:00:00Z" with the default turnaround
    When I search the hub "Outpatient Clinic", type "ELECTRIC_BIKE", start "<start>", duration 30 minutes
    Then the vehicle "EB-1" is <outcome>

    Examples:
      | start                | outcome    |
      | 2026-12-15T10:30:00Z | not listed |
      | 2026-12-15T11:00:00Z | not listed |
      | 2026-12-15T11:09:00Z | not listed |
      | 2026-12-15T11:10:00Z | listed     |
      | 2026-12-15T11:11:00Z | listed     |

  @REQ_WW-29 @AC2 @TEST_TBD-new-split-of-WW-44-AC2
  # The request's own turnaround counts before a LATER booking: end plus buffer equal to the next start is accepted, one minute more is refused (BR1).
  Scenario Outline: The turnaround after the requested period must also fit before the next booking
    Given "Outpatient Clinic" holds the vehicle "EB-1" of type "ELECTRIC_BIKE", state "AVAILABLE", active, battery 80, fresh reading
    And "EB-1" has a CONFIRMED booking from "2026-12-15T12:00:00Z" to "2026-12-15T13:00:00Z"
    When I search the hub "Outpatient Clinic", type "ELECTRIC_BIKE", start "2026-12-15T11:10:00Z", duration <minutes> minutes
    Then the vehicle "EB-1" is <outcome>

    Examples:
      | minutes | outcome    |
      | 40      | listed     |
      | 41      | not listed |
      | 39      | listed     |

  @REQ_WW-29 @AC2 @TEST_TBD-new-split-of-WW-44-AC2
  Scenario: The turnaround never makes a vehicle unavailable before an adjacent period on the other side of the day
    Given "Outpatient Clinic" holds the vehicle "EB-1" of type "ELECTRIC_BIKE", state "AVAILABLE", active, battery 80, fresh reading
    And "EB-1" has a CONFIRMED booking from "2026-12-15T10:00:00Z" to "2026-12-15T11:00:00Z" with the default turnaround
    When I search the hub "Outpatient Clinic", type "ELECTRIC_BIKE", start "2026-12-15T08:00:00Z", duration 110 minutes
    Then the vehicle "EB-1" is listed
    When I search the hub "Outpatient Clinic", type "ELECTRIC_BIKE", start "2026-12-15T08:00:00Z", duration 111 minutes
    Then the vehicle "EB-1" is not listed

  @REQ_WW-29 @AC2 @pending_po @TEST_TBD-new-split-of-WW-44-AC2
  # F-04: spec.md US2.3 expects 11:10 refused after the rule moves 10 -> 15, but FR-006 says the earlier booking's own stored buffer governs the gap.
  # With the buffer stored on the booking (XD-09, pending) 11:10 is listed; without a stored buffer (current rule applies) 11:15 is the first. Oracle undecided.
  Scenario Outline: A turnaround rule change after the booking was accepted
    Given "EB-1" has a CONFIRMED booking from "2026-12-15T10:00:00Z" to "2026-12-15T11:00:00Z" accepted when the turnaround was 10 minutes
    And the organization "Hospital da Ria" changes the turnaround to 15 minutes
    When I search the hub "Outpatient Clinic", type "ELECTRIC_BIKE", start "<start>", duration 30 minutes
    Then the vehicle "EB-1" is <outcome with stored buffer> if the booking keeps its own buffer, otherwise <outcome with current rule>

    Examples:
      | start                | outcome with stored buffer | outcome with current rule |
      | 2026-12-15T11:10:00Z | listed                     | not listed                |
      | 2026-12-15T11:14:00Z | listed                     | not listed                |
      | 2026-12-15T11:15:00Z | listed                     | listed                    |

  @REQ_WW-29 @AC2 @TEST_TBD-new-split-of-WW-44-AC2
  Scenario: Turnaround does not consume department quota (BR2 / BR22)
    Given the department "Rehabilitation" has an effective quota of 1
    And "Outpatient Clinic" holds the vehicle "EB-1" of type "ELECTRIC_BIKE", state "AVAILABLE", active, battery 80, fresh reading
    And "Main Building" holds the vehicle "EB-2" of type "ELECTRIC_BIKE", state "AVAILABLE", active, battery 80, fresh reading
    And "EB-2" has a CONFIRMED booking of "Rehabilitation" from "2026-12-15T10:00:00Z" to "2026-12-15T11:00:00Z"
    When I search the hub "Outpatient Clinic", type "ELECTRIC_BIKE", start "2026-12-15T11:00:00Z", duration 30 minutes
    Then the listed vehicles are exactly "EB-1"

  # =================================================================================================================
  # Battery: now versus future (BR4, ADR 0010, D-02) and AC3 (stale telemetry flagged "battery unknown")
  # =================================================================================================================

  @REQ_WW-29 @AC1 @critical @pending_po @TEST_TBD-new-split-of-WW-44-AC1
  # RQ-03: the filter for start = now extends D-02 (decided for trip start) to immediate booking. BR4: "checked at booking only for now"; 19 refused, 20 accepted.
  Scenario Outline: Battery minimum applies when the start is now, never to a later start
    Given "Outpatient Clinic" holds the vehicle "EB-1" of type "ELECTRIC_BIKE", state "AVAILABLE", active, battery <battery>, fresh reading
    When I search the hub "Outpatient Clinic", type "ELECTRIC_BIKE", start "<start>", duration 60 minutes
    Then the vehicle "EB-1" is <outcome>

    Examples:
      | battery | start                | outcome                                       |
      | 19      | now                  | not listed                                    |
      | 20      | now                  | listed with battery 20 percent                |
      | 100     | now                  | listed with battery 100 percent               |
      | 0       | now                  | not listed                                    |
      | 19      | 2026-12-15T14:00:00Z | listed with battery 19 percent                |
      | 0       | 2026-12-15T14:00:00Z | listed with battery 0 percent                 |

  @REQ_WW-29 @AC1 @pending_po @TEST_TBD-new-split-of-WW-44-AC1
  # F-10: BR4 says "now" but not how close a start must be to count as "now" (the page sends the word "now"; the API also takes an instant).
  # Oracle undecided for a start one minute ahead; the test only pins that the word "now" and the equal instant behave the same.
  Scenario: A start equal to the current instant behaves as "now" for the battery rule
    Given "Outpatient Clinic" holds the vehicle "EB-1" of type "ELECTRIC_BIKE", state "AVAILABLE", active, battery 19, fresh reading
    When I search the hub "Outpatient Clinic", type "ELECTRIC_BIKE", start "2026-12-14T09:00:00Z", duration 60 minutes
    Then the vehicle "EB-1" is not listed

  @REQ_WW-29 @AC1 @pending_po @TEST_TBD-new-split-of-WW-44-AC1
  # The minimum is the ORGANIZATION rule, not a global constant (spec.md FR-009).
  Scenario Outline: The minimum battery follows the organization rule
    Given the organization "Hospital da Ria" has a minimum battery of <minimum> percent
    And "Outpatient Clinic" holds the vehicle "EB-1" of type "ELECTRIC_BIKE", state "AVAILABLE", active, battery 30, fresh reading
    When I search the hub "Outpatient Clinic", type "ELECTRIC_BIKE", start "now", duration 60 minutes
    Then the vehicle "EB-1" is <outcome>

    Examples:
      | minimum | outcome    |
      | 30      | listed     |
      | 31      | not listed |
      | 10      | listed     |

  @REQ_WW-29 @AC1 @TEST_TBD-new-split-of-WW-44-AC1
  Scenario: Battery of a future start is never predicted from the current charge or from future bookings
    Given "Outpatient Clinic" holds the vehicle "EB-1" of type "ELECTRIC_BIKE", state "AVAILABLE", active, battery 25, fresh reading
    And "EB-1" has CONFIRMED bookings that would drain the battery before "2026-12-15T14:00:00Z"
    When I search the hub "Outpatient Clinic", type "ELECTRIC_BIKE", start "2026-12-15T14:00:00Z", duration 60 minutes
    Then the vehicle "EB-1" is listed with battery 25 percent

  @REQ_WW-29 @AC3 @critical @pending_po @TEST_TBD-new-split-of-WW-44-AC3
  # RQ-02: P-3 may move the stale display to WW-27; spec treats AC3 as in scope for a flag only (no last value). Boundary: age equal to the limit is fresh (BR5 "older than").
  Scenario Outline: A vehicle with stale or no telemetry is flagged "battery unknown" and shows no number
    Given "Outpatient Clinic" holds the vehicle "EB-1" of type "ELECTRIC_BIKE", state "AVAILABLE", active, <reading>
    When I search the hub "Outpatient Clinic", type "ELECTRIC_BIKE", start "2026-12-15T14:00:00Z", duration 60 minutes
    Then the vehicle "EB-1" is listed
    And the vehicle "EB-1" shows <display>

    Examples:
      | reading                                         | display                                         |
      | battery 70 observed 49 seconds before now       | battery 70 percent                              |
      | battery 70 observed 50 seconds before now       | battery 70 percent                              |
      | battery 70 observed 51 seconds before now       | "battery unknown" and no battery percent        |
      | battery 70 observed 2 days before now           | "battery unknown" and no battery percent        |
      | no telemetry ever received                      | "battery unknown" and no battery percent        |

  @REQ_WW-29 @AC3 @pending_po @TEST_TBD-new-split-of-WW-44-AC3
  # BR5: "age = the worse of the observed and received clocks" (PR #105). A fresh received time with an old observed time is stale, and the reverse.
  Scenario Outline: Freshness uses the worse of the observed and the received clock
    Given "Outpatient Clinic" holds the vehicle "EB-1" of type "ELECTRIC_BIKE", state "AVAILABLE", active, battery 70
    And the last reading was observed <observed> seconds before now and received <received> seconds before now
    When I search the hub "Outpatient Clinic", type "ELECTRIC_BIKE", start "2026-12-15T14:00:00Z", duration 60 minutes
    Then the vehicle "EB-1" is listed
    And the vehicle "EB-1" shows <display>

    Examples:
      | observed | received | display                                  |
      | 10       | 10       | battery 70 percent                       |
      | 120      | 5        | "battery unknown" and no battery percent |
      | 5        | 120      | "battery unknown" and no battery percent |
      | 50       | 50       | battery 70 percent                       |

  @REQ_WW-29 @AC3 @pending_po @TEST_TBD-new-split-of-WW-44-AC3
  # D-02: unknown or stale battery counts as insufficient. For start = now it is therefore not listed (spec.md US3.3, RQ-03). Consequence: AC3 is visible only on later starts.
  Scenario Outline: For an immediate start an unknown or stale battery never appears with a number
    Given "Outpatient Clinic" holds the vehicle "EB-1" of type "ELECTRIC_BIKE", state "AVAILABLE", active, <reading>
    When I search the hub "Outpatient Clinic", type "ELECTRIC_BIKE", start "now", duration 60 minutes
    Then the listed vehicles are none
    And the response body contains no battery percent for "EB-1"

    Examples:
      | reading                                    |
      | battery 70 observed 51 seconds before now  |
      | no telemetry ever received                 |

  @REQ_WW-29 @AC3 @TEST_TBD-new-split-of-WW-44-AC3
  Scenario: A stale vehicle is flagged in the same response as a fresh one and the fresh one is not affected
    Given "Outpatient Clinic" holds the vehicles:
      | identifier | type          | state     | active | battery | reading age |
      | EB-1       | ELECTRIC_BIKE | AVAILABLE | yes    | 70      | 10 s        |
      | EB-2       | ELECTRIC_BIKE | AVAILABLE | yes    | 70      | 600 s       |
    When I search the hub "Outpatient Clinic", type "ELECTRIC_BIKE", start "2026-12-15T14:00:00Z", duration 60 minutes
    Then the vehicle "EB-1" shows battery 70 percent and is not flagged
    And the vehicle "EB-2" is flagged "battery unknown"

  @REQ_WW-29 @AC3 @TEST_TBD-new-split-of-WW-44-AC3
  Scenario: A telemetry source failure fails the search; no battery is guessed and no result is partial
    Given "Outpatient Clinic" holds the vehicle "EB-1" of type "ELECTRIC_BIKE", state "AVAILABLE", active, battery 70, fresh reading
    And the latest-telemetry read fails
    When I search the hub "Outpatient Clinic", type "ELECTRIC_BIKE", start "2026-12-15T14:00:00Z", duration 60 minutes
    Then the response status is 500
    And the response contains no vehicles

  # =================================================================================================================
  # AC4 - nothing available: say so, suggest the next free time or another hub
  # =================================================================================================================

  @REQ_WW-29 @AC4 @critical @TEST_TBD-new-split-of-WW-44-AC4
  # Same data as WW-30 AC7 / Test WW-114 (oracle agreed in the Jira text of WW-30).
  Scenario: No vehicle at the hub: the next free start at the hub and another hub are suggested
    Given "Outpatient Clinic" holds the vehicles "EB-1" and "EB-2" of type "ELECTRIC_BIKE", AVAILABLE, active, battery 80, fresh reading
    And "EB-1" and "EB-2" each have a CONFIRMED booking from "2026-12-15T13:00:00Z" to "2026-12-15T15:00:00Z"
    And "Main Building" holds the vehicle "EB-9" of type "ELECTRIC_BIKE", AVAILABLE, active, battery 80, fresh reading and no booking
    When I search the hub "Outpatient Clinic", type "ELECTRIC_BIKE", start "2026-12-15T14:00:00Z", duration 60 minutes
    Then the response status is 200
    And the listed vehicles are none
    And the response reason is "NO_VEHICLE_AVAILABLE"
    And the suggested next free start is from "2026-12-15T15:10:00Z" to "2026-12-15T16:10:00Z" at "Outpatient Clinic"
    And the suggested other hubs are exactly "Main Building" for the requested period from "2026-12-15T14:00:00Z"

  @REQ_WW-29 @AC4 @TEST_TBD-new-split-of-WW-44-AC4
  Scenario: The suggested next free start is the earliest start that would pass the same search
    Given "Outpatient Clinic" holds the vehicle "EB-1" of type "ELECTRIC_BIKE", AVAILABLE, active, battery 80, fresh reading
    And "EB-1" has CONFIRMED bookings from "2026-12-15T14:00:00Z" to "2026-12-15T15:00:00Z" and from "2026-12-15T15:30:00Z" to "2026-12-15T16:00:00Z"
    When I search the hub "Outpatient Clinic", type "ELECTRIC_BIKE", start "2026-12-15T14:00:00Z", duration 60 minutes
    Then the suggested next free start is from "2026-12-15T16:10:00Z" to "2026-12-15T17:10:00Z"
    When I search the hub "Outpatient Clinic", type "ELECTRIC_BIKE", start "2026-12-15T16:10:00Z", duration 60 minutes
    Then the vehicle "EB-1" is listed
    When I search the hub "Outpatient Clinic", type "ELECTRIC_BIKE", start "2026-12-15T16:09:00Z", duration 60 minutes
    Then the vehicle "EB-1" is not listed

  @REQ_WW-29 @AC4 @TEST_TBD-new-split-of-WW-44-AC4
  Scenario: A gap that is too short for the duration is not suggested
    Given "Outpatient Clinic" holds the vehicle "EB-1" of type "ELECTRIC_BIKE", AVAILABLE, active, battery 80, fresh reading
    And "EB-1" has CONFIRMED bookings from "2026-12-15T14:00:00Z" to "2026-12-15T15:00:00Z" and from "2026-12-15T15:40:00Z" to "2026-12-15T16:00:00Z"
    When I search the hub "Outpatient Clinic", type "ELECTRIC_BIKE", start "2026-12-15T14:00:00Z", duration 60 minutes
    Then the suggested next free start is not "2026-12-15T15:10:00Z"
    And the suggested next free start is from "2026-12-15T16:10:00Z" to "2026-12-15T17:10:00Z"

  @REQ_WW-29 @AC4 @TEST_TBD-new-split-of-WW-44-AC4
  Scenario: Nothing is free anywhere within the horizon: the answer says so and offers no alternative
    Given "Outpatient Clinic" holds the vehicle "EB-1" of type "ELECTRIC_BIKE", AVAILABLE, active, battery 80, fresh reading
    And "EB-1" is booked continuously from "2026-12-14T09:00:00Z" to "2027-01-14T00:00:00Z" in blocks of 120 minutes
    And no other hub of "Hospital da Ria" has a vehicle of type "ELECTRIC_BIKE"
    When I search the hub "Outpatient Clinic", type "ELECTRIC_BIKE", start "2026-12-15T14:00:00Z", duration 60 minutes
    Then the response status is 200
    And the listed vehicles are none
    And the response reason is "NO_VEHICLE_AVAILABLE"
    And the suggested next free start is absent
    And the suggested other hubs are none

  @REQ_WW-29 @AC4 @pending_po @TEST_TBD-new-split-of-WW-44-AC4
  # Bound of the suggestion search: spec.md proposes at most 20 candidate instants and at most 3 hubs (RQ-12). The AC says only "the next free time". Oracle: BR26 horizon.
  Scenario: A suggested start is never beyond the 30-day horizon
    Given "Outpatient Clinic" holds the vehicle "EB-1" of type "ELECTRIC_BIKE", AVAILABLE, active, battery 80, fresh reading
    And "EB-1" is booked continuously until "2027-01-13T09:00:00Z"
    When I search the hub "Outpatient Clinic", type "ELECTRIC_BIKE", start "2026-12-15T14:00:00Z", duration 60 minutes
    Then the suggested next free start is absent or starts at or before "2027-01-13T09:00:00Z"

  @REQ_WW-29 @AC4 @pending_po @TEST_TBD-new-split-of-WW-44-AC4
  # Spec.md proposes nearest-first, at most 3, each bookable for the requested interval. Only the "bookable for the requested interval" part is official (UC1).
  Scenario: Suggested other hubs really have a vehicle for the requested period and are ordered nearest first
    Given "Outpatient Clinic" has no bookable ELECTRIC_BIKE for "2026-12-15T14:00:00Z" for 60 minutes
    And "Main Building" (850 m) has a bookable ELECTRIC_BIKE for that period
    And "Annex" (3 000 m) has an ELECTRIC_BIKE booked for that period
    When I search the hub "Outpatient Clinic", type "ELECTRIC_BIKE", start "2026-12-15T14:00:00Z", duration 60 minutes
    Then the suggested other hubs are exactly "Main Building"

  @REQ_WW-29 @AC4 @pending_po @TEST_TBD-new-split-of-WW-44-AC4
  Scenario: When the quota is the cause, another hub is not suggested
    Given the department "Rehabilitation" has an effective quota of 1 and a CONFIRMED booking from "2026-12-15T14:00:00Z" to "2026-12-15T15:00:00Z"
    And "Main Building" holds a bookable ELECTRIC_BIKE for that period
    When I search the hub "Outpatient Clinic", type "ELECTRIC_BIKE", start "2026-12-15T14:00:00Z", duration 60 minutes
    Then the response reason is "QUOTA_EXCEEDED"
    And the suggested other hubs are none
    And the suggested next free start is from "2026-12-15T15:00:00Z" to "2026-12-15T16:00:00Z" at "Outpatient Clinic"

  @REQ_WW-29 @AC4 @TEST_TBD-new-split-of-WW-44-AC4
  Scenario: A suggestion is advice: it creates no booking and holds nothing
    Given "Outpatient Clinic" has no bookable ELECTRIC_BIKE for "2026-12-15T14:00:00Z" for 60 minutes
    And "Main Building" holds a bookable ELECTRIC_BIKE for that period
    When I search the hub "Outpatient Clinic", type "ELECTRIC_BIKE", start "2026-12-15T14:00:00Z", duration 60 minutes
    Then the number of bookings in the system is unchanged
    And the vehicle at "Main Building" can still be searched as listed by employee "Bruno" for the same period

  # =================================================================================================================
  # AC5 - invalid input shows field errors (equivalence classes and boundaries)
  # =================================================================================================================

  @REQ_WW-29 @AC5 @critical @TEST_TBD-new-split-of-WW-44-AC5
  Scenario Outline: Duration boundaries (maximum 120 minutes)
    Given "Outpatient Clinic" holds the vehicle "EB-1" of type "ELECTRIC_BIKE", AVAILABLE, active, battery 80, fresh reading
    When I search the hub "Outpatient Clinic", type "ELECTRIC_BIKE", start "2026-12-15T14:00:00Z", duration <minutes> minutes
    Then the response status is <status>
    And <field error>

    Examples:
      | minutes | status | field error                              |
      | 1       | 200    | the response has no field errors         |
      | 119     | 200    | the response has no field errors         |
      | 120     | 200    | the response has no field errors         |
      | 121     | 422    | the error lists field "durationMinutes"  |
      | 0       | 422    | the error lists field "durationMinutes"  |
      | -30     | 422    | the error lists field "durationMinutes"  |

  @REQ_WW-29 @AC5 @pending_afonso @TEST_TBD-new-split-of-WW-44-AC5
  # RQ-06/F-05: the request has no end, so "end before start" can only be a non-positive duration. Jira wording to be confirmed by Afonso.
  Scenario: "End before start" is expressed as a duration of zero or less
    When I search the hub "Outpatient Clinic", type "ELECTRIC_BIKE", start "2026-12-15T14:00:00Z", duration -60 minutes
    Then the response status is 422
    And the error lists field "durationMinutes"
    And no search was run

  @REQ_WW-29 @AC5 @TEST_TBD-new-split-of-WW-44-AC5
  Scenario Outline: Duration is a whole number
    When I search the hub "Outpatient Clinic", type "ELECTRIC_BIKE", start "2026-12-15T14:00:00Z", duration "<value>"
    Then the response status is 422
    And the error lists field "durationMinutes"

    Examples:
      | value |
      | 1.5   |
      | abc   |
      | 60.0  |
      |       |
      | 1e2   |

  @REQ_WW-29 @AC5 @critical @TEST_TBD-new-split-of-WW-44-AC5
  # Horizon BR26: exactly now + 30 days accepted, one second later refused. now = 2026-12-14T09:00:00Z, so the limit is 2027-01-13T09:00:00Z.
  Scenario Outline: Start boundaries (horizon 30 days)
    When I search the hub "Outpatient Clinic", type "ELECTRIC_BIKE", start "<start>", duration 60 minutes
    Then the response status is <status>
    And <field error>

    Examples:
      | start                | status | field error                           |
      | now                  | 200    | the response has no field errors      |
      | 2026-12-14T09:00:01Z | 200    | the response has no field errors      |
      | 2027-01-13T08:59:59Z | 200    | the response has no field errors      |
      | 2027-01-13T09:00:00Z | 200    | the response has no field errors      |
      | 2027-01-13T09:00:01Z | 422    | the error lists field "start"         |
      | 2027-02-14T09:00:00Z | 422    | the error lists field "start"         |
      | 2026-12-14T08:59:59Z | 422    | the error lists field "start"         |
      | 2026-12-01T10:00:00Z | 422    | the error lists field "start"         |

  @REQ_WW-29 @AC5 @pending_afonso @TEST_TBD-new-split-of-WW-44-AC5
  # RQ-16: whether an instant a few seconds before the server clock is refused (browser clock skew) is not decided. The spec proposes: every past instant refused; the page sends "now".
  Scenario: A start equal to the current instant is accepted
    When I search the hub "Outpatient Clinic", type "ELECTRIC_BIKE", start "2026-12-14T09:00:00Z", duration 60 minutes
    Then the response status is 200

  @REQ_WW-29 @AC5 @TEST_TBD-new-split-of-WW-44-AC5
  Scenario Outline: Malformed start values
    When I search the hub "Outpatient Clinic", type "ELECTRIC_BIKE", start "<value>", duration 60 minutes
    Then the response status is 422
    And the error lists field "start"

    Examples:
      | value                 |
      | 2026-12-15T14:00:00   |
      | 2026-12-15 14:00      |
      | tomorrow              |
      | NOW                   |
      | 14:00                 |
      | 2026-13-45T25:61:00Z  |
      | 1765807200            |
      |                       |

  @REQ_WW-29 @AC5 @TEST_TBD-new-split-of-WW-44-AC5
  Scenario: A start with an offset is compared as an instant
    When I search the hub "Outpatient Clinic", type "ELECTRIC_BIKE", start "2026-12-15T15:00:00+01:00", duration 60 minutes
    Then the resolved interval is from "2026-12-15T14:00:00Z" to "2026-12-15T15:00:00Z"

  @REQ_WW-29 @AC5 @TEST_TBD-new-split-of-WW-44-AC5
  Scenario Outline: Hub and type shape errors are validation errors, not "not found"
    When I search the hub "<hub>", type "<type>", start "2026-12-15T14:00:00Z", duration 60 minutes
    Then the response status is 422
    And the error lists field "<field>"

    Examples:
      | hub          | type                                  | field  |
      | not-a-uuid   | ELECTRIC_BIKE                         | hubId  |
      |              | ELECTRIC_BIKE                         | hubId  |
      | Outpatient Clinic | (missing)                        | type   |
      | Outpatient Clinic | electric bike                    | type   |
      | Outpatient Clinic | ELECTRIC_BIKE_WITH_A_VERY_LONG_NAME_OVER_32 | type |
      | Outpatient Clinic | ELECTRIC-BIKE                    | type   |

  @REQ_WW-29 @AC5 @critical @TEST_TBD-new-split-of-WW-44-AC5
  Scenario: Several wrong fields are all reported together and nothing is searched
    When I search with hub "not-a-uuid", type "bad type", start "yesterday", duration 500 minutes
    Then the response status is 422
    And the error lists fields "hubId", "type", "start" and "durationMinutes"
    And no search was run
    And the number of bookings in the system is unchanged

  @REQ_WW-29 @AC5 @TEST_TBD-new-split-of-WW-44-AC5
  Scenario: Every required parameter is required
    When I search with only the parameter "hubId"
    Then the response status is 422
    And the error lists fields "type", "start" and "durationMinutes"

  @REQ_WW-29 @AC5 @pending_po @TEST_TBD-new-split-of-WW-44-AC5
  # Spec.md RQ-07: code for a too-long duration is MAX_DURATION or VALIDATION_FAILED; WW-30 AC2 (Test WW-109) uses MAX_DURATION. Until decided the code is not asserted, only the status, the field and the Problem Details shape.
  Scenario: A duration over the maximum is a Problem Details body with a field list
    When I search the hub "Outpatient Clinic", type "ELECTRIC_BIKE", start "2026-12-15T14:00:00Z", duration 121 minutes
    Then the response is of type "application/problem+json"
    And the error has a top-level "code"
    And the error lists field "durationMinutes" with a text message

  @REQ_WW-29 @AC5 @TEST_TBD-new-split-of-WW-44-AC5
  Scenario: The maximum duration follows the organization rule
    Given the organization "Hospital da Ria" has a maximum booking duration of 45 minutes
    When I search the hub "Outpatient Clinic", type "ELECTRIC_BIKE", start "2026-12-15T14:00:00Z", duration 45 minutes
    Then the response status is 200
    When I search the hub "Outpatient Clinic", type "ELECTRIC_BIKE", start "2026-12-15T14:00:00Z", duration 46 minutes
    Then the response status is 422
    And the error lists field "durationMinutes"

  @REQ_WW-29 @AC5 @TEST_TBD-new-split-of-WW-44-AC5
  Scenario: Check order when several rules apply: 422 before 404
    When I search the hub "North Depot", type "ELECTRIC_BIKE", start "2026-12-15T14:00:00Z", duration 500 minutes
    Then the response status is 422
    And the error lists field "durationMinutes"

  # =================================================================================================================
  # AC6 - other organizations' vehicles and hubs never appear
  # =================================================================================================================

  @REQ_WW-29 @AC6 @critical @isolation @TEST_TBD-new-split-of-WW-44-AC6
  Scenario: A hub of another organization is not found, identically to a random id
    Given "North Depot" of "Camara de Vale Verde" holds the vehicle "NV-1" of type "ELECTRIC_BIKE", AVAILABLE, active, battery 90, fresh reading
    When I search the hub "North Depot", type "ELECTRIC_BIKE", start "2026-12-15T14:00:00Z", duration 60 minutes
    Then the response status is 404
    And the error code is "HUB_NOT_FOUND"
    And the response body does not mention "North Depot", "Camara de Vale Verde" or "NV-1"
    And the body equals the body of a search for a random unknown hub id except for the "instance" field and the echoed id

  @REQ_WW-29 @AC6 @critical @isolation @TEST_TBD-new-split-of-WW-44-AC6
  Scenario: Same type, same identifiers, same time: only my organization's vehicles influence the result
    Given "Outpatient Clinic" holds the vehicle "EB-1" of type "ELECTRIC_BIKE", AVAILABLE, active, battery 80, fresh reading
    And "North Depot" of "Camara de Vale Verde" holds the vehicle "EB-1" of type "ELECTRIC_BIKE", AVAILABLE, active, battery 15, fresh reading
    And the vehicle "EB-1" of "Camara de Vale Verde" has a CONFIRMED booking from "2026-12-15T14:00:00Z" to "2026-12-15T15:00:00Z"
    When I search the hub "Outpatient Clinic", type "ELECTRIC_BIKE", start "2026-12-15T14:00:00Z", duration 60 minutes
    Then the listed vehicles are exactly "EB-1" of "Hospital da Ria" with battery 80 percent

  @REQ_WW-29 @AC6 @critical @isolation @TEST_TBD-new-split-of-WW-44-AC6
  Scenario: Alternatives never name another organization's hub or count its vehicles
    Given "Outpatient Clinic" has no bookable ELECTRIC_BIKE for "2026-12-15T14:00:00Z" for 60 minutes
    And "North Depot" of "Camara de Vale Verde" holds 5 bookable ELECTRIC_BIKEs at 100 m from "Outpatient Clinic"
    And "Main Building" of "Hospital da Ria" holds 1 bookable ELECTRIC_BIKE
    When I search the hub "Outpatient Clinic", type "ELECTRIC_BIKE", start "2026-12-15T14:00:00Z", duration 60 minutes
    Then the suggested other hubs are exactly "Main Building" with vehicle count 1
    And the response body does not mention "North Depot"

  @REQ_WW-29 @AC6 @isolation @TEST_TBD-new-split-of-WW-44-AC6
  Scenario: The next free start is computed from my organization's bookings only
    Given "Outpatient Clinic" has one ELECTRIC_BIKE "EB-1" booked from "2026-12-15T14:00:00Z" to "2026-12-15T15:00:00Z"
    And "Camara de Vale Verde" has bookings that end at "2026-12-15T14:20:00Z"
    When I search the hub "Outpatient Clinic", type "ELECTRIC_BIKE", start "2026-12-15T14:00:00Z", duration 60 minutes
    Then the suggested next free start is from "2026-12-15T15:10:00Z" to "2026-12-15T16:10:00Z"

  @REQ_WW-29 @AC6 @isolation @TEST_TBD-new-split-of-WW-44-AC6
  Scenario: The organization of the request comes from the caller, never from a parameter
    When I search the hub "Outpatient Clinic", type "ELECTRIC_BIKE", start "2026-12-15T14:00:00Z", duration 60 minutes with the extra parameters "organizationId=<Camara de Vale Verde id>" and "departmentId=<other department id>"
    Then the result is identical to the search without the extra parameters

  @REQ_WW-29 @AC6 @critical @isolation @TEST_TBD-new-split-of-WW-44-AC6
  # XD-16: row-level security is the safety net. Needs a database role without BYPASSRLS (see concurrency-and-isolation.md I-2).
  Scenario: With no tenant scope bound, the availability query reads no vehicle, booking or hub rows
    Given the availability query runs as a non-BYPASSRLS database user with no tenant scope
    When the query is evaluated for "Outpatient Clinic" and type "ELECTRIC_BIKE"
    Then it reads zero vehicle rows, zero booking rows and zero hub rows

  @REQ_WW-29 @AC6 @isolation @TEST_TBD-new-split-of-WW-44-AC6
  Scenario: Two organizations searching the same parameters at the same moment each get only their own data
    Given "Outpatient Clinic" holds the vehicle "EB-A" and "North Depot" of "Camara de Vale Verde" holds the vehicle "EB-B", both ELECTRIC_BIKE, AVAILABLE, active, battery 80, fresh reading
    When the employee "Marta" and the employee "Rui-B" each search their own hub with the same type, start and duration
    Then "Marta" sees only "EB-A" and "Rui-B" sees only "EB-B"

  @REQ_WW-29 @AC6 @isolation @TEST_TBD-new-split-of-WW-44-AC6
  Scenario: A client manager or a fleet manager of the operator cannot use the employee search
    Given I am signed in as a client manager of "Hospital da Ria"
    When I search the hub "Outpatient Clinic", type "ELECTRIC_BIKE", start "2026-12-15T14:00:00Z", duration 60 minutes
    Then the response status is 403
    And the error code is "ACCESS_DENIED"

  # =================================================================================================================
  # Access (derived from XD-14 and the contract: 401 / 403 / no department)
  # =================================================================================================================

  @REQ_WW-29 @AC6 @derived @pending_po @TEST_TBD-new-split-of-WW-44-AC6
  # RQ-10: the role gate is an engineering recommendation. Jira says "an employee" only.
  Scenario Outline: Authentication and role matrix of the search
    Given I am <caller>
    When I search the hub "Outpatient Clinic", type "ELECTRIC_BIKE", start "2026-12-15T14:00:00Z", duration 60 minutes
    Then the response status is <status>

    Examples:
      | caller                                                   | status |
      | not signed in                                            | 401    |
      | signed in as a technician                                | 403    |
      | signed in as a fleet manager                             | 403    |
      | signed in as an employee with no booking department      | 403    |
      | signed in as the employee "Marta" of "Rehabilitation"    | 200    |

  @REQ_WW-29 @AC6 @derived @TEST_TBD-new-split-of-WW-44-AC6
  Scenario: An employee of a department sees only what her own department may use
    Given the department "Pediatrics" of "Hospital da Ria" may use only "CARGO_BIKE"
    And "Outpatient Clinic" holds an ELECTRIC_BIKE "EB-1" and a CARGO_BIKE "CB-1", both AVAILABLE, active, battery 80, fresh reading
    When the employee "Ana" of "Pediatrics" searches type "ELECTRIC_BIKE" and then type "CARGO_BIKE" for "2026-12-15T14:00:00Z", 60 minutes
    Then the first search lists none with reason "NO_VEHICLE_AVAILABLE" and no alternatives
    And the second search lists exactly "CB-1"

  # =================================================================================================================
  # The search is advice (FR-016): headers, no write, no lock
  # =================================================================================================================

  @REQ_WW-29 @derived @TEST_TBD-new-split-of-WW-44-ADVISORY
  Scenario: The response is not cacheable and the search writes nothing
    Given "Outpatient Clinic" holds the vehicle "EB-1" of type "ELECTRIC_BIKE", AVAILABLE, active, battery 80, fresh reading
    When I search the hub "Outpatient Clinic", type "ELECTRIC_BIKE", start "2026-12-15T14:00:00Z", duration 60 minutes
    Then the response has the header "Cache-Control" with the value "no-store"
    And the response has no "ETag" header
    And the rows of bookings, vehicles, departments, quotas and audit events are byte-for-byte unchanged

  @REQ_WW-29 @derived @TEST_TBD-new-split-of-WW-44-ADVISORY
  Scenario: Repeating the same search without a change gives the same list
    Given "Outpatient Clinic" holds three bookable vehicles
    When I search the same four parameters twice
    Then both responses list the same vehicles in the same order
    And only "evaluatedAt" may differ

  @REQ_WW-29 @derived @TEST_TBD-new-split-of-WW-44-ADVISORY
  Scenario: Unknown extra parameters are ignored
    When I search the hub "Outpatient Clinic", type "ELECTRIC_BIKE", start "2026-12-15T14:00:00Z", duration 60 minutes with the extra parameter "colour=red"
    Then the response status is 200
