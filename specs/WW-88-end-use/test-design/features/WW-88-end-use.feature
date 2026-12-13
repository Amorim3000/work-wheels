# Draft / Pending independent approval. Designed only: not executed, not approved.
@REQ_WW-88
Feature: End a trip at a hub (US19)
  As an employee
  I want to end my trip at a hub of my organization
  So that the vehicle is available there, my deposit is released and I am never stuck at a full hub

  # Independent test design, 2026-12-13. Written from: Jira WW-88 (AC1-AC6), Product Specification (FR-U4, FR-P1, BR10-BR14,
  # BR18, BR24, BR11, Tables 3.1, 3.4, 3.8, UC4), decisions digest (D-03..D-08, XD-03, XD-05, XD-14, XD-16, XD-22), spec.md
  # (acceptance scenarios, edge cases, FR-xxx) and contracts/ (REST, ports). plan.md, research.md, data-model.md,
  # test-strategy.md and tasks.md were NOT read. Not executed, not approved.
  #
  # Tags. @REQ_WW-88, @TEST_<key> (WW-95 umbrella, or TBD-new-split-of-WW-95), @AC1..@AC6 (Jira criterion), plus:
  #   @critical      BR11/BR12/BR14 money or capacity invariants
  #   @concurrency   run by the race harness of concurrency-and-isolation.md, asserts on COMMITTED data
  #   @isolation     two organizations, non-BYPASSRLS connection
  #   @contract      checks a module boundary, not behaviour a user sees
  #   @pending_po    oracle depends on a decision still open (XD-05, XD-22, Q88-1, Q88-3, Q88-9, PR #80 Q2). Executable steps state only
  #                  what the official rule fixes; the proposal is in "# PROPOSAL:" lines
  #   @pending_afonso engineering/developer-contract detail (Q88-2, Q88-6, Q88-10); same convention
  #   @needs_WW-nn   cannot run before that story exists
  #
  # Fixture (synthetic). Organization "Org-A": default grace 10 min, full-hub allowance 15 min, hubs with straight-line distance
  # from "North" in whole metres:
  #   North   capacity 5 holding 5 (full)       -
  #   South   capacity 4 holding 3 (1 free)    640
  #   Central capacity 4 holding 1 (3 free)   1200
  #   East    capacity 6 holding 2 (4 free)   1200
  #   West    capacity 3 holding 3 (full)     2500
  #   Far     capacity 10 holding 0 (10 free) 4000
  # Organization "Org-B": hub "B-Central" capacity 5 holding 0. "Holding" = vehicles whose current hub is the hub (D-05).
  # Employees "alice" and "bob" (Org-A, department "Research"), "carol" (Org-B). Fleet manager "frank" (Org-A).
  # Trip "T1": alice, vehicle "WW-TEST-8801", booking 09:00-10:00 (60 min), started 09:00, IN_PROGRESS, deposit hold accepted,
  # vehicle has no current hub (in use). Identifiers WW-TEST-88nn are unique to this file.

  Background:
    Given the clock is fixed at "2026-12-14T09:50:00Z"
    And organization "Org-A" with hubs "North" 5 of 5, "South" 3 of 4, "Central" 1 of 4, "East" 2 of 6, "West" 3 of 3 and "Far" 0 of 10
    And the distances from hub "North" are "South" 640, "Central" 1200, "East" 1200, "West" 2500 and "Far" 4000 metres
    And organization "Org-B" with hub "B-Central" 0 of 5
    And employees "alice" and "bob" of "Org-A" and employee "carol" of "Org-B"
    And trip "T1" of "alice" on vehicle "WW-TEST-8801" booked from "09:00" to "10:00", started at "09:00", in progress, with an accepted deposit hold
    And I am signed in as "alice"

  # ---------------------------------------------------------------------------------------------------------------------------
  # AC1 - Ending an active trip at a hub with free space completes it, places the vehicle (available or maintenance), releases the deposit
  # ---------------------------------------------------------------------------------------------------------------------------

  @TEST_TBD-new-split-of-WW-95 @AC1 @critical
  Scenario: Returning to a hub with a free place completes the trip and parks the vehicle
    When I end trip "T1" at hub "South"
    Then the response status is 200
    And trip "T1" has status "COMPLETED", actual end "2026-12-14T09:50:00Z" and end hub "South"
    And vehicle "WW-TEST-8801" is at hub "South" with state "AVAILABLE"
    And hub "South" holds 4 of 4
    And exactly 1 deposit release exists for trip "T1"

  @TEST_TBD-new-split-of-WW-95 @AC1
  Scenario: A vehicle in use has no current hub and gets the end hub on return (D-05)
    Then vehicle "WW-TEST-8801" has no current hub
    And hub "East" holds 2 of 6
    When I end trip "T1" at hub "East"
    Then vehicle "WW-TEST-8801" is at hub "East"
    And hub "East" holds 3 of 6
    And hub "South" holds 3 of 4

  @TEST_TBD-new-split-of-WW-95 @AC1 @critical
  Scenario Outline: The vehicle's condition at return decides available or maintenance (BR18)
    Given vehicle "WW-TEST-8801" has <condition>
    When I end trip "T1" at hub "Far"
    Then the response status is 200
    And trip "T1" has status "COMPLETED"
    And vehicle "WW-TEST-8801" is at hub "Far" with state "<state>"
    And exactly 1 deposit release exists for trip "T1"
    And the response body does not mention maintenance

    Examples:
      | condition                                              | state       |
      | no ticket and no fault                                 | AVAILABLE   |
      | only a cosmetic maintenance ticket                     | AVAILABLE   |
      | only a cosmetic fault in the latest telemetry          | AVAILABLE   |
      | a blocking ticket that was resolved before the return  | AVAILABLE   |
      | an unresolved blocking ticket                          | MAINTENANCE |
      | an active blocking fault in the latest telemetry       | MAINTENANCE |
      | a cosmetic ticket and an active blocking fault         | MAINTENANCE |
      | an unresolved blocking ticket and a cosmetic fault     | MAINTENANCE |

  @TEST_TBD-new-split-of-WW-95 @AC1
  Scenario: A blocking ticket opened during the trip does not stop the trip; the return puts the vehicle in maintenance (D-04)
    When a blocking maintenance ticket is opened on vehicle "WW-TEST-8801" at "09:20"
    Then trip "T1" has status "IN_PROGRESS" and vehicle "WW-TEST-8801" has state "IN_USE"
    When I end trip "T1" at hub "Far"
    Then vehicle "WW-TEST-8801" is at hub "Far" with state "MAINTENANCE"
    And vehicle "WW-TEST-8801" is not offered by availability search for any time
    And no extra charge is recorded for trip "T1" because of the fault

  @TEST_TBD-new-split-of-WW-95 @AC1
  Scenario: A return into maintenance reassigns the vehicle's future booking where an equivalent vehicle exists (D-04, D-17)
    Given vehicle "WW-TEST-8801" has an unresolved blocking ticket
    And "bob" has a confirmed booking of vehicle "WW-TEST-8801" from "11:00" to "12:00" and an equivalent available vehicle "WW-TEST-8802" exists at the same hub and type
    When I end trip "T1" at hub "Far"
    Then the booking of "bob" keeps its id, user and interval
    And the booking of "bob" is assigned to vehicle "WW-TEST-8802" within 5 seconds
    And my response was not delayed by the reassignment

  @TEST_TBD-new-split-of-WW-95 @AC1 @critical
  Scenario: A vehicle already in maintenance stays in maintenance; the return never lifts a restriction
    Given vehicle "WW-TEST-8801" was put in maintenance by another path while in use
    When I end trip "T1" at hub "Far"
    Then the response status is 200
    And vehicle "WW-TEST-8801" is at hub "Far" with state "MAINTENANCE"
    And vehicle "WW-TEST-8801" is not offered by availability search for any time

  @TEST_TBD-new-split-of-WW-95 @AC1
  Scenario: The return does not change whether the vehicle is active
    Given vehicle "WW-TEST-8801" is active
    When I end trip "T1" at hub "Far"
    Then vehicle "WW-TEST-8801" is active

  @TEST_TBD-new-split-of-WW-95 @AC1 @critical
  Scenario Outline: The current effective capacity decides, not the physical one (BR11, XD-03)
    Given hub "<hub>" has physical capacity <physical>, rule capacity <rule> and holds <held> vehicles
    When I end trip "T1" at hub "<hub>"
    Then the response status is <status>
    And hub "<hub>" holds <after> vehicles

    Examples:
      | hub     | physical | rule | held | status | after |
      | Central | 8        | 4    | 3    | 200    | 4     |
      | Central | 8        | 4    | 4    | 409    | 4     |
      | Central | 8        | none | 7    | 200    | 8     |
      | Central | 8        | none | 8    | 409    | 8     |
      | Central | 4        | 4    | 3    | 200    | 4     |

  @TEST_TBD-new-split-of-WW-95 @AC1
  Scenario: A return that fits when the booking was made still needs room now
    Given the capacity rule of hub "South" was 8 when trip "T1" was booked and is 4 now
    When I end trip "T1" at hub "South"
    Then the response status is 200
    And hub "South" holds 4 of 4

  @TEST_TBD-new-split-of-WW-95 @AC1 @pending_po @wip
  Scenario: A blocking fault reported in an old telemetry reading still blocks (Q88-5)
    # PROPOSAL (Q88-5): any age counts, unknown codes block. Official: stale data is never presented as fresh (§3.2.5), final fault-code mapping open.
    # Marked @wip until Q88-5 is answered so it never runs as a tautological 200-only check.
    Given vehicle "WW-TEST-8801" has an active blocking fault in a telemetry reading older than 5 publish intervals
    When I end trip "T1" at hub "Far"
    Then the response status is 200
    And vehicle "WW-TEST-8801" has operational state "MAINTENANCE" (or "AVAILABLE" if Q88-5 rejects stale telemetry)

  @TEST_TBD-new-split-of-WW-95 @AC1 @pending_po
  Scenario: An early return frees quota at the actual end while keeping the vehicle blocked until planned end + turnaround (XD-22)
    # PROPOSAL (XD-22): counted quota range (quota_end) ends at the actual end; blocked_until NEVER shrinks.
    # Official reading: no rule. Steps below assert only what holds in both readings.
    When I end trip "T1" at hub "Far"
    Then trip "T1" has status "COMPLETED"
    And the booking of trip "T1" keeps its planned interval 09:00-10:00 and its blocked_until unchanged
    And exactly 1 deposit release exists for trip "T1"

  # ---------------------------------------------------------------------------------------------------------------------------
  # AC2 - At a full hub the return is refused, the trip stays active, 15 minutes extra once per trip, nearest hub with space shown
  # ---------------------------------------------------------------------------------------------------------------------------

  @TEST_WW-95 @AC2 @critical
  Scenario: A full hub refuses the return, keeps the trip active and grants the extension
    When I end trip "T1" at hub "North"
    Then the response status is 409 with code "HUB_FULL"
    And the response says the extension was granted now
    And the response return-by is "2026-12-14T10:25:00Z"
    And trip "T1" has status "IN_PROGRESS" and no end hub and no actual end
    And vehicle "WW-TEST-8801" has state "IN_USE" and no current hub
    And hub "North" holds 5 of 5
    And no deposit release exists for trip "T1"
    And the booking of trip "T1" is still "STARTED"

  @TEST_WW-95 @AC2
  Scenario: The extension is recorded once per trip even if a second full hub is met
    When I end trip "T1" at hub "North"
    And I end trip "T1" at hub "West"
    Then the second response status is 409 with code "HUB_FULL"
    And the second response says the extension was not granted now
    And the second response return-by is "2026-12-14T10:25:00Z"
    And the extension of trip "T1" was recorded at "2026-12-14T09:50:00Z" and not changed by the second refusal

  @TEST_WW-95 @AC2
  Scenario: The extension applies when the full hub is met after the normal grace has elapsed (P-2)
    Given the clock is fixed at "2026-12-14T10:30:00Z"
    When I end trip "T1" at hub "North"
    Then the response status is 409 with code "HUB_FULL"
    And the response says the extension was granted now
    And trip "T1" has status "IN_PROGRESS"

  @TEST_WW-95 @AC2 @pending_po
  Scenario: Meaning of the return-by instant when the grace has already elapsed (P-2)
    # PROPOSAL (spec): return-by = planned end + grace + 15 min = 10:25, which is already in the past at 10:30.
    # Alternative reading: the 15 minutes run from the refusal (10:45). Jira text: "15 minutes added to the normal overtime grace".
    Given the clock is fixed at "2026-12-14T10:30:00Z"
    When I end trip "T1" at hub "North"
    Then the response return-by is a defined instant
    # exact instant = PO answer

  @TEST_WW-95 @AC2
  Scenario: A refused return at the first full hub leaves the full-hub extension unused by the other trips
    Given trip "T2" of "bob" on vehicle "WW-TEST-8803" booked from "09:00" to "10:00", started and in progress
    When I end trip "T1" at hub "North"
    Then the extension of trip "T2" is not recorded

  @TEST_WW-95 @AC2
  Scenario: The nearest hubs with space are shown, nearest first, never the refused hub or a full one
    When I end trip "T1" at hub "North"
    Then the alternatives are, in this order, "South" with 1 free place at 640 m, then "Central" and "East" at 1200 m
    And the alternatives do not contain "North", "West" or "B-Central"
    And the alternatives contain at most 3 hubs
    And "Far" is not listed because 3 nearer hubs have space

  @TEST_WW-95 @AC2 @pending_afonso
  Scenario: Two hubs at the same distance are listed in a fixed order (Q88-10)
    # PROPOSAL (spec FR-008): distance, then name, then id. Jira: "deterministic ordering". Only determinism is asserted.
    When I end trip "T1" at hub "North" twice, 1 minute apart, with no change of any hub
    Then both alternatives lists are identical, in the same order

  @TEST_WW-95 @AC2
  Scenario: Alternatives follow the real free places at the time of the refusal
    Given hub "South" is full
    When I end trip "T1" at hub "North"
    Then the alternatives are, in this order, "Central", "East" and "Far"

  @TEST_WW-95 @AC2 @pending_afonso
  Scenario: Every other hub is full (BR23 says this should not happen)
    # BR23/D-07: a free place exists somewhere in the organization. If the state is reached anyway the answer is still the refusal.
    Given all hubs of "Org-A" except "North" are full
    When I end trip "T1" at hub "North"
    Then the response status is 409 with code "HUB_FULL"
    And the response alternatives are empty
    And trip "T1" has status "IN_PROGRESS" and the extension is recorded

  @TEST_WW-95 @AC2
  Scenario: After a refusal the retry at a hub with space completes the trip and keeps the extension
    When I end trip "T1" at hub "North"
    And I end trip "T1" at hub "South"
    Then the second response status is 200
    And trip "T1" has status "COMPLETED" and end hub "South"
    And the extension of trip "T1" was recorded at "2026-12-14T09:50:00Z"
    And exactly 1 deposit release exists for trip "T1"

  @TEST_WW-95 @AC2
  Scenario: A listed alternative that fills up before the retry refuses again without a second extension
    When I end trip "T1" at hub "North"
    And another vehicle takes the last free place of hub "South"
    And I end trip "T1" at hub "South"
    Then the second response status is 409 with code "HUB_FULL"
    And the second response says the extension was not granted now

  @TEST_WW-95 @AC2
  Scenario: Hub capacity lowered to the occupancy makes the hub full for the return
    Given the capacity rule of hub "South" is lowered from 4 to 3
    When I end trip "T1" at hub "South"
    Then the response status is 409 with code "HUB_FULL"
    And hub "South" holds 3 of 3

  @TEST_WW-95 @AC2 @pending_po
  Scenario: No exceptional capacity: a full hub stays full even for a return that cannot go elsewhere (XD-05)
    # Official: ADR 0011 rejected a soft limit; BR11 is a hard limit. XD-05 (exceptional capacity for returns) is pending PO,
    # recommendation: reject. If the PO accepts XD-05, this scenario is replaced, not edited.
    Given every hub of "Org-A" is full except "Far", which is unreachable for "alice"
    When I end trip "T1" at hub "North"
    Then the response status is 409 with code "HUB_FULL"
    And hub "North" holds 5 of 5

  @TEST_WW-95 @AC2 @pending_po
  Scenario: A full hub met by an OVERDUE trip (PR #80 Q2)
    # Open: whether the overdue cap and the extension interact, and whether the extension is granted to an overdue trip.
    Given trip "T1" is overdue
    When I end trip "T1" at hub "North"
    Then the response status is 409 with code "HUB_FULL"
    And trip "T1" has not been completed

  # ---------------------------------------------------------------------------------------------------------------------------
  # AC3 - Two returns to the last free place at the same time: only one succeeds, the other gets the full-hub response
  # ---------------------------------------------------------------------------------------------------------------------------

  @TEST_WW-95 @AC3 @concurrency @critical
  Scenario: Two returns race for the last free place of South
    Given trip "T2" of "bob" on vehicle "WW-TEST-8803" booked from "09:00" to "10:00", started and in progress
    When trip "T1" and trip "T2" are ended at hub "South" at the same moment
    Then exactly one response has status 200 and exactly one has status 409 with code "HUB_FULL"
    And exactly one of trips "T1" and "T2" is "COMPLETED" and the other is "IN_PROGRESS" with the extension recorded
    And the persisted holding of hub "South" is 4 of 4
    And exactly 1 deposit release exists in total for trips "T1" and "T2"
    And the vehicle of the refused trip has no current hub and state "IN_USE"

  @TEST_WW-95 @AC3 @concurrency @critical
  Scenario Outline: N returns race for k free places and never exceed the capacity
    Given hub "East" has capacity <capacity> and holds <held> vehicles
    And <n> trips of distinct employees and vehicles are in progress
    When all <n> trips are ended at hub "East" at the same moment, <rounds> times with a fresh fixture each round
    Then in every round exactly <k> trips are "COMPLETED" and <rest> are "IN_PROGRESS" with the extension recorded
    And in every round the persisted holding of hub "East" is <capacity> of <capacity>
    And in every round the number of deposit releases equals the number of completed trips

    Examples:
      | capacity | held | k | n  | rest | rounds |
      | 6        | 5    | 1 | 10 | 9    | 50     |
      | 6        | 3    | 3 | 10 | 7    | 50     |
      | 6        | 0    | 6 | 6  | 0    | 20     |
      | 6        | 6    | 0 | 5  | 5    | 20     |

  @TEST_WW-95 @AC3 @concurrency @critical
  Scenario: A return and a capacity decrease meet on the last place (return during capacity change)
    Given hub "South" has rule capacity 4 and holds 3 vehicles
    When trip "T1" is ended at hub "South" and the rule capacity of "South" is lowered to 3 at the same moment
    Then one of these two outcomes holds, and no other:
      | return                      | capacity change                               | holding of South |
      | 200, trip COMPLETED         | refused, capacity stays 4                     | 4 of 4           |
      | 409 HUB_FULL, trip active   | accepted, capacity is 3                       | 3 of 3           |
    And the persisted holding of "South" never exceeds its persisted effective capacity

  @TEST_WW-95 @AC3 @concurrency
  Scenario: A return and a capacity increase meet: no lost return and no overshoot
    Given hub "North" has rule capacity 5 and holds 5 vehicles
    When trip "T1" is ended at hub "North" and the rule capacity of "North" is raised to 6 at the same moment
    Then one of these outcomes holds: 409 HUB_FULL with capacity 6 and holding 5, or 200 with capacity 6 and holding 6
    And the persisted holding of "North" never exceeds 6

  @TEST_WW-95 @AC3 @concurrency @critical
  Scenario: A return and a relocation compete for the last place (return versus relocation, BR11)
    Given vehicle "WW-TEST-8804" of "Org-A" is available at hub "East", with a relocation ticket to hub "South" in progress
    When trip "T1" is ended at hub "South" and the technician completes the relocation to "South" at the same moment
    Then exactly one of them is accepted and the other gets "HUB_FULL"
    And the persisted holding of hub "South" is 4 of 4

  @TEST_WW-95 @AC3 @concurrency
  Scenario: A vehicle in a trip cannot be relocated, so a return and a relocation of the same vehicle cannot both happen
    When frank opens a relocation ticket of vehicle "WW-TEST-8801" to hub "Far" while trip "T1" is in progress
    Then the response status is 409 with code "VEHICLE_IN_TRIP"
    And vehicle "WW-TEST-8801" has no relocation marker

  @TEST_WW-95 @AC3
  Scenario: A vehicle that has just returned can be relocated like any vehicle at a hub
    Given I ended trip "T1" at hub "Far"
    When frank opens a relocation ticket of vehicle "WW-TEST-8801" from hub "Far" to hub "East"
    Then the response status is 201

  @TEST_WW-95 @AC3 @concurrency
  Scenario: Returns to different hubs do not block or refuse each other
    Given trip "T2" of "bob" on vehicle "WW-TEST-8803" booked from "09:00" to "10:00", started and in progress
    When trip "T1" is ended at hub "South" and trip "T2" is ended at hub "East" at the same moment
    Then both responses have status 200

  @TEST_WW-95 @AC3 @contract
  Scenario: The decision "is there a place" is delegated to the hub capacity service; no second rule exists (admits)
    Given the hub capacity service is replaced by a stub that always admits
    And the stored rows say hub "North" holds 5 of 5
    When I end trip "T1" at hub "North"
    Then the response status is 200
    And the vehicle is parked at "North" exactly as the stub decided

  @TEST_WW-95 @AC3 @contract
  Scenario: The decision "is there a place" is delegated to the hub capacity service; no second rule exists (refuses)
    Given the hub capacity service is replaced by a stub that always answers "full"
    And the stored rows say hub "Far" holds 0 of 10
    When I end trip "T1" at hub "Far"
    Then the response status is 409 with code "HUB_FULL"
    And vehicle "WW-TEST-8801" has no current hub

  @TEST_WW-95 @AC3 @contract
  Scenario: Architecture rule: no capacity arithmetic outside the organization module
    # ArchUnit-level, see concurrency-and-isolation.md section C. Statement checked on the compiled classes of booking and fleet.
    Then no class of module "booking" reads the capacity, rule capacity or occupancy of a hub
    And no class of module "fleet" other than the existing placement path compares a hub occupancy with a capacity
    And every acceptance of a return into a hub goes through the single capacity service of module "organization"

  # ---------------------------------------------------------------------------------------------------------------------------
  # AC4 - Returning to an unknown hub or one from another organization is refused
  # ---------------------------------------------------------------------------------------------------------------------------

  @TEST_TBD-new-split-of-WW-95 @AC4 @critical
  Scenario: An unknown hub is refused and nothing changes
    When I end trip "T1" at hub "00000000-0000-4000-8000-000000000404"
    Then the response status is 404 with code "HUB_NOT_FOUND"
    And trip "T1" has status "IN_PROGRESS"
    And vehicle "WW-TEST-8801" has state "IN_USE" and no current hub
    And no deposit release exists for trip "T1"
    And the extension of trip "T1" is not recorded

  @TEST_TBD-new-split-of-WW-95 @AC4 @isolation @critical
  Scenario: A hub of another organization is refused with the same answer as an unknown hub
    When I end trip "T1" at hub "B-Central"
    Then the response status is 404 with code "HUB_NOT_FOUND"
    And the response body is identical to the one for an unknown hub, except for request-specific fields
    And hub "B-Central" holds 0 of 5
    And trip "T1" has status "IN_PROGRESS" and vehicle "WW-TEST-8801" has no current hub

  @TEST_TBD-new-split-of-WW-95 @AC4 @isolation
  Scenario: The answer for another organization's hub does not reveal whether that hub is full
    Given hub "B-Central" of "Org-B" is full
    When I end trip "T1" at hub "B-Central"
    Then the response status is 404 with code "HUB_NOT_FOUND"
    And the extension of trip "T1" is not recorded

  @TEST_TBD-new-split-of-WW-95 @AC4
  Scenario Outline: A hub id that is missing or not a hub id
    When I end trip "T1" with hub id <value>
    Then the response status is <status>
    And trip "T1" has status "IN_PROGRESS"

    Examples:
      | value              | status |
      | (field missing)    | 422    |
      | ""                 | 422    |
      | "not-a-uuid"       | 404    |

  @TEST_TBD-new-split-of-WW-95 @AC4 @isolation
  Scenario Outline: A trip that is not mine, does not exist or is not a trip yet
    Given <situation>
    When I end trip "<trip>" at hub "South"
    Then the response status is <status> with code "<code>"
    And hub "South" holds 3 of 4

    Examples:
      | situation                                   | trip   | status | code             |
      | trip "T3" of "bob" is in progress           | T3     | 404    | TRIP_NOT_FOUND   |
      | trip "T4" of "carol" in Org-B is in progress| T4     | 404    | TRIP_NOT_FOUND   |
      | no trip has this id                         | random | 404    | TRIP_NOT_FOUND   |

    # The trip states STARTING and START_FAILED and the 404 for them exist in no requirement (WW-87 trip attempt design): pending.
    @pending_afonso
    Examples:
      | situation                                   | trip   | status | code             |
      | trip "T5" of "alice" is "STARTING"          | T5     | 404    | TRIP_NOT_FOUND   |
      | trip "T6" of "alice" is "START_FAILED"      | T6     | 404    | TRIP_NOT_FOUND   |

  @TEST_TBD-new-split-of-WW-95 @AC4 @isolation
  Scenario: Another person's trip and another organization's hub together: the trip answer comes first
    Given trip "T3" of "bob" is in progress
    When I end trip "T3" at hub "B-Central"
    Then the response status is 404 with code "TRIP_NOT_FOUND"

  @TEST_TBD-new-split-of-WW-95 @AC4
  Scenario Outline: Only an authenticated employee may end a trip
    Given I am <who>
    When I end trip "T1" at hub "South"
    Then the response status is <status>
    And trip "T1" has status "IN_PROGRESS"

    Examples:
      | who                         | status |
      | not signed in               | 401    |
      | signed in as "frank" (fleet manager) | 403 |
      | signed in as a client manager of "Org-A" | 403 |

  # ---------------------------------------------------------------------------------------------------------------------------
  # AC5 - Ending the trip twice completes it once and releases the deposit once
  # ---------------------------------------------------------------------------------------------------------------------------

  @TEST_WW-95 @AC5 @critical
  Scenario: The same end request twice completes once and releases once
    When I end trip "T1" at hub "South"
    And I end trip "T1" at hub "South"
    Then both responses have status 200 and the same body
    And trip "T1" completed exactly once, actual end "2026-12-14T09:50:00Z"
    And hub "South" holds 4 of 4
    And exactly 1 deposit release exists for trip "T1"

  @TEST_WW-95 @AC5
  Scenario: A repeat later in time changes nothing (lost response, retry after 5 minutes)
    When I end trip "T1" at hub "South"
    And the clock moves to "2026-12-14T09:55:00Z"
    And I end trip "T1" at hub "South"
    Then trip "T1" has actual end "2026-12-14T09:50:00Z"
    And exactly 1 deposit release exists for trip "T1"

  @TEST_WW-95 @AC5
  Scenario: A repeat is answered even if the hub has meanwhile become full
    When I end trip "T1" at hub "South"
    And hub "South" is lowered to capacity 3
    And I end trip "T1" at hub "South"
    Then the second response status is 200

  @TEST_WW-95 @AC5 @concurrency @critical
  Scenario: Two simultaneous end requests for the same trip complete it once
    When 2 requests to end trip "T1" at hub "South" are sent at the same moment, 50 times with a fresh fixture each time
    Then in every round both responses are 200 with the same body, or one is 200 and the other is a retryable "busy" answer
    And in every round trip "T1" completed exactly once
    And in every round exactly 1 deposit release exists for trip "T1"
    And in every round hub "South" holds 4 of 4

  @TEST_WW-95 @AC5 @concurrency
  Scenario: Ten simultaneous end requests for the same trip complete it once
    When 10 requests to end trip "T1" at hub "Far" are sent at the same moment
    Then trip "T1" completed exactly once and hub "Far" holds 1 of 10
    And exactly 1 deposit release exists for trip "T1"

  @TEST_WW-95 @AC5 @pending_afonso
  Scenario: A repeat for the same completed trip with another hub (Q88-2)
    # PROPOSAL (spec): 409 TRIP_COMPLETED_AT_OTHER_HUB. Only "no change" is asserted for every correct implementation.
    When I end trip "T1" at hub "South"
    And I end trip "T1" at hub "Far"
    Then trip "T1" is "COMPLETED" with end hub "South"
    And hub "Far" holds 0 of 10
    And exactly 1 deposit release exists for trip "T1"

  @TEST_WW-95 @AC5
  Scenario: A recovered trip cannot be ended
    Given trip "T1" has been recovered by an operator
    When I end trip "T1" at hub "South"
    Then the response status is 409 with code "TRIP_NOT_ACTIVE"
    And hub "South" holds 3 of 4

  @TEST_WW-95 @AC5 @pending_po
  Scenario: A user ends an OVERDUE trip (Q88-3)
    # PROPOSAL (spec): accepted, vehicle returned, release requested. Open: deposit capture vs release (BR12/BR25), recovery ticket.
    Given trip "T1" is overdue
    When I end trip "T1" at hub "South"
    Then the response is one of 200 or 409 with a stable code, and the trip state and the vehicle state agree with it

  # --- Deposit release and the provider (BR12, BR14, UC4, SLO7) ---

  @TEST_WW-95 @AC5 @critical
  Scenario: The release is recorded before the provider is called and the provider failure never fails the return
    Given the payment provider is down
    When I end trip "T1" at hub "South"
    Then the response status is 200
    And trip "T1" has status "COMPLETED" and vehicle "WW-TEST-8801" is at hub "South"
    And the deposit release of trip "T1" is recorded with state "PENDING"

  @TEST_WW-95 @AC5 @critical
  Scenario Outline: A provider failure ends in a single release
    Given the payment provider <failure>
    When I end trip "T1" at hub "South"
    And the provider recovers and the release is retried <retries> times
    Then the provider received the release for trip "T1" with one idempotency key built from trip and kind
    And the net effect at the provider is exactly 1 release
    And exactly 1 deposit release exists for trip "T1" and its state is "SUCCEEDED"

    Examples:
      | failure                                                 | retries |
      | rejects the first call, then accepts                    | 1       |
      | rejects the first 3 calls, then accepts                 | 3       |
      | times out after executing the release, then answers "already released" for the same key | 1 |
      | times out before executing, then accepts                | 1       |

  @TEST_WW-95 @AC5
  Scenario: A slow provider does not delay the user (SLO7)
    Given the payment provider answers after 30 seconds
    When I end trip "T1" at hub "South"
    Then the response status is 200 within 2 seconds

  @TEST_WW-95 @AC5 @critical
  Scenario: A restart between the commit and the provider call still ends in one release
    Given I ended trip "T1" at hub "South" and the application stopped before the provider was called
    When the application restarts
    Then the deposit release of trip "T1" is sent to the provider exactly once, and its state becomes "SUCCEEDED"
    And trip "T1" is still "COMPLETED" once

  @TEST_WW-95 @AC5 @critical
  Scenario: A crash inside the end transaction leaves no trace and the retry succeeds
    Given the application stops after the vehicle was parked and before the transaction commits
    When the application restarts and I end trip "T1" at hub "South"
    Then the response status is 200
    And hub "South" holds 4 of 4 and exactly 1 deposit release exists for trip "T1"

  @TEST_WW-95 @AC5 @pending_afonso
  Scenario: No deposit hold exists for the trip (Q88-6)
    # PROPOSAL (spec): return succeeds, no release row, alert metric. Alternative: return refused. Only the invariant "no duplicate, trip consistent" is certain.
    Given trip "T1" has no accepted deposit hold
    When I end trip "T1" at hub "South"
    Then at most 1 deposit release exists for trip "T1"
    And trip "T1" and vehicle "WW-TEST-8801" are consistent: both ended or both unchanged

  @TEST_WW-95 @AC5 @isolation
  Scenario: A release is only recorded on the trip's own organization and never on an unrelated trip
    Given trip "T4" of "carol" in Org-B is in progress with an accepted deposit hold
    When I end trip "T1" at hub "South"
    Then no deposit release exists for trip "T4"

  # ---------------------------------------------------------------------------------------------------------------------------
  # AC6 - 5 minutes before the planned end and at the end: "return by HH:MM" (BR13, warnings only)
  # ---------------------------------------------------------------------------------------------------------------------------

  @TEST_TBD-new-split-of-WW-95 @AC6
  Scenario Outline: The 5-minute warning for a 60-minute trip (booking 09:00-10:00)
    Given the clock is fixed at "<time>"
    When I read trip "T1"
    Then the warnings contain "END_APPROACHING": <first>

    Examples:
      | time                   | first |
      | 2026-12-14T09:54:59Z   | no    |
      | 2026-12-14T09:55:00Z   | yes   |
      | 2026-12-14T09:59:59Z   | yes   |
      | 2026-12-14T10:00:00Z   | no    |

  @TEST_TBD-new-split-of-WW-95 @AC6
  Scenario Outline: The warning at the end of the trip
    Given the clock is fixed at "<time>"
    When I read trip "T1"
    Then the warnings contain "RETURN_BY": <second>

    Examples:
      | time                   | second |
      | 2026-12-14T09:59:59Z   | no     |
      | 2026-12-14T10:00:00Z   | yes    |
      | 2026-12-14T10:05:00Z   | yes    |

  @TEST_TBD-new-split-of-WW-95 @AC6 @pending_po
  Scenario: Which time "return by HH:MM" shows (Q88-1)
    # PROPOSAL (spec): planned end + grace (10:10), ADR 0012 "the end of the grace". Jira AC6 can be read as the planned end 10:00.
    Given the clock is fixed at "2026-12-14T10:00:00Z"
    When I read trip "T1"
    Then the "RETURN_BY" warning shows a time that is exactly one of "10:00" or "10:10", formatted HH:MM in the organization's time zone

  @TEST_TBD-new-split-of-WW-95 @AC6
  Scenario Outline: The 5-minute warning only exists for bookings longer than 15 minutes (BR13)
    Given trip "T7" of "alice" booked from "09:00" to "<end>", started at "09:00" and in progress
    And the clock is fixed at "<end minus 5>"
    When I read trip "T7"
    Then the warnings contain "END_APPROACHING": <warned>

    Examples:
      | end   | end minus 5 | warned |
      | 09:15 | 09:10       | no     |
      | 09:16 | 09:11       | yes    |
      | 09:30 | 09:25       | yes    |

  @TEST_TBD-new-split-of-WW-95 @AC6
  Scenario: The end warning also exists for a short booking
    Given trip "T7" of "alice" booked from "09:00" to "09:15", started at "09:00" and in progress
    And the clock is fixed at "2026-12-14T09:15:00Z"
    When I read trip "T7"
    Then the warnings contain "RETURN_BY": yes

  # Planned end + 10 grace + 15 extension (D-06); which time "return by" shows is Q88-1 (pending PO).
  @TEST_TBD-new-split-of-WW-95 @AC6 @pending_po
  Scenario: After a full-hub extension the return-by time includes the extra 15 minutes
    Given I ended trip "T1" at hub "North" and met a full hub at "2026-12-14T10:02:00Z"
    And the clock is fixed at "2026-12-14T10:03:00Z"
    When I read trip "T1"
    Then the trip return-by is "2026-12-14T10:25:00Z"
    And the trip extension was granted at "2026-12-14T10:02:00Z"

  @TEST_TBD-new-split-of-WW-95 @AC6
  Scenario Outline: No overtime is flagged before the end of the grace and none at exactly the end of it (BR13)
    Given the clock is fixed at "<time>"
    When I read trip "T1"
    Then the warnings contain "OVERTIME_RUNNING": <running>

    Examples:
      | time                   | running |
      | 2026-12-14T10:09:59Z   | no      |
      | 2026-12-14T10:10:00Z   | no      |
      | 2026-12-14T10:10:01Z   | yes     |

  @TEST_TBD-new-split-of-WW-95 @AC6 @pending_po @wip
  Scenario: Reminders every 15 minutes while overtime runs (BR13, Q88-9)
    # Product Spec BR13 lists them; Jira AC6 lists only two warnings. Marked @wip until Q88-9 is answered.
    Given the clock is fixed at "2026-12-14T10:25:00Z"
    When I read trip "T1"
    Then the response status is 200
    And the warnings include the 15-minute overtime reminder if Q88-9 is in scope for WW-88

  @TEST_TBD-new-split-of-WW-95 @AC6
  Scenario: Warnings are computed from the clock, with no hidden state
    Given the application restarts at "2026-12-14T09:56:00Z"
    When I read trip "T1"
    Then the warnings contain "END_APPROACHING": yes

  @TEST_TBD-new-split-of-WW-95 @AC6
  Scenario: A completed trip and another person's trip show no warnings
    When I end trip "T1" at hub "South"
    And I read trip "T1"
    Then the warnings are empty and the trip return-by is empty
    When I sign in as "bob" and read trip "T1"
    Then the response status is 404 with code "TRIP_NOT_FOUND"

  @TEST_TBD-new-split-of-WW-95 @AC6 @e2e
  Scenario: The end-of-trip screen warns, offers a hub list and is accessible
    Given I am on the active-trip screen of trip "T1" in the browser at "09:56"
    Then I see a warning with the return-by time in a polite live region, in text and not by colour only
    When I choose hub "North" and confirm
    Then I see the full-hub message with alternatives "South", "Central", "East" and I can choose one of them
    When I choose "South" and confirm
    Then I see the completed confirmation within 3 screens from "end"
    And the axe check reports no serious or critical violation on every screen

  # ---------------------------------------------------------------------------------------------------------------------------
  # Hand-off to overtime / overdue (WW-118), reports (WW-24, WW-89, WW-90) and booking (WW-30). Not Jira ACs; from spec.md and contracts.
  # ---------------------------------------------------------------------------------------------------------------------------

  @TEST_TBD-new-split-of-WW-95 @AC1 @contract
  Scenario: A completed return gives the settlement the facts it needs, once
    When I end trip "T1" at hub "South"
    And I end trip "T1" at hub "South"
    Then the settlement received the facts of trip "T1" exactly once, with planned end "10:00", actual end "09:50", extension not granted and department "Research"

  @TEST_TBD-new-split-of-WW-95 @AC1 @contract
  Scenario: A failing settlement hook rolls the return back; nothing is half done
    Given the settlement hook fails with a technical error
    When I end trip "T1" at hub "South"
    Then the response is a retryable server error
    And trip "T1" has status "IN_PROGRESS" and vehicle "WW-TEST-8801" has no current hub and hub "South" holds 3 of 4

  @TEST_TBD-new-split-of-WW-95 @AC1
  Scenario: A late return is accepted and WW-88 itself charges no overtime
    Given the clock is fixed at "2026-12-14T10:40:00Z"
    When I end trip "T1" at hub "South"
    Then the response status is 200
    And exactly 1 deposit release exists for trip "T1"
    # overtime amounts are asserted in the WW-118 / WW-122 scenarios, not here

  @TEST_TBD-new-split-of-WW-95 @AC5 @needs_WW-118 @concurrency
  Scenario: A return and the overdue job meet on the same trip
    When trip "T1" is ended at hub "South" and the overdue job marks trip "T1" overdue at the same moment
    Then trip "T1" is "COMPLETED" once, or "OVERDUE" and then completed by the return, and never "RECOVERED" or lost
    And exactly 1 deposit release exists for trip "T1"

  @TEST_TBD-new-split-of-WW-95 @AC5 @needs_WW-118
  Scenario: The overdue job running twice marks the trip once
    Given trip "T1" is past its overdue limit
    When the overdue job runs twice
    Then trip "T1" changed to "OVERDUE" once

  @TEST_TBD-new-split-of-WW-95 @AC1 @needs_WW-24
  Scenario: Completed trips are readable by reports with department and real times; others are not
    Given trip "T1" is ended at hub "South" and trip "T3" of "bob" is still in progress
    When the department usage history for "Research" is read for "2026-12-14"
    Then it contains trip "T1" with actual start "09:00" and actual end "09:50"
    And it does not contain trip "T3"
    And it contains trip "T1" once even after the end request was repeated

  @TEST_TBD-new-split-of-WW-95 @AC1 @pending_po @needs_WW-24
  Scenario: Recovered trips in department usage (XD-19)
    # Open: recovered trips may be excluded. Executable part: a recovered trip is not a completed trip.
    Given trip "T1" has been recovered by an operator
    Then trip "T1" is not "COMPLETED"

  # ---------------------------------------------------------------------------------------------------------------------------
  # Isolation across organizations and users (XD-16)
  # ---------------------------------------------------------------------------------------------------------------------------

  @TEST_TBD-new-split-of-WW-95 @AC4 @isolation @critical
  Scenario: Two organizations return at the same time without touching each other
    Given trip "T4" of "carol" in Org-B on vehicle "WW-TEST-8890" is in progress
    When "alice" ends trip "T1" at hub "South" and "carol" ends trip "T4" at hub "B-Central" at the same moment
    Then both responses have status 200
    And hub "B-Central" holds 1 of 5 and hub "South" holds 4 of 4

  @TEST_TBD-new-split-of-WW-95 @AC4 @isolation @critical
  Scenario: With the application's own database role, an organization sees only its own rows
    When I query the trip, ledger and hub tables as the application role scoped to "Org-A" after the returns of "T1" and "T4"
    Then no row of "Org-B" is visible and no row of "Org-A" is visible when scoped to "Org-B"
    And an insert into the trip table with another organization's scope is rejected by the database
