# Status: Draft / Pending independent approval. Designed, not executed, not approved.
@REQ_WW-87
Feature: Start a trip, from a booking or as an immediate use, with a deposit hold (US18)
  As an employee at a hub
  I want to start my trip and have a refundable deposit held first
  So that I only ride when the deposit is held, and nothing is charged twice

  # Independent test design (D16), 2026-12-13. Designed, NOT executed, NOT approved. Nothing here is a result.
  # Written from: Jira WW-87 (AC1-AC8), umbrella Xray Test WW-94, Product Specification BR4, BR5, BR8, BR12, BR14, BR15, BR19, BR20, BR21,
  # BR22, FR-U3, FR-P1, FR-O3, SLO7, decisions D-02, D-03, D-05, D-08, D-16, P-3, P-4, P-5 (recorded in PR #80, NOT merged), XD-09, XD-11,
  # XD-13, XD-14, XD-16 (PR #102 proposals), and the PUBLIC contracts in specs/WW-87-start-use/contracts/ (status codes, codes, ports).
  # Not read: plan, research, data-model, test-strategy, tasks, quickstart, handoff, review-questions.
  # Every expected result must hold for ANY correct implementation. Where Jira or the Product Specification is silent the scenario is
  # tagged @pending_po or @pending_afonso and the open point is in README.md (finding F-nn).
  #
  # LAYER TAGS (a scenario carries exactly one of the first three; @e2e is separate)
  #   @behaviour           Production behaviour. The oracle comes from the requirements and holds against ANY payment provider
  #                        behind the application (stub or real). It is executed against the HTTP stub in CI (Layer 2) and,
  #                        for the subset also tagged @testmode, against Stripe test mode (Layer 3).
  #   @stub                Needs failure injection or the stub's request log (timeouts, lost responses, resets, 5xx, 409, 429, counters).
  #                        Valid only against the HTTP stub of Stripe's API. Proves OUR handling, not Stripe's behaviour.
  #   @testmode            Opt-in, Stripe test mode, test keys only, a person runs it, NEVER executed in default CI, never designed to
  #                        run now. Always also @provider_dependent.
  #   @provider_dependent  The expected result depends on how the provider really behaves: "provider-dependent: verify in test mode".
  #   @e2e                 Browser flow with accessibility check (acceptance evidence layer, with the recorded test-mode run).
  # OTHER TAGS: @critical @concurrency @isolation @restart @pending_po @pending_afonso @needs_WW-30 @needs_WW-88 @needs_WW-31 @needs_WW-33
  #
  # XRAY. Umbrella WW-94 holds 6 approved items for 8 ACs. It must be split before implementation. Proposed split (README): one Test per tag
  #   @TEST_TBD-new-split-of-WW-94-AC1 ... -AC7, -AC8a (refusal), -AC8b (timeout), -AC8c (reconciliation), -X (cross-cutting races,
  #   restart and SLO7). No Xray key is invented: WW-94 stays the only existing key.
  #
  # STEP VOCABULARY. The only existing step file (vehicle-registration.feature) has no step for bookings, trips, ledger or provider.
  # Steps below are new and described in README "Step vocabulary". Terms:
  #   "the ledger"    the department deposit ledger, read from COMMITTED data through an independent connection.
  #   ledger status   PENDING is official (Jira AC8). The settled statuses are NOT defined by any source (finding F-07); the steps say
  #                   "recorded as accepted | refused | closed | released" and the implementation maps them.
  #   "funds held"    the provider reports an uncaptured authorization for the trip (a hold, not a charge). Provider-neutral step.
  #   "active trip"   a trip IN_PROGRESS. An attempt that did not reach IN_PROGRESS is NOT a trip (finding F-12).
  # Data are synthetic. Identifiers WW-TEST-87nn are unique to this file. No real card, key or credential appears anywhere.

  Background:
    Given the clock is fixed at "2026-12-14T14:00:00Z"
    And organization "Org-A" has the rules "no-show 15 minutes, minimum battery 20 percent, maximum duration 120 minutes, turnaround 10 minutes, deposit 10.00 EUR, telemetry staleness limit 300 seconds"
    And organization "Org-A" has hub "North" of capacity 10 holding 10 vehicles and hub "South" of capacity 10 holding 3 vehicles
    And department "Rehabilitation" of "Org-A" has quota 3
    And employees "marta" and "rui" belong to department "Rehabilitation" of "Org-A"
    And organization "Org-B" has an employee "ines", a hub "B-Central" and a vehicle "WW-TEST-8790" of type "ELECTRIC_BIKE" at "B-Central"
    And vehicle "WW-TEST-8701" of type "ELECTRIC_BIKE" is active, "AVAILABLE", at hub "North", with battery 80 percent measured "10 seconds ago"
    And marta has a "CONFIRMED" booking "B1" for "WW-TEST-8701" at hub "North" from "2026-12-14T14:00:00Z" to "2026-12-14T16:00:00Z"
    And the payment provider accepts every deposit hold

  # ===========================================================================================================================
  # AC1 - confirmed booking, start time reached: hold first, then the trip is active
  # ===========================================================================================================================

  @behaviour @critical @TEST_TBD-new-split-of-WW-94-AC1 @AC1 @FR-U3 @BR12 @D-16
  Scenario: [A1.01] Starting a confirmed booking at its start time holds the deposit and then activates the trip
    When marta starts booking "B1"
    Then the response status is 201
    And booking "B1" has an active trip with vehicle "WW-TEST-8701" and "vehicleSwapped" false
    And the ledger holds exactly 1 entry of kind "DEPOSIT_HOLD" for booking "B1", recorded as accepted, for 10.00 EUR
    And the provider reports funds held for 1 deposit of booking "B1"
    And booking "B1" has status "STARTED"
    And vehicle "WW-TEST-8701" has state "IN_USE" and no current hub
    And hub "North" holds 9 vehicles
    And the response does not mention any provider identifier or provider message

  @stub @critical @TEST_TBD-new-split-of-WW-94-AC1 @AC1 @BR14
  Scenario: [A1.02] The ledger intent is committed before the provider is called, and the trip is activated only after the provider answered
    Given the provider stub records, for every request it receives, whether a ledger entry of kind "DEPOSIT_HOLD" for that trip was already committed and not yet settled
    When marta starts booking "B1"
    Then the response status is 201
    And for every request the stub received for the deposit of booking "B1" a ledger entry for that trip was already committed
    And the commit time of the active trip is later than the time the provider accepted the hold

  @stub @concurrency @critical @TEST_TBD-new-split-of-WW-94-AC1 @AC1 @D-16
  Scenario: [A1.03] While the provider has not answered, no trip is active and the vehicle is untouched
    Given the provider stub holds the answer to the deposit hold of booking "B1" until released
    When marta starts booking "B1" and the request is in flight
    Then no trip of booking "B1" is active
    And booking "B1" has status "CONFIRMED"
    And vehicle "WW-TEST-8701" has state "RESERVED" or "AVAILABLE" and current hub "North"
    And hub "North" holds 10 vehicles
    When the stub releases the answer "accepted"
    Then the response status is 201
    And booking "B1" has an active trip

  @stub @concurrency @critical @TEST_TBD-new-split-of-WW-94-AC1 @AC1 @D-16
  Scenario: [A1.04] A trip is never observable as active while its hold is not recorded as accepted
    Given the provider stub answers the deposit hold of booking "B1" after a random delay of 0 to 200 ms with a fixed seed "87001"
    When a reader polls the committed data every 5 ms while marta starts booking "B1"
    Then in no poll was a trip of booking "B1" active while the ledger entry of that trip was not recorded as accepted
    And in no poll was vehicle "WW-TEST-8701" "IN_USE" while booking "B1" had no active trip

  @behaviour @TEST_TBD-new-split-of-WW-94-AC1 @AC1 @AC7 @FR-O3
  Scenario: [A1.05] A start is accepted when the vehicle is still AVAILABLE because the window tick has not run yet
    Given the booking window of "B1" is open but the clock job has not run, so vehicle "WW-TEST-8701" is "AVAILABLE"
    When marta starts booking "B1"
    Then the response status is 201
    And vehicle "WW-TEST-8701" has state "IN_USE" and no current hub

  @behaviour @TEST_TBD-new-split-of-WW-94-AC1 @AC1 @BR21
  Scenario Outline: [A1.06] Start window boundaries, half-open at the no-show deadline
    Given the clock is fixed at "<now>"
    When marta starts booking "B1"
    Then the response status is <status>
    And the error code is "<code>"
    And booking "B1" has status "<booking>"
    And the ledger holds <entries> entries of kind "DEPOSIT_HOLD" for booking "B1"

    Examples: before the window and inside it
      | now                  | status | code                  | booking   | entries |
      | 2026-12-14T13:59:59Z | 409    | START_WINDOW_NOT_OPEN | CONFIRMED | 0       |
      | 2026-12-14T14:00:00Z | 201    |                       | STARTED   | 1       |
      | 2026-12-14T14:14:59Z | 201    |                       | STARTED   | 1       |

    # QA review 2026-12-18: the refused start does not change the booking; the clock job releases it (A6.01). Asserting
    # "RELEASED" here made the oracle depend on whether the job had already run.
    Examples: the exact deadline instant (Jira says "15 minutes after its start time is released"; PO-approved XD-09: min(start + no-show, end))
      | now                  | status | code             | booking   | entries |
      | 2026-12-14T14:15:00Z | 409    | BOOKING_RELEASED | CONFIRMED | 0       |

  @behaviour @TEST_TBD-new-split-of-WW-94-AC1 @AC1 @AC6 @XD-09
  Scenario: [A1.07] A booking shorter than the no-show limit cannot be started after it ended
    Given marta has a "CONFIRMED" booking "B2" for "WW-TEST-8702" at hub "North" from "2026-12-14T14:00:00Z" to "2026-12-14T14:10:00Z"
    And the clock is fixed at "2026-12-14T14:12:00Z"
    When marta starts booking "B2"
    # PO-approved XD-09: the stored deadline is min(start + no-show, end).
    Then the response status is 409
    And the ledger holds 0 entries of kind "DEPOSIT_HOLD" for booking "B2"

  @behaviour @TEST_TBD-new-split-of-WW-94-AC1 @AC1
  Scenario Outline: [A1.08] A cancelled booking cannot be started
    Given booking "B1" has status "<state>"
    When marta starts booking "B1"
    Then the response status is 409
    And the error code is "<code>"
    And the ledger holds 0 entries of kind "DEPOSIT_HOLD" for booking "B1"
    And the provider received 0 requests

    Examples:
      | state     | code                |
      | CANCELLED | BOOKING_CANCELLED   |
      | RELEASED  | BOOKING_RELEASED    |

  @behaviour @TEST_TBD-new-split-of-WW-94-AC1 @AC1 @BR19 @BR15 @pending_po @XD-08
  Scenario: [A1.09] The deposit is attributed to the department of the booking, not to a department the employee moved to later
    Given employee "marta" is moved to department "Oncology" of "Org-A" after booking "B1" was accepted
    When marta starts booking "B1"
    Then the response status is 201
    And the ledger entry of kind "DEPOSIT_HOLD" for booking "B1" is attributed to department "Rehabilitation"

  @behaviour @TEST_TBD-new-split-of-WW-94-AC1 @AC1 @BR12
  Scenario: [A1.10] The amount held is the organization deposit and is not changed by a rule edit made during the start
    Given the provider stub holds the answer to the deposit hold of booking "B1" until released
    And marta starts booking "B1" and the request is in flight
    When the organization deposit is changed to 25.00 EUR
    And the stub releases the answer "accepted"
    Then the response status is 201
    And the ledger entry of kind "DEPOSIT_HOLD" for booking "B1" is for 10.00 EUR
    And the provider reports funds held of 10.00 EUR for booking "B1"

  @behaviour @TEST_TBD-new-split-of-WW-94-AC1 @AC1 @AC5 @isolation
  Scenario Outline: [A1.11] Only an employee may start a trip
    Given a user "<user>" with role "<role>" in "<org>"
    When "<user>" starts booking "B1"
    Then the response status is <status>
    And the error code is "<code>"
    And no state changed: booking "B1" is "CONFIRMED", the ledger is empty and the provider received 0 requests

    Examples:
      | user  | role            | org   | status | code             |
      | sofia | CLIENT_MANAGER  | Org-A | 403    | ACCESS_DENIED    |
      | joao  | FLEET_MANAGER   | Org-A | 403    | ACCESS_DENIED    |
      | tiago | TECHNICIAN      | Org-A | 403    | ACCESS_DENIED    |
      | admin | ADMIN           | Org-A | 403    | ACCESS_DENIED    |

  @behaviour @TEST_TBD-new-split-of-WW-94-AC1 @AC1
  Scenario: [A1.12] An unauthenticated request is refused
    When an unauthenticated client starts booking "B1"
    Then the response status is 401
    And the provider received 0 requests

  @behaviour @TEST_TBD-new-split-of-WW-94-AC1 @AC1 @F-13
  Scenario: [A1.13] An employee who already has an active trip starts a second booking
    Given marta has an active trip with vehicle "WW-TEST-8703"
    And marta has a "CONFIRMED" booking "B3" for "WW-TEST-8701" at hub "North" from "2026-12-14T14:00:00Z" to "2026-12-14T15:00:00Z"
    When marta starts booking "B3"
    # Q-23/F-13: an employee can have only one active trip, including an overdue trip.
    Then the response status is 409
    And booking "B3" remains "CONFIRMED"
    And the ledger holds 0 entries of kind "DEPOSIT_HOLD" for booking "B3"

  # ===========================================================================================================================
  # AC2 - battery, telemetry, availability at start; substitution; no alternative
  # ===========================================================================================================================

  @behaviour @critical @TEST_TBD-new-split-of-WW-94-AC2 @AC2 @BR4 @D-02
  Scenario Outline: [A2.01] Battery boundary at start with no alternative vehicle (19 refused, 20 accepted)
    Given the latest telemetry of vehicle "WW-TEST-8701" is <battery> percent measured "10 seconds ago"
    And no other vehicle is free at hub "North" for booking "B1"
    When marta starts booking "B1"
    Then the response status is <status>
    And the error code is "<code>"
    And the ledger holds <entries> entries of kind "DEPOSIT_HOLD" for booking "B1"
    And the provider received <calls> deposit requests

    Examples:
      | battery | status | code                | entries | calls |
      | 0       | 409    | VEHICLE_UNAVAILABLE | 0       | 0     |
      | 19      | 409    | VEHICLE_UNAVAILABLE | 0       | 0     |
      | 20      | 201    |                     | 1       | >= 1  |
      | 21      | 201    |                     | 1       | >= 1  |
      | 100     | 201    |                     | 1       | >= 1  |

  @behaviour @critical @TEST_TBD-new-split-of-WW-94-AC2 @AC2 @BR4 @BR5 @D-02 @P-3
  Scenario Outline: [A2.02] Unknown or stale telemetry counts as insufficient battery
    Given the latest telemetry of vehicle "WW-TEST-8701" is <reading>
    And no other vehicle is free at hub "North" for booking "B1"
    When marta starts booking "B1"
    Then the response status is <status>
    And the error code is "<code>"
    And the ledger holds <entries> entries of kind "DEPOSIT_HOLD" for booking "B1"

    Examples: telemetry states
      | reading                                          | status | code                | entries |
      | missing (the vehicle never reported)             | 409    | VEHICLE_UNAVAILABLE | 0      |
      | 80 percent measured "301 seconds ago"            | 409    | VEHICLE_UNAVAILABLE | 0      |
      | 80 percent measured "3600 seconds ago"           | 409    | VEHICLE_UNAVAILABLE | 0      |
      | 80 percent measured "299 seconds ago"            | 201    |                     | 1      |

    Examples: exactly at the limit is fresh (Q-23/F-06)
      | reading                                          | status | code                | entries |
      | 80 percent measured "300 seconds ago"            | 201    |                     | 1      |

  @behaviour @TEST_TBD-new-split-of-WW-94-AC2 @AC2 @BR4 @BR5
  Scenario: [A2.03] Fresh low battery is evaluated on live data, not on the value known when the booking was made
    Given vehicle "WW-TEST-8701" had battery 85 percent when booking "B1" was accepted
    And the latest telemetry of vehicle "WW-TEST-8701" is now 15 percent measured "5 seconds ago"
    And no other vehicle is free at hub "North" for booking "B1"
    When marta starts booking "B1"
    Then the response status is 409
    And the error code is "VEHICLE_UNAVAILABLE"

  @behaviour @critical @TEST_TBD-new-split-of-WW-94-AC2 @AC2 @BR20 @D-17
  Scenario: [A2.04] A low-battery vehicle is replaced by an eligible equivalent and the start continues
    Given the latest telemetry of vehicle "WW-TEST-8701" is 19 percent measured "10 seconds ago"
    And vehicle "WW-TEST-8702" of type "ELECTRIC_BIKE" is active, "AVAILABLE", at hub "North", with battery 60 percent measured "10 seconds ago"
    When marta starts booking "B1"
    Then the response status is 201
    And booking "B1" has an active trip with vehicle "WW-TEST-8702" and "vehicleSwapped" true
    And vehicle "WW-TEST-8702" has state "IN_USE" and no current hub
    And vehicle "WW-TEST-8701" is not "IN_USE", is at hub "North" and is not reserved for booking "B1"
    And the ledger holds exactly 1 entry of kind "DEPOSIT_HOLD" for booking "B1"
    And hub "North" holds 9 vehicles

  @behaviour @TEST_TBD-new-split-of-WW-94-AC2 @AC2 @BR20 @F-09
  Scenario: [A2.05] Among several eligible equivalents the shared BR20 selector chooses the best-ranked vehicle
    Given the latest telemetry of vehicle "WW-TEST-8701" is 10 percent measured "10 seconds ago"
    And vehicles "WW-TEST-8702" with battery 45 percent and "WW-TEST-8703" with battery 90 percent are eligible equivalents with no other booking
    When marta starts booking "B1"
    # Q-23/F-09: below 60 minutes slack is primary; at/above 60 minutes battery is primary, then actual slack.
    Then booking "B1" has an active trip with vehicle "WW-TEST-8703"

  @behaviour @critical @TEST_TBD-new-split-of-WW-94-AC2 @AC2 @BR4 @BR5 @D-17
  # QA review 2026-12-18: the row "is not allowed for department" was removed. PO decision Q-13 (decisions.md): an
  # equivalent vehicle matches organization, hub and type, active and not in maintenance, with no department vehicle-type
  # restriction (department restrictions are outside the MVP, WW-244).
  Scenario Outline: [A2.06] A vehicle that fails one eligibility condition is never swapped in
    Given the latest telemetry of vehicle "WW-TEST-8701" is 10 percent measured "10 seconds ago"
    And the only other vehicle is "WW-TEST-8702", which <defect>
    When marta starts booking "B1"
    Then the response status is 409
    And the error code is "VEHICLE_UNAVAILABLE"
    And no active trip exists for booking "B1"
    And the ledger holds 0 entries of kind "DEPOSIT_HOLD" for booking "B1"
    And the provider received 0 requests
    And booking "B1" has status "CONFIRMED"

    Examples:
      | defect                                                                         |
      | is at hub "South" instead of "North"                                           |
      | is of type "CARGO_BIKE" instead of "ELECTRIC_BIKE"                             |
      | belongs to "Org-B"                                                             |
      | is inactive                                                                    |
      | is in state "MAINTENANCE"                                                      |
      | is in state "RETIRED"                                                          |
      | is in state "IN_USE" because the previous trip has not been returned           |
      | is in transit between hubs and has no current hub                              |
      | has battery 19 percent measured "10 seconds ago"                               |
      | has no telemetry                                                               |
      | has battery 80 percent measured "301 seconds ago"                              |
      | is reserved for another booking whose window is open                           |
      | has another confirmed booking overlapping "14:00" to "16:00"                   |
      | has another booking ending at "14:09" (turnaround buffer of 10 minutes)        |

  @behaviour @TEST_TBD-new-split-of-WW-94-AC2 @AC2 @BR22
  Scenario: [A2.07] An equivalent whose previous booking ended exactly one turnaround buffer before the start is eligible
    Given the latest telemetry of vehicle "WW-TEST-8701" is 10 percent measured "10 seconds ago"
    And vehicle "WW-TEST-8702" is eligible and has a booking ending at "2026-12-14T13:50:00Z"
    When marta starts booking "B1"
    Then booking "B1" has an active trip with vehicle "WW-TEST-8702"

  @behaviour @critical @TEST_TBD-new-split-of-WW-94-AC2 @AC2 @D-05 @AC2-not-returned
  Scenario Outline: [A2.08] The assigned vehicle is not at the booking hub (not returned yet, in transit, other hub)
    Given vehicle "WW-TEST-8701" <situation>
    And no other vehicle is free at hub "North" for booking "B1"
    When marta starts booking "B1"
    Then the response status is 409
    And the error code is "VEHICLE_UNAVAILABLE"
    And vehicle "WW-TEST-8701" keeps its state and its current hub
    And the ledger holds 0 entries of kind "DEPOSIT_HOLD" for booking "B1"

    Examples:
      | situation                                                                          |
      | is "IN_USE" on the previous trip of "rui", which has not been returned             |
      | is "AVAILABLE" with no current hub because a relocation to "North" is in transit   |
      | is "AVAILABLE" at hub "South" after a relocation to "South" completed              |
      | is "MAINTENANCE" after a blocking ticket                                           |

  @behaviour @TEST_TBD-new-split-of-WW-94-AC2 @AC2 @D-05
  Scenario: [A2.09] A vehicle in transit is replaced by an equivalent at the booking hub
    Given vehicle "WW-TEST-8701" is "AVAILABLE" with no current hub because a relocation to "North" is in transit
    And vehicle "WW-TEST-8702" is eligible at hub "North" with battery 70 percent measured "10 seconds ago"
    When marta starts booking "B1"
    Then booking "B1" has an active trip with vehicle "WW-TEST-8702"
    And vehicle "WW-TEST-8701" is still in transit and not "IN_USE"

  @behaviour @critical @concurrency @TEST_TBD-new-split-of-WW-94-AC2 @AC2
  Scenario: [A2.10] Two starts competing for the only spare vehicle: exactly one gets it
    Given the latest telemetry of vehicle "WW-TEST-8701" is 10 percent
    And the latest telemetry of vehicle "WW-TEST-8711" is 10 percent and "rui" has a "CONFIRMED" booking "B4" for it from "14:00" to "16:00" at hub "North"
    And exactly one eligible vehicle "WW-TEST-8702" is free for both bookings
    When marta starts "B1" and rui starts "B4" at the same instant, synchronised by a barrier
    Then exactly 1 of the two responses is 201
    And the other response is 409 with code "VEHICLE_UNAVAILABLE" and left no ledger entry and no provider request
    And vehicle "WW-TEST-8702" is "IN_USE" for exactly one trip
    And the provider reports funds held for exactly 1 deposit in total

  @behaviour @TEST_TBD-new-split-of-WW-94-AC2 @AC2 @D-02
  Scenario: [A2.11] A refused start for lack of vehicle leaves the booking usable for a later retry in the window
    Given the latest telemetry of vehicle "WW-TEST-8701" is 15 percent
    And no other vehicle is free at hub "North" for booking "B1"
    And marta starts booking "B1" and receives 409 "VEHICLE_UNAVAILABLE"
    When the latest telemetry of vehicle "WW-TEST-8701" becomes 25 percent at "2026-12-14T14:05:00Z" and marta starts booking "B1" at that time
    Then the response status is 201
    And the ledger holds exactly 1 entry of kind "DEPOSIT_HOLD" for booking "B1"

  # QA review 2026-12-18: no longer @pending_po. PO Q-23 item 2: hard safety conditions (a blocking ticket) are rechecked at activation.
  @behaviour @TEST_TBD-new-split-of-WW-94-AC2 @AC2 @AC8 @F-10
  Scenario: [A2.12] The vehicle becomes unusable after the hold was accepted and before activation
    Given the provider stub holds the answer to the deposit hold of booking "B1" until released
    And marta starts booking "B1" and the request is in flight
    And a blocking maintenance ticket is opened for vehicle "WW-TEST-8701", which becomes "MAINTENANCE"
    And no other vehicle is free at hub "North" for booking "B1"
    When the stub releases the answer "accepted"
    Then no trip of booking "B1" is active
    And vehicle "WW-TEST-8701" is "MAINTENANCE" and never "IN_USE"
    And the provider reports funds held for 0 deposits of booking "B1" once reconciliation has run
    And the response status is 409
    # The code in this case (VEHICLE_UNAVAILABLE vs PAYMENT_PENDING) is not stated anywhere. Only the safety outcome is asserted.

  @behaviour @TEST_TBD-new-split-of-WW-94-AC2 @AC2 @F-10
  Scenario: [A2.13] Battery drops after the hold was accepted and before activation
    Given the provider stub holds the answer to the deposit hold of booking "B1" until released
    And marta starts booking "B1" and the request is in flight
    And the latest telemetry of vehicle "WW-TEST-8701" becomes 12 percent
    And no other vehicle is free at hub "North" for booking "B1"
    When the stub releases the answer "accepted"
    # Q-23/F-10: battery and freshness are checked immediately before requesting the hold. A later battery drop alone does not refuse the trip; hard safety, authorization and lifecycle conditions remain mandatory at activation.
    Then booking "B1" has an active trip with a hold recorded as accepted
    And no vehicle is "IN_USE" without an active trip

  @behaviour @TEST_TBD-new-split-of-WW-94-AC8a @AC2 @AC8
  Scenario: [A2.14] A refused swap-in start leaves every vehicle's state consistent
    Given the latest telemetry of vehicle "WW-TEST-8701" is 10 percent
    And vehicle "WW-TEST-8702" is eligible at hub "North"
    And the payment provider refuses every deposit hold
    When marta starts booking "B1"
    Then the response status is 409
    And the error code is "PAYMENT_REFUSED"
    And no vehicle is "IN_USE"
    And every "RESERVED" vehicle is reserved for exactly one "CONFIRMED" booking whose window is open
    And hub "North" holds 10 vehicles

  # ===========================================================================================================================
  # AC3 - immediate use without a booking (booking and trip created together)
  # ===========================================================================================================================

  @behaviour @critical @TEST_TBD-new-split-of-WW-94-AC3 @AC3 @BR8 @FR-U3
  Scenario: [A3.01] An immediate use creates a booking from now for the requested duration and starts it
    Given marta has no booking
    When marta starts an immediate use at hub "North" of type "ELECTRIC_BIKE" for 30 minutes with idempotency key "00000000-0000-4000-8000-000000000001"
    Then the response status is 201
    And exactly 1 new booking exists for marta, with start "2026-12-14T14:00:00Z" and end "2026-12-14T14:30:00Z", status "STARTED"
    And that booking has an active trip
    And the ledger holds exactly 1 entry of kind "DEPOSIT_HOLD" for that booking, for 10.00 EUR
    And a vehicle at hub "North" of type "ELECTRIC_BIKE" is "IN_USE" with no current hub and hub "North" holds 9 vehicles

  @behaviour @TEST_TBD-new-split-of-WW-94-AC3 @AC3 @BR8
  Scenario Outline: [A3.02] Immediate use duration boundaries against the organization maximum (120 minutes)
    When marta starts an immediate use at hub "North" of type "ELECTRIC_BIKE" for <minutes> minutes with idempotency key "<key>"
    Then the response status is <status>
    And the error code is "<code>"
    And <bookings> new bookings exist for marta
    And the ledger is <ledger>

    Examples:
      | minutes | key                                  | status | code              | bookings | ledger       |
      | 1       | 00000000-0000-4000-8000-0000000000a1 | 201    |                   | 1        | one entry    |
      | 120     | 00000000-0000-4000-8000-0000000000a2 | 201    |                   | 1        | one entry    |
      | 121     | 00000000-0000-4000-8000-0000000000a3 | 422    | MAX_DURATION      | 0        | empty        |
      | 0       | 00000000-0000-4000-8000-0000000000a4 | 422    | VALIDATION_FAILED | 0        | empty        |
      | -5      | 00000000-0000-4000-8000-0000000000a5 | 422    | VALIDATION_FAILED | 0        | empty        |

  @behaviour @TEST_TBD-new-split-of-WW-94-AC3 @AC3 @BR4 @D-02
  Scenario Outline: [A3.03] The battery rule for "now" applies to immediate use (19 refused, 20 accepted, unknown or stale refused)
    Given every vehicle of type "ELECTRIC_BIKE" at hub "North" has the latest telemetry <reading>
    When marta starts an immediate use at hub "North" of type "ELECTRIC_BIKE" for 30 minutes with idempotency key "<key>"
    Then the response status is <status>
    And <bookings> new bookings exist for marta
    And the ledger is <ledger>
    And the provider received <calls> requests

    Examples:
      | reading                                  | key                                  | status | bookings | ledger    | calls |
      | 19 percent measured "10 seconds ago"     | 00000000-0000-4000-8000-0000000000b1 | 409    | 0        | empty     | 0     |
      | 20 percent measured "10 seconds ago"     | 00000000-0000-4000-8000-0000000000b2 | 201    | 1        | one entry | >= 1  |
      | missing                                  | 00000000-0000-4000-8000-0000000000b3 | 409    | 0        | empty     | 0     |
      | 80 percent measured "301 seconds ago"    | 00000000-0000-4000-8000-0000000000b4 | 409    | 0        | empty     | 0     |

  @behaviour @TEST_TBD-new-split-of-WW-94-AC3 @AC3 @BR22 @needs_WW-30
  Scenario Outline: [A3.04] An immediate use cannot take a vehicle that has a booking inside the requested range plus the turnaround buffer
    Given the only eligible vehicle at hub "North" is "WW-TEST-8701", with a booking of "rui" starting at "<next>"
    When marta starts an immediate use at hub "North" of type "ELECTRIC_BIKE" for 30 minutes with idempotency key "<key>"
    Then the response status is <status>
    And <bookings> new bookings exist for marta

    Examples: the immediate use ends at 14:30, the buffer is 10 minutes
      | next                 | key                                  | status | bookings |
      | 2026-12-14T14:39:00Z | 00000000-0000-4000-8000-0000000000c1 | 409    | 0        |
      | 2026-12-14T14:40:00Z | 00000000-0000-4000-8000-0000000000c2 | 201    | 1        |

  @behaviour @TEST_TBD-new-split-of-WW-94-AC3 @AC3 @needs_WW-30
  Scenario: [A3.05] An immediate use that would exceed the department quota is refused and persists nothing
    Given department "Rehabilitation" has 3 overlapping bookings for "14:00" to "16:00"
    When marta starts an immediate use at hub "North" of type "ELECTRIC_BIKE" for 30 minutes with idempotency key "00000000-0000-4000-8000-0000000000d1"
    Then the response status is 409
    And the error code is "QUOTA_EXCEEDED"
    And the ledger is empty
    And the provider received 0 requests

  @behaviour @TEST_TBD-new-split-of-WW-94-AC3 @AC3 @isolation
  # QA review 2026-12-18: the key format is [A-Za-z0-9_-]{1,64} (contracts/trip-start-api.md, FR-87-09), so "not-a-uuid"
  # is a valid key. The malformed examples now break that format (a space and "!", and one character too many).
  Scenario Outline: [A3.06] Invalid hub or invalid request is refused without any side effect
    When marta starts an immediate use <request>
    Then the response status is <status>
    And the error code is "<code>"
    And 0 new bookings exist and the ledger is empty and the provider received 0 requests

    Examples:
      | request                                                                                              | status | code                |
      | at hub "B-Central" of type "ELECTRIC_BIKE" for 30 minutes with idempotency key "00000000-0000-4000-8000-0000000000e1" | 404    | HUB_NOT_FOUND       |
      | at an unknown hub of type "ELECTRIC_BIKE" for 30 minutes with idempotency key "00000000-0000-4000-8000-0000000000e2"  | 404    | HUB_NOT_FOUND       |
      | at hub "North" of type "SCOOTER" for 30 minutes with idempotency key "00000000-0000-4000-8000-0000000000e3"           | 422    | VALIDATION_FAILED   |
      | at hub "North" of type "ELECTRIC_BIKE" for 30 minutes without an idempotency key                                       | 422    | VALIDATION_FAILED   |
      | at hub "North" of type "ELECTRIC_BIKE" for 30 minutes with idempotency key "not a key!"                                | 422    | VALIDATION_FAILED   |
      | at hub "North" of type "ELECTRIC_BIKE" for 30 minutes with an idempotency key of 65 characters                         | 422    | VALIDATION_FAILED   |

  @behaviour @TEST_TBD-new-split-of-WW-94-AC3 @AC3 @AC4
  Scenario: [A3.07] Repeating an immediate use with the same key returns the same booking and the same trip
    Given marta started an immediate use for 30 minutes with idempotency key "00000000-0000-4000-8000-0000000000f1" and got a trip "T"
    When marta repeats the same request
    Then the response status is 200
    And the response shows the same booking and the same trip "T"
    And marta has exactly 1 booking, 1 active trip and 1 ledger entry of kind "DEPOSIT_HOLD"
    And the provider reports funds held for exactly 1 deposit

  @behaviour @TEST_TBD-new-split-of-WW-94-AC3 @AC3 @AC4
  Scenario: [A3.08] The same key with a different body is refused and creates nothing
    Given marta started an immediate use for 30 minutes with idempotency key "00000000-0000-4000-8000-0000000000f2"
    When marta sends an immediate use for 60 minutes with the same idempotency key
    # QA review 2026-12-18: 409, as in contracts/trip-start-api.md and the WW-30 booking contract (was 422).
    Then the response status is 409
    And the error code is "IDEMPOTENCY_KEY_REUSED"
    And marta still has exactly 1 booking of 30 minutes and 1 ledger entry

  @behaviour @isolation @TEST_TBD-new-split-of-WW-94-AC3 @AC3 @AC5
  Scenario: [A3.09] The same idempotency key used by two employees is two independent requests
    When marta and rui each start an immediate use for 30 minutes at hub "North" with the idempotency key "00000000-0000-4000-8000-0000000000f3"
    Then both responses are 201
    And marta and rui each have their own booking, their own trip and their own ledger entry
    And the provider reports funds held for exactly 2 deposits

  @behaviour @concurrency @critical @TEST_TBD-new-split-of-WW-94-AC3 @AC3 @AC4
  Scenario: [A3.10] 20 simultaneous identical immediate-use requests create one booking, one trip and one hold
    When marta sends 20 identical immediate-use requests with idempotency key "00000000-0000-4000-8000-0000000000f4" at the same instant, synchronised by a barrier
    Then exactly 1 response is 201 and every other response is 200 or 409 "PAYMENT_PENDING"
    And marta has exactly 1 booking, 1 active trip and 1 ledger entry of kind "DEPOSIT_HOLD" once all requests finished
    And the provider reports funds held for exactly 1 deposit

  @behaviour @TEST_TBD-new-split-of-WW-94-AC3 @AC3 @AC8 @Q-06
  Scenario: [A3.11] Immediate use whose deposit is refused cancels the booking and frees its reservation
    Given the payment provider refuses every deposit hold
    When marta starts an immediate use at hub "North" of type "ELECTRIC_BIKE" for 30 minutes with idempotency key "00000000-0000-4000-8000-0000000000f5"
    # PO decision Q-06: immediate-use refusal cancels immediately; future bookings retain the no-show window.
    Then the response status is 409
    And the error code is "PAYMENT_REFUSED"
    And the response contains the booking id
    And that booking has status "CANCELLED" and no active trip
    And its vehicle reservation is released and its quota slot is free

  @behaviour @TEST_TBD-new-split-of-WW-94-AC3 @AC3 @AC6
  Scenario: [A3.12] A future booking whose start never succeeds is released at the no-show limit
    Given the payment provider refuses every deposit hold
    And marta received 409 "PAYMENT_REFUSED" for a future booking starting at "2026-12-14T14:00:00Z"
    When the clock job runs at "2026-12-14T14:15:00Z"
    Then that booking has status "RELEASED" and the provider reports funds held for 0 deposits and no fee is charged

  # ===========================================================================================================================
  # AC4 - double tap, retry: one trip, one deposit
  # ===========================================================================================================================

  @behaviour @critical @TEST_TBD-new-split-of-WW-94-AC4 @AC4 @D-08 @BR14
  Scenario: [A4.01] Tapping start twice in sequence creates one trip and one hold
    When marta starts booking "B1"
    And marta starts booking "B1" again
    Then both responses are 2xx and show the same trip identifier
    And booking "B1" has exactly 1 active trip and the ledger holds exactly 1 entry of kind "DEPOSIT_HOLD" for it
    And the provider reports funds held for exactly 1 deposit of booking "B1"

  # Contract proposal (contracts/trip-start-api.md), not an official oracle: first 201, replay 200, no provider request on the replay.
  @behaviour @contract_proposal @TEST_TBD-new-split-of-WW-94-AC4 @AC4 @D-08
  Scenario: [A4.01b] A second tap answers 200 with the same body and makes no provider request
    When marta starts booking "B1"
    And marta starts booking "B1" again
    Then the first response is 201 and the second is 200
    And both responses show the same trip identifier and the same body
    And the second request made no provider request

  @stub @critical @TEST_TBD-new-split-of-WW-94-AC4 @AC4 @SLO7
  Scenario: [A4.02] The stub confirms that only one hold was ever created at the provider
    When marta starts booking "B1"
    And marta starts booking "B1" again
    Then the stub log shows exactly 1 PaymentIntent created for the trip of booking "B1"
    And the stub log shows exactly 1 executed confirmation for it

  @behaviour @critical @concurrency @TEST_TBD-new-split-of-WW-94-AC4 @AC4 @SLO7
  Scenario Outline: [A4.03] N simultaneous starts of the same booking create one trip and one hold
    When marta sends <n> identical start requests for booking "B1" at the same instant, synchronised by a barrier
    Then exactly 1 response is 201
    And every other response is 200 or 409 "PAYMENT_PENDING", and none is 5xx
    And once all requests finished, booking "B1" has exactly 1 active trip and exactly 1 ledger entry of kind "DEPOSIT_HOLD"
    And the provider reports funds held for exactly 1 deposit of booking "B1"
    And hub "North" holds 9 vehicles

    Examples:
      | n   |
      | 2   |
      | 20  |
      | 100 |

  @stub @critical @concurrency @TEST_TBD-new-split-of-WW-94-AC4 @AC4 @SLO7
  Scenario: [A4.04] 100 simultaneous starts create at most one PaymentIntent at the provider
    When marta sends 100 identical start requests for booking "B1" at the same instant, synchronised by a barrier
    Then the stub log shows exactly 1 PaymentIntent created for the trip of booking "B1"
    And the stub log shows at most 1 executed confirmation and no executed cancellation for it

  @stub @critical @TEST_TBD-new-split-of-WW-94-AC4 @AC4 @AC8b
  Scenario: [A4.05] Client retry after the response was lost: the retry finds the first outcome and does not pay again
    Given the stub executes the hold of booking "B1" and then drops the connection before answering
    When marta starts booking "B1" and the client times out
    And the stub behaves normally again and marta starts booking "B1" again
    Then booking "B1" has exactly 1 active trip
    And the stub log shows exactly 1 PaymentIntent for the trip of booking "B1" and funds held for exactly 1 deposit
    And the ledger holds exactly 1 entry of kind "DEPOSIT_HOLD" for booking "B1"

  @behaviour @TEST_TBD-new-split-of-WW-94-AC4 @AC4 @pending_po @F-14
  Scenario: [A4.06] Starting a booking whose trip already ended does not create a second trip or a second hold
    Given booking "B1" was started and its trip is "COMPLETED"
    When marta starts booking "B1"
    # Neither Jira nor the contract gives the status for this case (F-14). The invariant is the oracle.
    Then the response is a 4xx
    And booking "B1" still has exactly 1 trip and exactly 1 ledger entry of kind "DEPOSIT_HOLD"
    And the provider received 0 new requests

  # QA review 2026-12-18: no longer @pending_po. Q-21 (decisions.md) allows up to three refused attempts per booking, so a refusal ends the attempt and a new tap opens a new one.
  @behaviour @TEST_TBD-new-split-of-WW-94-AC4 @AC4 @AC8a @F-12
  Scenario: [A4.07] After a refusal a new tap within the window can still succeed, and in total only one hold is ever active
    Given the payment provider refuses the first deposit hold of booking "B1" and accepts the next
    And marta starts booking "B1" and receives 409 "PAYMENT_REFUSED"
    When marta starts booking "B1" again
    Then the response status is 201
    And booking "B1" has exactly 1 active trip
    And the provider reports funds held for exactly 1 deposit of booking "B1"
    And no ledger entry of booking "B1" other than the refused one and the accepted one exists

  @behaviour @TEST_TBD-new-split-of-WW-94-AC4 @AC4 @restart @critical
  Scenario: [A4.08] A retry after an application restart does not create a second trip or hold
    Given marta started booking "B1" and got 201
    When the application is stopped and started again
    And marta starts booking "B1" again
    Then the response status is 200
    And booking "B1" has exactly 1 active trip and exactly 1 ledger entry of kind "DEPOSIT_HOLD"
    And the provider reports funds held for exactly 1 deposit of booking "B1"

  @behaviour @TEST_TBD-new-split-of-WW-94-AC4 @AC4 @AC2
  Scenario: [A4.09] A repeated start after a substitution keeps the substituted vehicle
    Given the latest telemetry of vehicle "WW-TEST-8701" is 10 percent
    And vehicle "WW-TEST-8702" is eligible at hub "North"
    And marta started booking "B1" and got 201 with vehicle "WW-TEST-8702"
    When marta starts booking "B1" again
    Then the response status is 200
    And the response shows vehicle "WW-TEST-8702" and "vehicleSwapped" true
    And vehicle "WW-TEST-8703" and every other vehicle at hub "North" are not "IN_USE"

  # ===========================================================================================================================
  # AC5 - not someone else's booking
  # ===========================================================================================================================

  @behaviour @critical @isolation @TEST_TBD-new-split-of-WW-94-AC5 @AC5 @BR19
  Scenario Outline: [A5.01] An employee cannot start another person's booking and learns nothing about it
    Given a "CONFIRMED" booking "BR" of "<owner>" for "WW-TEST-8703" at hub "<hub>" from "14:00" to "16:00"
    When <caller> starts booking "BR"
    Then the response status is 404
    And the error code is "BOOKING_NOT_FOUND"
    And the response body is identical, apart from trace fields, to the response for a booking id that does not exist
    And booking "BR" is still "CONFIRMED" and its vehicle is unchanged
    And the ledger is empty and the provider received 0 requests
    And no trip exists for booking "BR"

    Examples:
      | owner | hub   | caller |
      | rui   | North | marta  |
      | ines  | B-Central | marta |
      | marta | North | ines   |
      | marta | North | rui    |

  @behaviour @isolation @TEST_TBD-new-split-of-WW-94-AC5 @AC5 @pending_po @Q-15
  Scenario: [A5.02] The refusal code for another person's booking in the same organization (404 versus 403)
    Given a "CONFIRMED" booking "BR" of "rui" at hub "North" from "14:00" to "16:00"
    When marta starts booking "BR"
    # The contract chooses 404 to avoid an existence leak (XD-14, ADR 0016); Jira says only "can't start". Oracle pending PO (Q-15).
    Then the response status is 404 or 403
    And nothing about booking "BR" is disclosed

  @behaviour @isolation @TEST_TBD-new-split-of-WW-94-AC5 @AC5
  Scenario Outline: [A5.03] Unknown or malformed booking identifiers are refused without side effects
    When marta starts booking "<id>"
    Then the response status is <status>
    And the ledger is empty and the provider received 0 requests

    Examples:
      | id                                   | status |
      | 00000000-0000-4000-8000-00000000ffff | 404    |
      | not-a-uuid                           | 404    |

  @behaviour @TEST_TBD-new-split-of-WW-94-AC5 @AC5 @D-10
  Scenario: [A5.04] A deactivated account cannot start its own booking
    Given the account of "marta" is deactivated
    When marta starts booking "B1"
    # QA review 2026-12-18: spec.md actors table and FR-87-06: a deactivated account is refused at the role gate with
    # 403 ACCESS_DENIED; 409 ACCOUNT_DEACTIVATED exists only in the race with the account lock (A8c.08).
    Then the response status is 403
    And the error code is "ACCESS_DENIED"
    And the ledger is empty and the provider received 0 requests

  @behaviour @concurrency @isolation @TEST_TBD-new-split-of-WW-94-AC5 @AC5 @AC1
  Scenario: [A5.05] The owner and an intruder start the same booking at the same time
    When marta and rui start booking "B1" at the same instant, synchronised by a barrier
    Then marta's response is 201 and rui's response is 404
    And the ledger holds exactly 1 entry of kind "DEPOSIT_HOLD" for booking "B1" and it is attributed to marta's department
    And the provider reports funds held for exactly 1 deposit

  # ===========================================================================================================================
  # AC6 - no-show release and the start-versus-release race
  # ===========================================================================================================================

  @behaviour @critical @TEST_TBD-new-split-of-WW-94-AC6 @AC6 @BR21
  Scenario Outline: [A6.01] The no-show job releases a booking exactly at the limit, never before
    Given the clock job runs at "<now>"
    Then booking "B1" has status "<status>"
    And vehicle "WW-TEST-8701" has state "<vehicle>"

    Examples:
      | now                  | status    | vehicle   |
      | 2026-12-14T14:14:59Z | CONFIRMED | RESERVED  |
      | 2026-12-14T14:15:00Z | RELEASED  | AVAILABLE |
      | 2026-12-14T14:15:01Z | RELEASED  | AVAILABLE |

  @behaviour @critical @TEST_TBD-new-split-of-WW-94-AC6 @AC6 @BR21
  Scenario: [A6.02] Release frees the vehicle and the quota and charges nothing
    Given department "Rehabilitation" has quota 1 and its only slot is used by booking "B1"
    When the clock job runs at "2026-12-14T14:15:00Z"
    Then booking "B1" has status "RELEASED"
    And vehicle "WW-TEST-8701" has state "AVAILABLE" at hub "North" and is offered again by the availability search for "14:20" to "15:00"
    And "rui" can book vehicle "WW-TEST-8701" from "14:20" to "15:00" without QUOTA_EXCEEDED
    And the ledger holds 0 entries for booking "B1" and the provider received 0 requests
    And no charge of any kind is attributed to department "Rehabilitation"

  @behaviour @TEST_TBD-new-split-of-WW-94-AC6 @AC6 @BR21
  Scenario Outline: [A6.03] The no-show limit is an organization rule
    Given organization "Org-A" has the no-show limit <limit> minutes
    When the clock job runs at "<now>"
    Then booking "B1" has status "<status>"

    Examples:
      | limit | now                  | status    |
      | 10    | 2026-12-14T14:09:59Z | CONFIRMED |
      | 10    | 2026-12-14T14:10:00Z | RELEASED  |
      | 30    | 2026-12-14T14:29:59Z | CONFIRMED |
      | 30    | 2026-12-14T14:30:00Z | RELEASED  |

  @behaviour @TEST_TBD-new-split-of-WW-94-AC6 @AC6
  Scenario: [A6.04] The release job is idempotent and catches up after downtime
    Given the clock job did not run between "14:00" and "16:30"
    When the clock job runs at "2026-12-14T16:30:00Z" and then runs 5 more times
    Then booking "B1" has status "RELEASED" and exactly 1 lifecycle history row with cause "BOOKING_RELEASED" exists for vehicle "WW-TEST-8701"
    And the provider received 0 requests

  @behaviour @TEST_TBD-new-split-of-WW-94-AC6 @AC6
  Scenario: [A6.05] A booking with a started trip is never released
    Given marta started booking "B1" at "14:03"
    When the clock job runs at "2026-12-14T14:30:00Z"
    Then booking "B1" has status "STARTED" and its trip is active and vehicle "WW-TEST-8701" is "IN_USE"

  @behaviour @TEST_TBD-new-split-of-WW-94-AC6 @AC6
  Scenario: [A6.06] The job releases only expired bookings, only in their own organization, with each organization's own limit
    Given organization "Org-B" has a "CONFIRMED" booking "BB" for "WW-TEST-8790" from "14:00" with no-show limit 30 minutes
    And booking "B2" of "rui" in "Org-A" starts at "14:10"
    When the clock job runs at "2026-12-14T14:15:00Z"
    Then booking "B1" has status "RELEASED"
    And booking "B2" has status "CONFIRMED"
    And booking "BB" has status "CONFIRMED" and vehicle "WW-TEST-8790" has not changed

  @behaviour @TEST_TBD-new-split-of-WW-94-AC6 @AC6 @BR21
  Scenario: [A6.07] The deadline is an elapsed duration, not a wall-clock time, across a daylight-saving change
    Given a booking "BD" of marta starting at "2027-03-28T00:55:00Z" (Europe/Lisbon clocks change at "01:00Z")
    When the clock job runs at "2027-03-28T01:09:59Z"
    Then booking "BD" has status "CONFIRMED"
    When the clock job runs at "2027-03-28T01:10:00Z"
    Then booking "BD" has status "RELEASED"

  @behaviour @critical @concurrency @TEST_TBD-new-split-of-WW-94-AC6 @AC6 @X
  Scenario: [A6.08] A start and the release at the same instant: exactly one wins (200 repetitions)
    Given booking "B1" and its deadline "2026-12-14T14:15:00Z"
    When the clock is set to the deadline and marta's start and the release job begin at the same instant, synchronised by a barrier, repeated 200 times with a fresh booking each time
    # Which side wins is not fixed (F-11); [A6.08b] forces both orders so that this scenario cannot pass without any contention.
    Then in every repetition either booking "B" has an active trip and status "STARTED" and is not "RELEASED", or booking "B" is "RELEASED" and has no active trip
    And in no repetition both hold
    And in every repetition where the booking ended "RELEASED", the provider reports funds held for 0 deposits after reconciliation
    And in every repetition where the booking ended "STARTED", the provider reports funds held for exactly 1 deposit
    And in no repetition is a vehicle "IN_USE" or "RESERVED" for a "RELEASED" booking

  @behaviour @critical @concurrency @TEST_TBD-new-split-of-WW-94-AC6 @AC6 @X
  Scenario Outline: [A6.08b] Both orders forced, so the race cannot pass because one side always wins
    Given booking "B1" and its deadline "2026-12-14T14:15:00Z"
    And the test holds the row lock of booking "B1" while a start request admitted at "2026-12-14T14:14:59Z" and the release job at "2026-12-14T14:15:00Z" are both submitted and blocked
    When the test lets <first> finish and commit before the other one proceeds
    Then booking "B1" ends <booking> with <trip> and the provider reports funds held for <funds> deposits
    And the other operation changed nothing

    Examples:
      | first            | booking    | trip            | funds |
      | the start        | "STARTED"  | an active trip  | 1     |
      | the release job  | "RELEASED" | no active trip  | 0     |

  @stub @concurrency @critical @TEST_TBD-new-split-of-WW-94-AC6 @AC6 @X
  Scenario: [A6.09] A start requested inside the window while the provider is slow past the deadline
    Given the stub holds the answer to the deposit hold of booking "B1" until released
    And marta starts booking "B1" at "2026-12-14T14:14:59Z" and the request is in flight
    When the clock reaches "2026-12-14T14:15:00Z" and the clock job runs
    And the stub releases the answer "accepted"
    # The Jira rule only forbids both outcomes. Which outcome is preferred is a PO question (F-11); the safety oracle holds for either.
    Then booking "B1" is "STARTED" with an active trip and funds held for 1 deposit, or "RELEASED" with no active trip and funds held for 0 deposits after reconciliation
    And never an active deposit on a "RELEASED" booking

  @behaviour @critical @TEST_TBD-new-split-of-WW-94-AC6 @AC6 @AC8c @P-4
  Scenario Outline: [A6.10] Release of a booking whose hold is pending, accepted or absent voids exactly what exists, once
    Given booking "B1" has a deposit hold <hold>
    When the clock job runs at "2026-12-14T14:15:00Z" and the billing reconciler runs until it has nothing to do
    Then booking "B1" has status "RELEASED" and no active trip
    And the provider reports funds held for 0 deposits of booking "B1"
    And the ledger entry of kind "DEPOSIT_HOLD" for booking "B1" is not "PENDING"
    And the provider executed <voids> void(s) for booking "B1"
    And no charge was captured

    Examples:
      | hold                                                                                 | voids |
      | with no ledger entry                                                                 | 0     |
      | recorded "PENDING" but the provider never received the request                       | 0     |
      | recorded "PENDING" while the provider holds the funds (the response was lost)        | 1     |
      | recorded as accepted but the trip was not activated                                  | 1     |
      | recorded as refused                                                                  | 0     |

  @behaviour @TEST_TBD-new-split-of-WW-94-AC6 @AC6 @XD-22
  Scenario: [A6.11] A released booking no longer counts against quota or the vehicle
    Given department "Rehabilitation" has quota 1 and booking "B1"
    When the clock job runs at "2026-12-14T14:15:00Z"
    Then a new booking of "rui" for "WW-TEST-8701" from "14:30" to "15:30" is accepted

  # ===========================================================================================================================
  # AC7 - the vehicle is Reserved when the booking window opens
  # ===========================================================================================================================

  @behaviour @critical @TEST_TBD-new-split-of-WW-94-AC7 @AC7 @FR-O3
  Scenario Outline: [A7.01] The vehicle becomes RESERVED when the window opens, not before
    Given vehicle "WW-TEST-8701" is "AVAILABLE" and booking "B1" starts at "2026-12-14T14:00:00Z"
    When the clock job runs at "<now>"
    Then vehicle "WW-TEST-8701" has state "<state>"

    Examples:
      | now                  | state     |
      | 2026-12-14T13:59:59Z | AVAILABLE |
      | 2026-12-14T14:00:00Z | RESERVED  |
      | 2026-12-14T14:00:30Z | RESERVED  |

  @behaviour @TEST_TBD-new-split-of-WW-94-AC7 @AC7
  Scenario: [A7.02] Reserving is idempotent
    When the clock job runs at "2026-12-14T14:00:00Z" 5 times
    Then vehicle "WW-TEST-8701" has state "RESERVED" and exactly 1 lifecycle history row with cause "BOOKING_WINDOW_OPENED" exists

  @behaviour @TEST_TBD-new-split-of-WW-94-AC7 @AC7
  Scenario: [A7.03] A vehicle released from maintenance while the window is open is reserved again at the next tick
    Given vehicle "WW-TEST-8701" is "MAINTENANCE" because of a blocking ticket and the window of "B1" is open
    When the ticket is resolved and the vehicle returns to "AVAILABLE"
    And the clock job runs
    Then vehicle "WW-TEST-8701" has state "RESERVED"

  @behaviour @TEST_TBD-new-split-of-WW-94-AC7 @AC7
  Scenario Outline: [A7.04] A vehicle that cannot be reserved is left alone
    Given vehicle "WW-TEST-8701" <situation> when the window of "B1" opens
    When the clock job runs at "2026-12-14T14:00:00Z"
    Then vehicle "WW-TEST-8701" keeps its state and is not "RESERVED"

    Examples:
      | situation                                    |
      | is "MAINTENANCE"                             |
      | is "IN_USE" on the previous trip             |
      | is in transit between hubs                   |
      | is inactive                                  |

  @behaviour @TEST_TBD-new-split-of-WW-94-AC7 @AC7 @needs_WW-88 @F-15
  Scenario: [A7.05] A vehicle returned late while the window is open becomes RESERVED at the next tick
    Given vehicle "WW-TEST-8701" is "IN_USE" on the previous trip and the window of "B1" is open
    When the previous trip ends at hub "North" and the clock job runs
    # Q-23/F-15: the next clock tick reserves this still-assigned, eligible vehicle while the booking window remains open.
    Then vehicle "WW-TEST-8701" has state "RESERVED"

  @behaviour @TEST_TBD-new-split-of-WW-94-AC7 @AC7
  Scenario Outline: [A7.06] Cancelled and released bookings never leave a vehicle reserved
    Given the window of "B1" is open and vehicle "WW-TEST-8701" is "RESERVED"
    When booking "B1" is <action> and the clock job runs
    Then vehicle "WW-TEST-8701" has state "AVAILABLE"

    Examples:
      | action                |
      | cancelled by marta    |
      | released as a no-show |

  @behaviour @concurrency @TEST_TBD-new-split-of-WW-94-AC7 @AC7 @needs_WW-31
  Scenario: [A7.07] The window tick racing with a cancellation never leaves a reserved vehicle for a cancelled booking
    When the clock job reserving the vehicle and marta's cancellation of "B1" begin at the same instant, synchronised by a barrier, and the clock job then runs once more, repeated 100 times
    Then in every repetition booking "B1" is "CANCELLED" and vehicle "WW-TEST-8701" is "AVAILABLE"

  @behaviour @concurrency @critical @TEST_TBD-new-split-of-WW-94-AC7 @AC7 @BR18
  Scenario: [A7.08] The window tick racing with a blocking ticket never leaves a vehicle RESERVED while it has a blocking condition
    When the clock job reserving the vehicle and the opening of a blocking ticket for it begin at the same instant, synchronised by a barrier, and the clock job then runs once more, repeated 100 times
    Then in every repetition vehicle "WW-TEST-8701" is "MAINTENANCE"

  @behaviour @isolation @TEST_TBD-new-split-of-WW-94-AC7 @AC7
  Scenario: [A7.09] The window tick reserves only vehicles of the organization whose booking opens
    Given organization "Org-B" has a booking "BB" for "WW-TEST-8790" whose window opens at "14:30"
    When the clock job runs at "2026-12-14T14:00:00Z"
    Then vehicle "WW-TEST-8701" is "RESERVED" and vehicle "WW-TEST-8790" is "AVAILABLE"

  @behaviour @TEST_TBD-new-split-of-WW-94-AC7 @AC7
  Scenario: [A7.10] A future booking does not reserve its vehicle early
    Given marta has a booking "BF" for "WW-TEST-8702" starting in 29 days
    When the clock job runs
    Then vehicle "WW-TEST-8702" is "AVAILABLE" and is offered by the availability search for the next hour

  # ===========================================================================================================================
  # AC8a - refused deposit
  # ===========================================================================================================================

  @behaviour @critical @TEST_TBD-new-split-of-WW-94-AC8a @AC8 @D-03
  Scenario: [A8a.01] A refused deposit returns PAYMENT_REFUSED, starts nothing and keeps the booking
    Given the payment provider refuses every deposit hold
    When marta starts booking "B1"
    Then the response status is 409
    And the error code is "PAYMENT_REFUSED"
    And the response says the booking can be retried until "2026-12-14T14:15:00Z"
    And no trip of booking "B1" is active
    And booking "B1" has status "CONFIRMED"
    And vehicle "WW-TEST-8701" is "RESERVED" or "AVAILABLE" and is not "IN_USE", with current hub "North"
    And hub "North" holds 10 vehicles
    And the ledger entry of kind "DEPOSIT_HOLD" for booking "B1" is recorded as refused
    And the provider reports funds held for 0 deposits of booking "B1"
    And the response contains no provider message or code

  @behaviour @TEST_TBD-new-split-of-WW-94-AC8a @AC8 @D-03
  Scenario Outline: [A8a.02] Each kind of refusal is reported as PAYMENT_REFUSED
    Given the payment provider refuses the deposit hold because of "<reason>"
    When marta starts booking "B1"
    Then the response status is 409
    And the error code is "PAYMENT_REFUSED"
    And no trip of booking "B1" is active

    Examples:
      | reason                          |
      | the card was declined           |
      | insufficient funds              |
      | the card requires authentication |

  @behaviour @TEST_TBD-new-split-of-WW-94-AC8a @AC8 @D-03
  Scenario: [A8a.03] After a refusal the booking is kept until the no-show limit and then released
    Given the payment provider refuses every deposit hold
    And marta starts booking "B1" and receives 409 "PAYMENT_REFUSED" at "2026-12-14T14:02:00Z"
    Then booking "B1" has status "CONFIRMED" at "2026-12-14T14:14:59Z"
    When the clock job runs at "2026-12-14T14:15:00Z"
    Then booking "B1" has status "RELEASED"
    And the provider reports funds held for 0 deposits of booking "B1"

  @behaviour @critical @TEST_TBD-new-split-of-WW-94-AC8a @AC8 @D-03
  Scenario: [A8a.04] Refusal then success: the user pays with a corrected method and rides
    Given the payment provider refuses the first deposit hold of booking "B1" and accepts the next
    And marta starts booking "B1" and receives 409 "PAYMENT_REFUSED"
    When marta starts booking "B1" again
    Then the response status is 201
    And booking "B1" has exactly 1 active trip and funds held for 1 deposit
    # Whether the retry after a refusal uses a new attempt or the same one is NOT asserted (F-12); only the outcome.

  @behaviour @TEST_TBD-new-split-of-WW-94-AC8a @AC8 @D-03
  Scenario: [A8a.05] A refusal at the last second leaves nothing active after the deadline
    Given the payment provider refuses every deposit hold
    And marta starts booking "B1" at "2026-12-14T14:14:59Z" and receives 409 "PAYMENT_REFUSED"
    When the clock job runs at "2026-12-14T14:15:00Z"
    Then booking "B1" has status "RELEASED" and no vehicle is "IN_USE" or "RESERVED" for it

  @behaviour @TEST_TBD-new-split-of-WW-94-AC8a @AC8 @D-03
  Scenario Outline: [A8a.06] A refusal never starts the trip or changes any other resource
    Given the payment provider refuses every deposit hold
    And snapshot S of the vehicle, hub, booking and quota state
    When marta starts booking "B1" <times> time(s) in sequence
    Then every response is 409 "PAYMENT_REFUSED"
    And the vehicle, hub and quota state equals snapshot S
    And the provider reports funds held for 0 deposits

    Examples:
      | times |
      | 1     |
      | 3     |

  @behaviour @TEST_TBD-new-split-of-WW-94-AC8a @AC8 @AC5
  Scenario: [A8a.07] Another employee cannot learn that the refusal happened
    Given the payment provider refuses every deposit hold
    And marta starts booking "B1" and receives 409 "PAYMENT_REFUSED"
    When rui starts booking "B1"
    Then the response status is 404 and the body is identical to that of an unknown booking

  # ===========================================================================================================================
  # AC8b - timeout with unknown outcome and retry
  # ===========================================================================================================================

  @stub @critical @TEST_TBD-new-split-of-WW-94-AC8b @AC8 @D-03 @P-4
  Scenario Outline: [A8b.01] A deposit request with no definitive answer starts nothing and leaves the entry PENDING
    Given the stub <failure> on the deposit hold of booking "B1"
    When marta starts booking "B1"
    Then the response status is 409
    And the error code is "PAYMENT_PENDING"
    And no trip of booking "B1" is active and booking "B1" has status "CONFIRMED"
    And vehicle "WW-TEST-8701" is not "IN_USE" and hub "North" holds 10 vehicles
    And the ledger entry of kind "DEPOSIT_HOLD" for booking "B1" has status "PENDING"
    And the response says when to retry

    Examples:
      | failure                                                             |
      | executes the hold and then delays the answer beyond the client timeout |
      | delays the answer beyond the client timeout without executing        |
      | executes the hold and then resets the connection                     |
      | resets the connection before executing                               |
      | executes the hold and then answers 500                               |
      | answers 500 before executing                                         |
      | answers 429                                                          |
      | answers 409 because the same operation is still running              |

  @stub @critical @TEST_TBD-new-split-of-WW-94-AC8b @AC8 @D-03 @D-08
  Scenario Outline: [A8b.02] The retry after a timeout resolves the same attempt and cannot create a second hold
    Given the stub <failure> once on the deposit hold of booking "B1"
    And marta starts booking "B1" and receives 409 "PAYMENT_PENDING"
    When the stub behaves normally and marta starts booking "B1" again
    Then the response status is 201
    And booking "B1" has exactly 1 active trip
    And the ledger holds exactly 1 entry of kind "DEPOSIT_HOLD" for booking "B1", recorded as accepted
    And the stub log shows exactly 1 PaymentIntent for the trip and funds held for exactly 1 deposit
    And every provider request for the deposit of that trip carries the same idempotency key as the first request for the same operation

    Examples:
      | failure                                                              |
      | executes the hold and then delays the answer beyond the client timeout |
      | delays the answer beyond the client timeout without executing        |
      | executes the hold and then resets the connection                     |

  # QA review 2026-12-18: a 5xx is replayed by the provider for the same idempotency key, so retrying the same attempt
  # cannot resolve it. The application ends that attempt, requests the release of whatever it may hold and the next
  # start opens a new attempt with new keys. The money oracle is therefore per booking, not per ledger entry.
  @stub @critical @TEST_TBD-new-split-of-WW-94-AC8b @AC8 @D-03 @D-08 @P-4
  Scenario Outline: [A8b.02b] After a provider 5xx the retry may open a new attempt but at most one deposit is ever held
    Given the stub <failure> once on the deposit hold of booking "B1"
    And marta starts booking "B1" and receives 409 "PAYMENT_PENDING"
    When the stub behaves normally and marta starts booking "B1" again and the billing reconciler runs until it has nothing to do
    Then the response status is 201
    And booking "B1" has exactly 1 active trip
    And exactly 1 ledger entry of kind "DEPOSIT_HOLD" for booking "B1" is recorded as accepted, and it belongs to the active trip
    And every other ledger entry of kind "DEPOSIT_HOLD" for booking "B1" is final and holds no funds at the provider
    And the provider reports funds held for exactly 1 deposit of booking "B1"
    And within each attempt every provider request for the same operation carries the same idempotency key

    Examples:
      | failure                      |
      | answers 500 before executing |
      | answers 500 after executing  |

  @stub @TEST_TBD-new-split-of-WW-94-AC8b @AC8 @D-08
  Scenario: [A8b.03] The retry reuses the amount frozen at the first attempt
    Given the stub delays the answer beyond the client timeout once on the deposit hold of booking "B1"
    And marta starts booking "B1" and receives 409 "PAYMENT_PENDING"
    And the organization deposit is changed to 25.00 EUR
    When marta starts booking "B1" again
    Then the response status is 201
    And the provider reports funds held of 10.00 EUR for booking "B1" and the stub saw no request with another amount for that trip

  @stub @concurrency @critical @TEST_TBD-new-split-of-WW-94-AC8b @AC8 @AC4
  Scenario: [A8b.04] A retry arriving while the first request is still waiting for the provider gets PAYMENT_PENDING at once
    Given the stub holds the answer to the deposit hold of booking "B1" until released
    And marta starts booking "B1" and the request is in flight
    When marta starts booking "B1" again
    Then the second response is 409 "PAYMENT_PENDING" and is returned without waiting for the provider
    And the stub received no second creation request for the trip
    When the stub releases the answer "accepted"
    Then the first response is 201 and booking "B1" has exactly 1 active trip

  @stub @TEST_TBD-new-split-of-WW-94-AC8b @AC8 @D-03
  Scenario: [A8b.05] The user gives up after a timeout and the booking ends: nothing remains held
    Given the stub executes the hold of booking "B1" and delays the answer beyond the client timeout
    And marta starts booking "B1" and receives 409 "PAYMENT_PENDING"
    When the clock job runs at "2026-12-14T14:15:00Z" and the billing reconciler runs until it has nothing to do
    Then booking "B1" has status "RELEASED"
    And the provider reports funds held for 0 deposits of booking "B1"

  @stub @TEST_TBD-new-split-of-WW-94-AC8b @AC8
  Scenario: [A8b.06] A provider outage that never ends does not leave a trip active and does not accumulate unbounded work
    Given the stub is unreachable for every request
    When marta starts booking "B1" 5 times
    Then every response is 409 "PAYMENT_PENDING" or 503
    And no trip is active and the ledger holds at most 1 entry of kind "DEPOSIT_HOLD" for booking "B1"
    And the number of provider requests for booking "B1" stays below 20

  @behaviour @critical @TEST_TBD-new-split-of-WW-94-AC8b @AC8 @FR-P1
  Scenario Outline: [A8b.07] Without a valid test-mode payment configuration no trip ever starts
    Given the payment configuration is <config>
    When marta starts booking "B1"
    Then the response status is 503
    And the error code is "PAYMENT_NOT_CONFIGURED"
    And no trip is active, the ledger is empty, no provider request was sent and the key never appears in a response or log

    Examples:
      | config                                           |
      | missing                                          |
      | empty                                            |

  # QA review 2026-12-18: a key that is not a test-mode key is refused earlier than A8b.07 assumed: the application does
  # not start (app/.env.example, application.yml; T.07 expects the same refusal before any network call). Moved out of
  # A8b.07 because a running application cannot answer 503 for it. Checkable without Stripe: no @testmode needed.
  @behaviour @critical @TEST_TBD-new-split-of-WW-94-AC8b @AC8 @FR-P1
  Scenario: [A8b.07b] A key that is not a test-mode key stops the application before any provider call
    Given the configured payment key is a string with the live prefix, built at run time
    When the application starts
    Then the start-up fails with an error that does not contain the key
    And no request was sent to the provider

  @stub @TEST_TBD-new-split-of-WW-94-AC8b @AC8 @D-03
  Scenario: [A8b.09] An unreadable or inconsistent provider answer never starts a trip
    Given the stub answers the deposit hold of booking "B1" with a malformed body, then with a body whose amount is not 10.00 EUR
    When marta starts booking "B1" twice
    Then no trip of booking "B1" is active
    And every response is 409 "PAYMENT_PENDING" or 409 "PAYMENT_REFUSED" and contains no provider data
    And the ledger entry of kind "DEPOSIT_HOLD" for booking "B1" is not recorded as accepted

  # ===========================================================================================================================
  # AC8c - booking ends without a trip: reconcile the pending hold
  # ===========================================================================================================================

  @behaviour @critical @TEST_TBD-new-split-of-WW-94-AC8c @AC8 @P-4 @needs_WW-31
  Scenario Outline: [A8c.01] A booking that ends without a trip releases whatever deposit exists, exactly once
    Given booking "B1" has a deposit hold <hold>
    When booking "B1" ends because of "<ending>" and the billing reconciler runs until it has nothing to do
    Then no trip of booking "B1" is active
    And the provider reports funds held for 0 deposits of booking "B1"
    And the ledger entry for booking "B1" is final (not "PENDING")
    And the provider executed <voids> void(s) for booking "B1"
    And no charge was captured and no fee is attributed to department "Rehabilitation"

    Examples: ending by cancellation
      | hold                                                                         | ending       | voids |
      | recorded "PENDING" while the provider holds the funds (response lost)         | cancellation | 1     |
      | recorded "PENDING" but the provider never received the request                | cancellation | 0     |
      | recorded as accepted but the trip was not activated                           | cancellation | 1     |
      | recorded as refused                                                           | cancellation | 0     |

    Examples: ending by no-show
      | hold                                                                         | ending       | voids |
      | recorded "PENDING" while the provider holds the funds (response lost)         | no-show      | 1     |
      | recorded "PENDING" but the provider never received the request                | no-show      | 0     |
      | recorded as accepted but the trip was not activated                           | no-show      | 1     |

    Examples: ending by deactivation of the account
      | hold                                                                         | ending       | voids |
      | recorded "PENDING" while the provider holds the funds (response lost)         | deactivation | 1     |
      | recorded as accepted but the trip was not activated                           | deactivation | 1     |

  @stub @critical @TEST_TBD-new-split-of-WW-94-AC8c @AC8 @P-4
  Scenario: [A8c.02] Reconciliation is idempotent: running it many times, even in parallel, voids once
    Given booking "B1" has a deposit hold recorded "PENDING" while the stub holds the funds (response lost)
    And booking "B1" ended without a trip
    When the billing reconciler runs 10 times and two reconciler instances run at the same instant 10 times
    Then the stub log shows exactly 1 executed cancellation for the PaymentIntent of the trip of booking "B1"
    And the stub log shows no PaymentIntent created or confirmed after the booking ended

  @stub @critical @TEST_TBD-new-split-of-WW-94-AC8c @AC8 @P-4
  Scenario: [A8c.03] Reconciliation never creates or confirms a hold
    Given booking "B1" has a deposit hold recorded "PENDING" and the stub never received the request
    And booking "B1" ended without a trip
    When the billing reconciler runs until it has nothing to do
    Then the stub received 0 creation requests and 0 confirmations for the trip of booking "B1"
    And the ledger entry is final, "closed" without any provider hold

  @stub @TEST_TBD-new-split-of-WW-94-AC8c @AC8 @P-4
  Scenario Outline: [A8c.04] Reconciliation survives provider trouble and finishes later
    Given booking "B1" has a deposit hold recorded "PENDING" while the stub holds the funds
    And booking "B1" ended without a trip
    And the stub <trouble> for the first 3 reconciliation requests
    When the billing reconciler runs until it has nothing to do
    Then the provider reports funds held for 0 deposits of booking "B1"
    And the stub log shows exactly 1 executed cancellation
    And the ledger entry is final

    Examples:
      | trouble                                                    |
      | answers 500 after executing the cancellation               |
      | delays the answer beyond the client timeout after executing |
      | resets the connection before executing                     |
      | answers 429                                                |

  @stub @TEST_TBD-new-split-of-WW-94-AC8c @AC8 @P-4 @provider_dependent
  Scenario: [A8c.05] Reconciliation does not depend on the provider still remembering the idempotency key
    Given booking "B1" has a deposit hold recorded "PENDING" while the stub holds the funds
    And booking "B1" ended without a trip
    And the stub forgets every idempotency key 25 hours after it was used and 25 hours have passed
    When the billing reconciler runs until it has nothing to do
    Then the provider reports funds held for 0 deposits of booking "B1"
    And the stub log shows no PaymentIntent created after the booking ended

  @behaviour @concurrency @critical @TEST_TBD-new-split-of-WW-94-AC8c @AC8 @AC6 @needs_WW-31
  Scenario: [A8c.06] Cancellation racing with a start in flight: either a trip is active or the hold is gone, never both
    Given the stub holds the answer to the deposit hold of booking "B1" until released
    And marta starts booking "B1" and the request is in flight
    When marta cancels booking "B1" and the stub releases the answer "accepted" at the same instant, synchronised by a barrier
    And the billing reconciler runs until it has nothing to do
    Then booking "B1" is "STARTED" with an active trip, funds held for 1 deposit and the cancellation refused, or "CANCELLED" with no active trip and funds held for 0 deposits
    And never "CANCELLED" with an active trip and never "STARTED" with 0 funds held

  @behaviour @TEST_TBD-new-split-of-WW-94-AC8c @AC8 @AC4
  Scenario: [A8c.07] A start after the booking was cancelled creates no new hold
    Given booking "B1" was cancelled while its hold was recorded "PENDING"
    When marta starts booking "B1" and the billing reconciler runs
    Then the response status is 409 and the error code is "BOOKING_CANCELLED"
    And the provider reports funds held for 0 deposits of booking "B1"

  @behaviour @TEST_TBD-new-split-of-WW-94-AC8c @AC8 @D-10 @needs_WW-31
  Scenario: [A8c.08] Deactivating an account during a start in flight leaves no trip and no hold
    Given the stub holds the answer to the deposit hold of booking "B1" until released
    And marta starts booking "B1" and the request is in flight
    When an administrator deactivates the account of "marta"
    And the stub releases the answer "accepted" and the billing reconciler runs until it has nothing to do
    Then either the deactivation was refused with "ACTIVE_TRIP" and marta has an active trip and funds held for 1 deposit, or the account is deactivated, marta has no active trip and the provider reports funds held for 0 deposits
    And never a deactivated account with an active trip

  # ===========================================================================================================================
  # Races with maintenance, relocation, withdrawal, deactivation (vehicle side)
  # ===========================================================================================================================

  @behaviour @critical @concurrency @TEST_TBD-new-split-of-WW-94-X @AC1 @AC2 @BR18
  Scenario: [X.01] A blocking ticket and a start at the same instant: the vehicle is never in use under a blocking condition
    Given vehicle "WW-TEST-8701" and one eligible spare "WW-TEST-8702"
    When marta's start and the opening of a blocking ticket for "WW-TEST-8701" begin at the same instant, synchronised by a barrier, repeated 100 times
    Then in every repetition no trip is active on a vehicle that is "MAINTENANCE"
    And in every repetition exactly 1 deposit is held if a trip is active and 0 if none is
    And in every repetition vehicle "WW-TEST-8701" is either "IN_USE" with its trip, or "MAINTENANCE" and not "IN_USE"

  @behaviour @critical @concurrency @TEST_TBD-new-split-of-WW-94-X @AC2 @D-05 @needs_WW-33
  Scenario: [X.02] A relocation starting and a trip starting on the same vehicle: exactly one wins
    When marta's start and the start of a relocation of "WW-TEST-8701" begin at the same instant, synchronised by a barrier, repeated 100 times
    Then in every repetition vehicle "WW-TEST-8701" is never both "IN_USE" and in transit
    And in every repetition a trip on "WW-TEST-8701" is active or the vehicle is in transit, not both
    And in every repetition marta has an active trip on some vehicle with exactly 1 deposit, or the response is 409 with 0 deposits

  @behaviour @critical @TEST_TBD-new-split-of-WW-94-X @AC2 @D-05
  Scenario: [X.03] A vehicle already in transit is refused for the trip
    Given vehicle "WW-TEST-8701" is in transit to "North" with no current hub and state "AVAILABLE"
    And no other vehicle is free at hub "North" for booking "B1"
    When marta starts booking "B1"
    Then the response status is 409 and the error code is "VEHICLE_UNAVAILABLE"
    And vehicle "WW-TEST-8701" is still in transit and no deposit was requested

  @behaviour @critical @concurrency @TEST_TBD-new-split-of-WW-94-X @AC2
  Scenario: [X.04] A vehicle withdrawn (deactivated) during the start is never put in use
    Given the stub holds the answer to the deposit hold of booking "B1" until released
    And marta starts booking "B1" and the request is in flight
    And a fleet manager deactivates vehicle "WW-TEST-8701" while it is "RESERVED"
    And an eligible spare "WW-TEST-8702" exists at hub "North"
    When the stub releases the answer "accepted"
    Then vehicle "WW-TEST-8701" is not "IN_USE"
    And booking "B1" has an active trip on "WW-TEST-8702" with exactly 1 deposit held

  @behaviour @concurrency @TEST_TBD-new-split-of-WW-94-X @AC2 @needs_WW-91
  Scenario: [X.05] A deactivation and a start of the same vehicle at the same instant: one wins
    When marta's start and the deactivation of "WW-TEST-8701" begin at the same instant, synchronised by a barrier, with no spare vehicle, repeated 100 times
    Then in every repetition either vehicle "WW-TEST-8701" is "IN_USE" with an active trip and was not deactivated, or it is inactive and not "IN_USE", and no trip is active and no deposit remains held after reconciliation

  @behaviour @TEST_TBD-new-split-of-WW-94-X @AC2 @needs_WW-91
  Scenario: [X.06] A vehicle in use cannot be deactivated or retired
    Given marta started booking "B1" and got 201
    When a fleet manager deactivates vehicle "WW-TEST-8701" and then retires it
    Then both requests are refused with 409 and the trip is unaffected

  @behaviour @critical @concurrency @TEST_TBD-new-split-of-WW-94-X @AC2 @AC8
  Scenario: [X.07] A vehicle swapped by a booking reassignment while the start is running keeps one vehicle and one hold
    Given the stub holds the answer to the deposit hold of booking "B1" until released
    And marta starts booking "B1" and the request is in flight
    When the booking is reassigned to "WW-TEST-8702" by the platform
    And the stub releases the answer "accepted"
    Then booking "B1" has an active trip on exactly one vehicle, which is "IN_USE", and exactly 1 deposit is held
    And the other vehicle is not "IN_USE" and not reserved for booking "B1"

  @behaviour @critical @TEST_TBD-new-split-of-WW-94-X @AC1 @D-05
  Scenario: [X.08] Starting frees one place at the hub, once
    Given hub "North" has capacity 10 and holds 10 vehicles
    When marta starts booking "B1" and then starts it again
    Then hub "North" holds 9 vehicles
    And a vehicle can now be placed at hub "North" and hub "North" holds 10 vehicles
    And a further placement is refused as the hub is full

  @behaviour @TEST_TBD-new-split-of-WW-94-X @AC8 @D-05
  Scenario: [X.09] A start that fails frees no place at the hub
    Given the payment provider refuses every deposit hold
    When marta starts booking "B1"
    Then hub "North" holds 10 vehicles and no placement is possible

  @behaviour @TEST_TBD-new-split-of-WW-94-X @AC2 @D-05
  Scenario: [X.10] A substitution frees the place of the vehicle used, not of the replaced vehicle
    Given the latest telemetry of vehicle "WW-TEST-8701" is 10 percent
    And vehicle "WW-TEST-8702" is eligible at hub "North"
    When marta starts booking "B1"
    Then vehicle "WW-TEST-8702" has no current hub and vehicle "WW-TEST-8701" has current hub "North"
    And hub "North" holds 9 vehicles

  # ===========================================================================================================================
  # Restart and recovery
  # ===========================================================================================================================

  @stub @restart @critical @TEST_TBD-new-split-of-WW-94-X @AC8 @P-4
  Scenario Outline: [R.01] The application is stopped at a point of the start and restarted: nothing is stuck, nothing is duplicated
    Given the application is stopped when <point>
    When the application is started again and the billing reconciler has run until it has nothing to do
    And marta starts booking "B1" again
    Then booking "B1" has exactly 1 active trip, exactly 1 ledger entry of kind "DEPOSIT_HOLD", and funds held for exactly 1 deposit
    And the ledger entry is recorded as accepted
    And no entry is left "PENDING"

    Examples:
      | point                                                                                             |
      | the ledger entry is committed and the provider has not yet been called                              |
      | the provider has executed the hold but the application has not yet read the answer                  |
      | the provider answer was read but the ledger update was not committed                                |
      | the ledger shows the hold accepted but the trip has not been activated                              |

  @stub @restart @critical @TEST_TBD-new-split-of-WW-94-X @AC8c @P-4
  Scenario Outline: [R.02] The application is stopped and the user never comes back: the hold is released
    Given the application is stopped when <point>
    When the application is started again and the clock reaches "2026-12-14T14:15:00Z" and the clock job and the billing reconciler run until they have nothing to do
    Then booking "B1" has status "RELEASED" and no active trip
    And the provider reports funds held for 0 deposits of booking "B1"
    And the ledger entry is final

    Examples:
      | point                                                                                             |
      | the ledger entry is committed and the provider has not yet been called                              |
      | the provider has executed the hold but the application has not yet read the answer                  |
      | the provider answer was read but the ledger update was not committed                                |
      | the ledger shows the hold accepted but the trip has not been activated                              |
      | the provider has executed the void but the application has not yet recorded it                      |

  @stub @restart @TEST_TBD-new-split-of-WW-94-X @AC1 @D-16
  Scenario: [R.03] An activation interrupted inside its transaction leaves no half-started trip
    Given the hold of booking "B1" was accepted and a conflicting lock on vehicle "WW-TEST-8701" blocks the activation
    When the application is stopped while the activation waits, and started again, and the lock is released
    Then no row shows vehicle "WW-TEST-8701" "IN_USE" without an active trip, or an active trip with the vehicle not "IN_USE"
    And hub "North" holds 10 or 9 vehicles consistent with the trip state

  @stub @restart @TEST_TBD-new-split-of-WW-94-X @AC7
  Scenario: [R.04] After downtime the window tick and the release job catch up
    Given the application was down from "13:55" to "14:40"
    When it starts again at "14:40" and the clock job runs
    Then booking "B1" has status "RELEASED" and vehicle "WW-TEST-8701" is "AVAILABLE"

  @stub @restart @TEST_TBD-new-split-of-WW-94-X @AC4
  Scenario: [R.05] Two application instances running the reconciler and the clock job at the same time do not duplicate work
    Given two application instances share the database and the stub
    When both run the clock job and the billing reconciler 20 times at the same instant for a booking with a pending hold that ended without a trip
    Then the stub log shows exactly 1 executed cancellation and no creation after the end
    And the lifecycle history of the vehicle has one row per real change

  # ===========================================================================================================================
  # Ledger invariants and SLO7
  # ===========================================================================================================================

  @behaviour @critical @TEST_TBD-new-split-of-WW-94-X @AC4 @BR14 @D-08
  Scenario: [L.01] Ledger invariant: at most one entry per trip and kind after any sequence of starts
    When the scenario matrix of "concurrency-and-isolation.md" section 5 has run
    Then the number of ledger groups by (trip, kind) with more than 1 entry is 0
    And every trip "IN_PROGRESS" has a ledger entry of kind "DEPOSIT_HOLD" recorded as accepted
    And every ledger entry of kind "DEPOSIT_HOLD" of a booking that ended without a trip is final and holds no funds at the provider

  @stub @critical @TEST_TBD-new-split-of-WW-94-X @AC4 @AC8 @SLO7 @P-5
  Scenario: [L.02] SLO7: after 100 forced retries and timeouts there are no duplicate operations
    Given the SLO7 protocol of "concurrency-and-isolation.md" section 6 with seed "87100"
    When 100 faults are injected and 100 forced client retries are issued across at least 50 start attempts
    Then the harness reports that at least 100 faults and at least 100 retries actually happened
    And duplicate ledger entries are 0
    And PaymentIntents per trip in the stub log are exactly 1 for every trip that reached the provider
    And executed confirmations per PaymentIntent are at most 1 and executed cancellations per PaymentIntent are at most 1
    And trips "IN_PROGRESS" correspond one to one with deposits held at the provider

  @stub @critical @TEST_TBD-new-split-of-WW-94-X @SLO7
  Scenario: [L.03] SLO7 negative control: a deliberately non-idempotent client is detected as producing duplicates
    Given the control client of "concurrency-and-isolation.md" section 6, which creates a new PaymentIntent on every retry and does not record its intent
    When the same fault schedule with seed "87100" is applied to the control client
    Then the oracle reports at least 1 duplicate
    # If the oracle reports 0, the fault schedule or the oracle is blind and L.02 proves nothing.

  @behaviour @TEST_TBD-new-split-of-WW-94-X @SLO7
  Scenario: [L.04] SLO7 oracle self-test: a synthetic log containing known duplicates is flagged
    Given a synthetic ledger with 2 entries for the same trip and kind, and a synthetic stub log with 2 PaymentIntents for one trip
    When the oracle evaluates them
    Then it reports 1 duplicate ledger group and 1 trip with more than one PaymentIntent

  # ===========================================================================================================================
  # Isolation and privacy
  # ===========================================================================================================================

  @behaviour @critical @isolation @TEST_TBD-new-split-of-WW-94-X @AC5 @XD-16
  Scenario: [I.01] An employee of another organization cannot read, start, or release anything of this story's resources
    Given marta started booking "B1" and the ledger holds her deposit entry
    When ines of "Org-B" starts booking "B1" and reads the trip, the ledger and the booking of "B1" by identifier
    Then every response is 404 and none contains data of "Org-A"

  @behaviour @critical @isolation @TEST_TBD-new-split-of-WW-94-X @XD-16
  Scenario: [I.02] Row-level security hides the ledger and trips of one organization from another, using a non-privileged database role
    Given the ledger and trips of "Org-A" and "Org-B" exist
    When a connection with the application role and scope "Org-B" reads the ledger and the trips
    Then it sees 0 rows of "Org-A"
    And with no organization scope it sees 0 rows
    And an insert of a ledger row for "Org-A" under scope "Org-B" is rejected

  @behaviour @isolation @TEST_TBD-new-split-of-WW-94-X @AC6 @AC7 @XD-16
  Scenario: [I.03] The clock job and the reconciler touch only the organization they are bound to
    Given "Org-A" and "Org-B" each have an expired booking with a pending hold
    When the clock job and the reconciler run bound to "Org-A" only
    Then "Org-B" rows and provider holds are unchanged
    When they then run bound to "Org-B"
    Then "Org-B" rows are released and voided

  @stub @isolation @TEST_TBD-new-split-of-WW-94-X @BR12
  Scenario: [I.04] The provider receives no employee name, email or booking details
    When marta starts booking "B1"
    Then no request the stub received contains "marta", her email, her department name or a vehicle identifier
    And the metadata the stub received contains only identifiers of the trip and ledger entry

  @behaviour @isolation @TEST_TBD-new-split-of-WW-94-X @AC4
  Scenario: [I.05] Two employees starting at the same time never share a trip, a ledger entry or a provider hold
    When marta starts booking "B1" and rui starts booking "B4" for another vehicle, synchronised by a barrier
    Then 2 distinct trips, 2 distinct ledger entries and 2 distinct provider holds exist
    And each hold is attributed to the department and organization of its own booking

  # ===========================================================================================================================
  # Layer 3 - Stripe test mode (opt-in, test keys only, NEVER executed in this iteration, never in default CI)
  # ===========================================================================================================================

  # Preconditions for every @testmode scenario: a person supplies a Stripe TEST secret key through the environment; the run refuses to
  # start if the key is not a test key; only Stripe's documented test payment method tokens are used; every PaymentIntent created is
  # cancelled at the end and tagged with the run id; nothing is charged or captured; no real card data.

  @testmode @provider_dependent @critical @TEST_TBD-new-split-of-WW-94-AC1 @AC1
  Scenario: [T.01] provider-dependent: verify in test mode - an accepted test card yields an uncaptured authorization for 10.00 EUR
    When marta starts booking "B1" with the test payment method that Stripe documents as always succeeding
    Then the response status is 201
    And the provider reports an authorization of 10.00 EUR that is not captured
    And no charge exists for it

  @testmode @provider_dependent @TEST_TBD-new-split-of-WW-94-AC8a @AC8
  Scenario Outline: [T.02] provider-dependent: verify in test mode - declined test cards are refused
    When marta starts booking "B1" with the test payment method that Stripe documents as "<kind>"
    Then the response status is 409 and the error code is "PAYMENT_REFUSED"
    And no trip is active and the provider reports funds held for 0 deposits

    Examples:
      | kind                    |
      | generic decline         |
      | insufficient funds      |
      | requiring authentication |

  @testmode @provider_dependent @TEST_TBD-new-split-of-WW-94-AC4 @AC4
  Scenario: [T.03] provider-dependent: verify in test mode - repeating the same request creates one authorization
    When marta starts booking "B1" twice in sequence and 10 times in parallel
    Then the provider shows exactly 1 authorization for the trip of booking "B1"

  @testmode @provider_dependent @TEST_TBD-new-split-of-WW-94-AC8c @AC8 @P-4
  Scenario: [T.04] provider-dependent: verify in test mode - voiding releases the authorization and a second void is harmless
    Given marta started booking "B1" and the trip's hold exists at the provider
    When the booking ends without a trip and the reconciler runs twice
    Then the provider shows the authorization cancelled and no capture, and the ledger entry is final

  @testmode @provider_dependent @TEST_TBD-new-split-of-WW-94-AC8b @AC8
  Scenario: [T.05] provider-dependent: verify in test mode - the application's retry with the same operation key finds the earlier result
    Given the application's request for the hold is replayed with the same idempotency key and the same parameters
    Then the provider answers with the first result and marks it as a replay, creating no second authorization
    And with the same key and different parameters the provider answers with an error and nothing is created

  @testmode @provider_dependent @TEST_TBD-new-split-of-WW-94-X @SLO7
  Scenario: [T.06] provider-dependent: verify in test mode - the stub reproduces the provider's observable behaviour used by the oracles
    Then the recorded test-mode run and the stub produce the same classification for: accepted, declined, requires authentication, replayed key, already-cancelled void, retrieve after create
    # Read-after-write consistency of a retrieve after a create, the shape of declines and of "already cancelled" are assumed, not verified.

  @testmode @provider_dependent @TEST_TBD-new-split-of-WW-94-X @FR-P1
  Scenario: [T.07] provider-dependent: verify in test mode - a live key is refused before any network call
    Given the configured secret key is a fake string that looks like a live key
    When the application starts
    Then the payment client is disabled and no network call to the provider was made

  # ===========================================================================================================================
  # Layer 4 - acceptance evidence (browser, accessibility) - copy/presentation is implementation-owned per Q-23/F-16; preserve the designed states and accessibility oracles.
  # ===========================================================================================================================

  @e2e @TEST_TBD-new-split-of-WW-94-X @AC1 @AC4 @AC8
  Scenario Outline: [E.01] The start screen is usable and accessible in every state
    Given marta is signed in and booking "B1" is ready to start
    When the start screen is in the state "<state>"
    Then an axe scan reports 0 violations of impact serious or critical
    And the outcome is announced to assistive technology without moving focus unexpectedly
    And every control can be reached and operated by keyboard only

    Examples:
      | state                                    |
      | ready to start                           |
      | waiting for the deposit                  |
      | deposit refused, can retry               |
      | no vehicle available                     |
      | payment pending, retry later             |
      | started                                  |

  @e2e @TEST_TBD-new-split-of-WW-94-X @AC4
  Scenario: [E.02] A double click on Start sends one request or is harmlessly repeated, and the screen shows one trip
    When marta double-clicks Start on booking "B1"
    Then the screen shows one started trip and the committed data has 1 trip and 1 ledger entry of kind "DEPOSIT_HOLD"
    And the control is disabled or marked busy while the request runs
