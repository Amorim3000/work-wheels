@REQ_WW-33
Feature: Relocate vehicles between hubs of one organization (US13)
  As a fleet operations manager
  I want to open relocation tickets that a technician carries out
  So that vehicles are where demand is, without ever breaking a hub's capacity

  # Independent test design, 2026-12-11, written from the requirements only (spec.md, contracts/, data-model.md, the decision
  # register review-decisions-i4.md incl. XD-13, XD-14, XD-17 and the answers received in the team PRs, product-baseline.md BR11,
  # BR17, BR23, ADR 0003/0011/0013). No WW-33 implementation exists. Not executed.
  #
  # Ticket steps reuse the wording of the WW-116/WW-35 features (origin/WW-35-update-and-resolve-maintenance-tickets), read only for
  # phrasing: "technician X starts work on / resolves the ... ticket of vehicle Y", "the history of ... is ...". The oracles come
  # from WW-33's requirements and the PO decision that ASSIGNED -> IN_PROGRESS -> RESOLVED is mandatory (PR #106, 2026-12-09).
  #
  # Tags. @REQ_WW-33; every scenario carries @TEST_pending and its Jira criterion id @AC1..@AC5. Rules that are not a Jira criterion
  # (authorization, validation) are linked to the closest criterion and carry their decision id.
  #   @pending_po      depends on XD-13 (AC2/AC3 rewording) or Q2/Q4/Q5. Executable steps state only what the official rule (Jira
  #                    AC as written) fixes; the proposal is in "# PROPOSAL:" comment lines.
  #   @open_question   rule marked open in review-questions.md (Q11); executable, but its oracle may change.
  #   @concurrency     executed by the race harness of concurrency-and-isolation.md, not by a single Cucumber thread.
  #   @needs_WW-nn     cannot run before that story exists.
  #
  # Fixture. Organization "Org-A" with hubs "North" (capacity 10, holding 10 vehicles) and "South" (capacity 8, holding 7), and a hub
  # "East" (capacity 4, holding 0); organization "Org-B" with hub "B-Central". Technicians "carlos.mendes" and "bruno.sousa".
  # Identifiers WW-TEST-33nn unique to this file. Hub counts = vehicles whose current hub is the hub (XD-13). Synthetic data only.
  # Every scenario needs WW-105 (hubs, currentHub, capacity check) and WW-116/WW-35 (tickets, transitions, history).

  Background:
    Given the clock is fixed at "2026-12-14T09:00:00Z"
    And organization "Org-A" with hub "North" of capacity 10 holding 10 vehicles, hub "South" of capacity 8 holding 7 vehicles and hub "East" of capacity 4 holding 0 vehicles
    And organization "Org-B" with hub "B-Central" of capacity 5 holding 2 vehicles
    And I am signed in as a fleet manager

  # ---------------------------------------------------------------------------------------------------------------------------
  # AC1 — A fleet manager creates a relocation ticket and assigns it to a technician
  # ---------------------------------------------------------------------------------------------------------------------------

  @TEST_pending @AC1
  Scenario: A relocation between two hubs of one organization is stored and assigned
    Given an active vehicle "WW-TEST-3301" of "Org-A" in state "AVAILABLE" at hub "North"
    When I open a relocation of vehicle "WW-TEST-3301" from hub "North" to hub "South" with priority "P2"
    Then the response status is 201
    And the relocation ticket of vehicle "WW-TEST-3301" has kind "RELOCATION", origin "North", destination "South" and status "OPEN"
    And the relocation ticket of vehicle "WW-TEST-3301" is not blocking
    When I assign the relocation ticket of vehicle "WW-TEST-3301" to technician "carlos.mendes"
    Then the response status is 200
    And the relocation ticket of vehicle "WW-TEST-3301" has status "ASSIGNED" and assignee "carlos.mendes"
    And the history of the relocation ticket of vehicle "WW-TEST-3301" is "OPENED, ASSIGNED"
    And the vehicle "WW-TEST-3301" has state "AVAILABLE"
    And the vehicle "WW-TEST-3301" is active
    And hub "North" holds 10 of 10
    And hub "South" holds 7 of 8

  @TEST_pending @AC1 @Q7 @FR-015
  Scenario Outline: The WW-116 priority and SLA apply and a relocation never blocks the vehicle
    Given an active vehicle "<vehicle>" of "Org-A" in state "AVAILABLE" at hub "North"
    When I open a relocation of vehicle "<vehicle>" from hub "North" to hub "South" with priority "<priority>"
    Then the response status is 201
    And the relocation ticket deadline is <hours> hours after its creation
    And the vehicle "<vehicle>" has state "AVAILABLE"

    Examples:
      | vehicle      | priority | hours |
      | WW-TEST-3302 | P1       | 4     |
      | WW-TEST-3303 | P2       | 24    |
      | WW-TEST-3304 | P3       | 72    |

  @TEST_pending @AC1 @Q7
  Scenario: The client cannot make a relocation blocking
    Given an active vehicle "WW-TEST-3305" of "Org-A" in state "AVAILABLE" at hub "North"
    When I open a relocation of vehicle "WW-TEST-3305" from hub "North" to hub "South" with body field "blocking" set to true
    Then the relocation ticket of vehicle "WW-TEST-3305" is not blocking
    And the vehicle "WW-TEST-3305" has state "AVAILABLE"

  @TEST_pending @AC1
  Scenario: An inactive Available vehicle can be relocated and its flag is never changed
    Given an inactive vehicle "WW-TEST-3306" of "Org-A" in state "AVAILABLE" at hub "North"
    When I open a relocation of vehicle "WW-TEST-3306" from hub "North" to hub "South" with priority "P3"
    Then the response status is 201
    And the vehicle "WW-TEST-3306" is inactive

  @TEST_pending @AC1 @Q6
  Scenario: An identical request returns the existing relocation; a different route is refused
    Given an active vehicle "WW-TEST-3307" of "Org-A" in state "AVAILABLE" at hub "North"
    And I have opened a relocation of vehicle "WW-TEST-3307" from hub "North" to hub "South"
    When I open a relocation of vehicle "WW-TEST-3307" from hub "North" to hub "South" with priority "P2"
    Then the response status is 200
    And the response is the existing relocation ticket of vehicle "WW-TEST-3307"
    When I open a relocation of vehicle "WW-TEST-3307" from hub "North" to hub "East" with priority "P2"
    Then the response status is 409
    And the error code is "RELOCATION_ALREADY_OPEN"
    And vehicle "WW-TEST-3307" has exactly 1 unresolved relocation ticket, to hub "South"

  @TEST_pending @AC1 @FR-004
  Scenario Outline: An invalid relocation request is a validation error and stores nothing
    Given an active vehicle "WW-TEST-3308" of "Org-A" in state "AVAILABLE" at hub "North"
    When I open a relocation with vehicle "<vehicle>", origin "<origin>" and destination "<destination>"
    Then the response status is 422
    And the error code is "VALIDATION_FAILED"
    And the error lists field "<field>"
    And vehicle "WW-TEST-3308" has 0 tickets

    Examples:
      | vehicle      | origin | destination | field            |
      | WW-TEST-3308 | North  | North       | destinationHubId |
      |              | North  | South       | vehicleId        |
      | WW-TEST-3308 | North  |             | destinationHubId |

  @TEST_pending @AC1 @BR17 @XD-14
  Scenario: A route to a hub of another organization is refused and nothing is stored
    Given an active vehicle "WW-TEST-3309" of "Org-A" in state "AVAILABLE" at hub "North"
    When I open a relocation of vehicle "WW-TEST-3309" from hub "North" to hub "B-Central" with priority "P2"
    Then the response status is 409
    And the error code is "HUB_NOT_IN_VEHICLE_ORGANIZATION"
    And vehicle "WW-TEST-3309" has 0 tickets
    And hub "B-Central" holds 2 of 5

  @TEST_pending @AC1
  Scenario Outline: The origin must be the vehicle's current hub
    Given <vehicle setup>
    When I open a relocation of vehicle "<vehicle>" from hub "North" to hub "South" with priority "P2"
    Then the response status is 409
    And the error code is "ORIGIN_MISMATCH"
    And vehicle "<vehicle>" has 0 tickets

    Examples:
      | vehicle      | vehicle setup                                                                 |
      | WW-TEST-3310 | an active vehicle "WW-TEST-3310" of "Org-A" in state "AVAILABLE" at hub "South" |
      | WW-TEST-3311 | an active vehicle "WW-TEST-3311" of "Org-A" in state "AVAILABLE" with no current hub |
      # spec.md edge case: an unallocated vehicle is ORIGIN_MISMATCH (check order with HUB_NOT_IN_VEHICLE_ORGANIZATION: README F-02)
      | WW-TEST-3312 | an unallocated vehicle "WW-TEST-3312" in state "AVAILABLE"                     |

  @TEST_pending @AC1 @XD-14
  Scenario Outline: Unknown ids are 404 and store nothing
    When I open a relocation with vehicle id "<vehicle id>", origin "<origin>" and destination "<destination>"
    Then the response status is 404
    And the error code is "<code>"

    Examples:
      | vehicle id                           | origin                               | destination                          | code              |
      | 00000000-0000-0000-0000-000000003399 | North                                | South                                | VEHICLE_NOT_FOUND |
      | WW-TEST-3301                         | North                                | 00000000-0000-0000-0000-000000003398 | HUB_NOT_FOUND     |

  @TEST_pending @AC1 @FR-016 @XD-14
  Scenario Outline: Only a fleet manager opens or assigns relocations
    Given an active vehicle "WW-TEST-3313" of "Org-A" in state "AVAILABLE" at hub "North"
    And I am signed in as <role>
    When I open a relocation of vehicle "WW-TEST-3313" from hub "North" to hub "South" with priority "P2"
    Then the response status is 403
    And vehicle "WW-TEST-3313" has 0 tickets

    Examples:
      | role                                |
      | a client manager of "Org-A"         |
      | an employee of "Org-A"              |
      | technician "carlos.mendes"          |
      | an admin                            |

  # ---------------------------------------------------------------------------------------------------------------------------
  # AC2 — The vehicle stays at its origin (Jira: until completion; proposed, XD-13: until the technician starts)
  # ---------------------------------------------------------------------------------------------------------------------------

  @TEST_pending @AC2
  Scenario: While the relocation is Open or Assigned the vehicle is at its origin and no count changes
    Given an active vehicle "WW-TEST-3320" of "Org-A" in state "AVAILABLE" at hub "North"
    When I open a relocation of vehicle "WW-TEST-3320" from hub "North" to hub "South" with priority "P2"
    Then the vehicle "WW-TEST-3320" has current hub "North"
    And hub "North" holds 10 of 10
    And hub "South" holds 7 of 8
    When I assign the relocation ticket of vehicle "WW-TEST-3320" to technician "carlos.mendes"
    Then the vehicle "WW-TEST-3320" has current hub "North"
    And hub "North" holds 10 of 10
    And hub "South" holds 7 of 8

  @TEST_pending @AC2 @pending_po @XD-13 @Q1
  Scenario: Starting the relocation (where the vehicle is during the move)
    # Official (Jira AC2 as written): the vehicle stays at its origin until the relocation is completed. Official workflow (PO,
    # PR #106): ASSIGNED -> IN_PROGRESS is mandatory and recorded.
    Given an active vehicle "WW-TEST-3321" of "Org-A" in state "AVAILABLE" at hub "North"
    And a relocation of vehicle "WW-TEST-3321" from hub "North" to hub "South" assigned to technician "carlos.mendes"
    When technician "carlos.mendes" starts work on the relocation ticket of vehicle "WW-TEST-3321"
    Then the response status is 200
    And the relocation ticket of vehicle "WW-TEST-3321" has status "IN_PROGRESS"
    And the history of the relocation ticket of vehicle "WW-TEST-3321" is "OPENED, ASSIGNED, IN_PROGRESS"
    And the change is recorded with technician "carlos.mendes" and a time
    And hub "South" holds 7 of 8
    And the vehicle "WW-TEST-3321" has current hub "North"
    And hub "North" holds 10 of 10
    # PROPOSAL (XD-13, Q1=B): replace the last two steps with
    # And the vehicle "WW-TEST-3321" has no current hub and is in transit to hub "South"
    # And hub "North" holds 9 of 10
    # And a return of another vehicle of "Org-A" to hub "North" is accepted (North 10 of 10)

  @TEST_pending @AC2 @pending_po @Q2 @needs_WW-30
  Scenario: Starting a relocation of a vehicle with a booking that has not ended
    # Official: the Jira ACs do not cover bookings at start. What holds either way: the relocation never cancels, changes or
    # reassigns a booking (spec "this story never cancels, changes or reassigns bookings"; ADR 0003 vehicle row lock).
    Given an active vehicle "WW-TEST-3322" of "Org-A" in state "AVAILABLE" at hub "North"
    And a confirmed booking "BK-3322" on vehicle "WW-TEST-3322" from "2026-12-15T10:00:00Z" to "2026-12-15T11:00:00Z"
    And a relocation of vehicle "WW-TEST-3322" from hub "North" to hub "South" assigned to technician "carlos.mendes"
    When technician "carlos.mendes" starts work on the relocation ticket of vehicle "WW-TEST-3322"
    Then booking "BK-3322" is "CONFIRMED" on vehicle "WW-TEST-3322" from "2026-12-15T10:00:00Z" to "2026-12-15T11:00:00Z"
    # PROPOSAL (Q2=A):
    # Then the response status is 409
    # And the error code is "VEHICLE_HAS_BOOKINGS"
    # And the relocation ticket of vehicle "WW-TEST-3322" has status "ASSIGNED"
    # And the history of the relocation ticket of vehicle "WW-TEST-3322" is "OPENED, ASSIGNED"
    # And the vehicle "WW-TEST-3322" has current hub "North"
    # Boundary (test-strategy.md:26): a booking that ended exactly at the start instant does not block; one ending one minute later
    # does. Examples: booking 08:00-09:00 with start at 09:00 -> start accepted; booking 08:00-09:01 -> VEHICLE_HAS_BOOKINGS.

  @TEST_pending @AC2 @pending_po @XD-13 @Q2 @needs_WW-30 @needs_WW-87
  Scenario: A vehicle on a started relocation is not used by a booking or a trip
    # Official: no rule (under Jira AC2 the vehicle is still at its origin). What holds either way: the relocation stays IN_PROGRESS.
    Given an active vehicle "WW-TEST-3323" of "Org-A" in state "AVAILABLE" at hub "North", the only "ELECTRIC_BIKE" at "North"
    And a relocation of vehicle "WW-TEST-3323" from hub "North" to hub "South" started by technician "carlos.mendes"
    When employee "emp-radiology-1" books "ELECTRIC_BIKE" at hub "North" for "2026-12-14T10:00:00Z" to "2026-12-14T11:00:00Z"
    Then the relocation ticket of vehicle "WW-TEST-3323" has status "IN_PROGRESS"
    # PROPOSAL (XD-13, Q2, FR-009):
    # Then the booking is not on vehicle "WW-TEST-3323"
    # And no trip can start on vehicle "WW-TEST-3323" while it has no current hub

  @TEST_pending @AC2 @AC5 @FR-013
  Scenario: Repeating the start returns the current state and records nothing new
    Given an active vehicle "WW-TEST-3324" of "Org-A" in state "AVAILABLE" at hub "North"
    And a relocation of vehicle "WW-TEST-3324" from hub "North" to hub "South" started by technician "carlos.mendes"
    When technician "carlos.mendes" starts work on the relocation ticket of vehicle "WW-TEST-3324"
    Then the response status is 200
    And the relocation ticket of vehicle "WW-TEST-3324" has status "IN_PROGRESS"
    And the history of the relocation ticket of vehicle "WW-TEST-3324" is "OPENED, ASSIGNED, IN_PROGRESS"
    And hub "South" holds 7 of 8

  @TEST_pending @AC2 @FR-016
  Scenario: Only the assigned technician can start; others are refused and nothing is recorded
    Given an active vehicle "WW-TEST-3325" of "Org-A" in state "AVAILABLE" at hub "North"
    And a relocation of vehicle "WW-TEST-3325" from hub "North" to hub "South" assigned to technician "carlos.mendes"
    When technician "bruno.sousa" starts work on the relocation ticket of vehicle "WW-TEST-3325"
    Then the response status is 404
    And the error code is "TICKET_NOT_FOUND"
    When I start work on the relocation ticket of vehicle "WW-TEST-3325" as the fleet manager
    Then the response status is 403
    And the history of the relocation ticket of vehicle "WW-TEST-3325" is "OPENED, ASSIGNED"
    And the vehicle "WW-TEST-3325" has current hub "North"

  @TEST_pending @AC2 @Q5
  Scenario: The start is refused when the vehicle is no longer at the origin
    Given an active vehicle "WW-TEST-3326" of "Org-A" in state "AVAILABLE" at hub "North"
    And a relocation of vehicle "WW-TEST-3326" from hub "North" to hub "South" assigned to technician "carlos.mendes"
    And vehicle "WW-TEST-3326" has since made a trip that ended at hub "East"
    When technician "carlos.mendes" starts work on the relocation ticket of vehicle "WW-TEST-3326"
    Then the response status is 409
    And the error code is "ORIGIN_MISMATCH"
    And the relocation ticket of vehicle "WW-TEST-3326" has status "ASSIGNED"
    And the vehicle "WW-TEST-3326" has current hub "East"

  # ---------------------------------------------------------------------------------------------------------------------------
  # AC3 — Completing places the vehicle at the destination atomically, respecting the destination's capacity (BR11)
  # ---------------------------------------------------------------------------------------------------------------------------

  @TEST_pending @AC3
  Scenario: Completing a started relocation places the vehicle at the destination in one step
    Given an active vehicle "WW-TEST-3330" of "Org-A" in state "AVAILABLE" at hub "North"
    And a relocation of vehicle "WW-TEST-3330" from hub "North" to hub "South" started by technician "carlos.mendes"
    When technician "carlos.mendes" resolves the relocation ticket of vehicle "WW-TEST-3330"
    Then the response status is 200
    And the relocation ticket of vehicle "WW-TEST-3330" has status "RESOLVED"
    And the vehicle "WW-TEST-3330" has current hub "South"
    And hub "South" holds 8 of 8
    And hub "North" holds 9 of 10
    And the vehicle "WW-TEST-3330" has state "AVAILABLE"
    And the vehicle "WW-TEST-3330" is active
    And the history of the relocation ticket of vehicle "WW-TEST-3330" is "OPENED, ASSIGNED, IN_PROGRESS, RESOLVED"
    And every change of the relocation ticket of vehicle "WW-TEST-3330" shows a time and a user, the last by "carlos.mendes"

  @TEST_pending @AC3 @Q4 @Q9
  Scenario: Completion into a full destination is refused, the ticket stays in progress with no history row, and a retry succeeds
    # The refusal is official (Jira AC3, BR11). The whole WW-35 transition rolls back (developer contract, PR #106), so the ticket
    # keeps IN_PROGRESS and no history row is written. Where the vehicle is meanwhile is XD-13: see the @pending_po scenario below.
    Given an active vehicle "WW-TEST-3331" of "Org-A" in state "AVAILABLE" at hub "North"
    And a relocation of vehicle "WW-TEST-3331" from hub "North" to hub "South" started by technician "carlos.mendes"
    And a trip of another vehicle of "Org-A" has ended at hub "South"
    And hub "South" holds 8 of 8
    When technician "carlos.mendes" resolves the relocation ticket of vehicle "WW-TEST-3331"
    Then the response status is 409
    And the error code is "HUB_FULL"
    And the relocation ticket of vehicle "WW-TEST-3331" has status "IN_PROGRESS"
    And the history of the relocation ticket of vehicle "WW-TEST-3331" is "OPENED, ASSIGNED, IN_PROGRESS"
    And hub "South" holds 8 of 8
    And the vehicle "WW-TEST-3331" does not have current hub "South"
    When a vehicle of "Org-A" leaves hub "South" on a trip
    And technician "carlos.mendes" resolves the relocation ticket of vehicle "WW-TEST-3331"
    Then the response status is 200
    And the relocation ticket of vehicle "WW-TEST-3331" has status "RESOLVED"
    And the vehicle "WW-TEST-3331" has current hub "South"
    And hub "South" holds 8 of 8

  @TEST_pending @AC3 @pending_po @XD-13 @Q4
  Scenario: Where the vehicle is while a completion is refused
    # Official (Jira AC2/AC3 as written): the vehicle stays at its origin until completed, so after the refusal it is at North.
    Given an active vehicle "WW-TEST-3332" of "Org-A" in state "AVAILABLE" at hub "North"
    And a relocation of vehicle "WW-TEST-3332" from hub "North" to hub "South" started by technician "carlos.mendes"
    And hub "South" has been filled to 8 of 8
    When technician "carlos.mendes" resolves the relocation ticket of vehicle "WW-TEST-3332"
    Then the response status is 409
    And the error code is "HUB_FULL"
    And the vehicle "WW-TEST-3332" has current hub "North"
    And hub "North" holds 10 of 10
    # PROPOSAL (XD-13, Q4=A): the vehicle has no current hub, is still in transit to "South", hub "North" holds 9 of 10;
    # no redirect to another hub, no cancellation, no place reserved at "South".

  @TEST_pending @AC3 @BR11 @XD-03
  Scenario Outline: The capacity check uses the destination's current effective capacity
    Given hub "<hub>" of "Org-A" with physical capacity <physical>, rule capacity <rule> and <occupancy> vehicles
    And an active vehicle "<vehicle>" of "Org-A" in state "AVAILABLE" at hub "North"
    And a relocation of vehicle "<vehicle>" from hub "North" to hub "<hub>" started by technician "carlos.mendes"
    When technician "carlos.mendes" resolves the relocation ticket of vehicle "<vehicle>"
    Then the response status is <status>
    And hub "<hub>" holds <after> vehicles

    Examples:
      | hub    | physical | rule | occupancy | vehicle      | status | after |
      | West-1 | 8        | none | 7         | WW-TEST-3333 | 200    | 8     |
      | West-2 | 8        | none | 8         | WW-TEST-3334 | 409    | 8     |
      | West-3 | 8        | 6    | 5         | WW-TEST-3335 | 200    | 6     |
      | West-4 | 8        | 6    | 6         | WW-TEST-3336 | 409    | 6     |

  @TEST_pending @AC3 @BR11 @XD-03 @needs_WW-23
  Scenario: A capacity lowered while the vehicle is on its way makes the completion refuse
    Given an active vehicle "WW-TEST-3337" of "Org-A" in state "AVAILABLE" at hub "North"
    And a relocation of vehicle "WW-TEST-3337" from hub "North" to hub "South" started by technician "carlos.mendes"
    When the client manager of "Org-A" sets the rule capacity of hub "South" to 7
    Then the response status is 200
    When technician "carlos.mendes" resolves the relocation ticket of vehicle "WW-TEST-3337"
    Then the response status is 409
    And the error code is "HUB_FULL"
    And hub "South" holds 7 of 7

  @TEST_pending @AC3 @FR-012
  Scenario: A blocking fault raised during the move is kept when the vehicle is placed
    Given an active vehicle "WW-TEST-3338" of "Org-A" in state "AVAILABLE" at hub "North"
    And a relocation of vehicle "WW-TEST-3338" from hub "North" to hub "South" started by technician "carlos.mendes"
    And a blocking "BRAKES" ticket on vehicle "WW-TEST-3338" assigned to technician "bruno.sousa"
    And the vehicle "WW-TEST-3338" has state "MAINTENANCE"
    When technician "carlos.mendes" resolves the relocation ticket of vehicle "WW-TEST-3338"
    Then the response status is 200
    And the vehicle "WW-TEST-3338" has current hub "South"
    And the vehicle "WW-TEST-3338" has state "MAINTENANCE"
    And the "BRAKES" ticket of vehicle "WW-TEST-3338" is still "ASSIGNED"

  @TEST_pending @AC3 @PO-workflow
  Scenario: A relocation cannot be resolved without being started
    Given an active vehicle "WW-TEST-3339" of "Org-A" in state "AVAILABLE" at hub "North"
    And a relocation of vehicle "WW-TEST-3339" from hub "North" to hub "South" assigned to technician "carlos.mendes"
    When technician "carlos.mendes" resolves the relocation ticket of vehicle "WW-TEST-3339"
    Then the response status is 409
    And the error code is "TICKET_TRANSITION_INVALID"
    And the history of the relocation ticket of vehicle "WW-TEST-3339" is "OPENED, ASSIGNED"
    And the vehicle "WW-TEST-3339" has current hub "North"
    And hub "South" holds 7 of 8

  @TEST_pending @AC3 @BR11 @concurrency
  Scenario: Two completions into the last free place: exactly one succeeds
    Given hub "South" holds 7 of 8
    And active vehicles "WW-TEST-3340" and "WW-TEST-3341" of "Org-A" in state "AVAILABLE" at hub "North"
    And relocations of both vehicles from hub "North" to hub "South" started by technician "carlos.mendes"
    When technician "carlos.mendes" resolves both relocation tickets at the same time
    Then exactly one response has status 200 and the other has status 409 with error code "HUB_FULL"
    And hub "South" holds 8 of 8
    And exactly one of the two relocation tickets is "RESOLVED" and the other is "IN_PROGRESS"

  @TEST_pending @AC3 @BR11 @concurrency @needs_WW-88
  Scenario: A completion and a trip return racing for the last place: exactly one succeeds
    Given hub "South" holds 7 of 8
    And an active vehicle "WW-TEST-3342" of "Org-A" in state "AVAILABLE" at hub "North"
    And a relocation of vehicle "WW-TEST-3342" from hub "North" to hub "South" started by technician "carlos.mendes"
    And vehicle "WW-TEST-3343" of "Org-A" is in a trip
    When technician "carlos.mendes" resolves the relocation ticket of vehicle "WW-TEST-3342" while the trip of "WW-TEST-3343" ends at hub "South"
    Then exactly one of the two is accepted
    And hub "South" holds 8 of 8

  @TEST_pending @AC3 @open_question @Q11 @needs_WW-91
  Scenario: A vehicle retired during the move is still placed at the destination and stays retired
    # review-questions.md Q11: open, non-blocking. Retirement keeps the allocation (XD-12 PO decision), so the destination is still a
    # hub of the vehicle's organization.
    Given an active vehicle "WW-TEST-3344" of "Org-A" in state "AVAILABLE" at hub "North"
    And a relocation of vehicle "WW-TEST-3344" from hub "North" to hub "South" started by technician "carlos.mendes"
    And vehicle "WW-TEST-3344" has been retired
    When technician "carlos.mendes" resolves the relocation ticket of vehicle "WW-TEST-3344"
    Then the response status is 200
    And the vehicle "WW-TEST-3344" has current hub "South"
    And the vehicle "WW-TEST-3344" has state "RETIRED"

  # ---------------------------------------------------------------------------------------------------------------------------
  # AC4 — A vehicle in an active trip cannot be relocated (UC8)
  # ---------------------------------------------------------------------------------------------------------------------------

  @TEST_pending @AC4
  Scenario: Requesting the relocation of a vehicle in a trip is refused and no ticket is created
    Given a vehicle "WW-TEST-3350" of "Org-A" in state "IN_USE" whose last hub was "North"
    When I open a relocation of vehicle "WW-TEST-3350" from hub "North" to hub "South" with priority "P1"
    Then the response status is 409
    And the error code is "VEHICLE_IN_TRIP"
    And vehicle "WW-TEST-3350" has 0 tickets
    And the vehicle "WW-TEST-3350" has state "IN_USE"

  @TEST_pending @AC4
  Scenario: Starting a relocation whose vehicle started a trip meanwhile is refused and nothing changes
    Given an active vehicle "WW-TEST-3351" of "Org-A" in state "AVAILABLE" at hub "North"
    And a relocation of vehicle "WW-TEST-3351" from hub "North" to hub "South" assigned to technician "carlos.mendes"
    And vehicle "WW-TEST-3351" has since started a trip
    When technician "carlos.mendes" starts work on the relocation ticket of vehicle "WW-TEST-3351"
    Then the response status is 409
    And the error code is "VEHICLE_IN_TRIP"
    And the relocation ticket of vehicle "WW-TEST-3351" has status "ASSIGNED"
    And the history of the relocation ticket of vehicle "WW-TEST-3351" is "OPENED, ASSIGNED"
    And the vehicle "WW-TEST-3351" has state "IN_USE"

  @TEST_pending @AC4 @pending_po @Q5
  Scenario Outline: Relocation of a Reserved, in-maintenance or retired vehicle
    # Official (Jira AC4, UC8): only a vehicle in an active trip is refused. What holds either way: a relocation never changes the
    # vehicle's state or flag (FR-015: never blocking).
    Given an active vehicle "<vehicle>" of "Org-A" in state "<state>" at hub "North"
    When I open a relocation of vehicle "<vehicle>" from hub "North" to hub "South" with priority "P2"
    Then the vehicle "<vehicle>" has state "<state>"
    And the vehicle "<vehicle>" has current hub "North"
    # PROPOSAL (Q5=A): Then the response status is 409, the error code is "VEHICLE_NOT_RELOCATABLE" and vehicle "<vehicle>" has
    # 0 relocation tickets. Same refusal at start when the vehicle reached that state after the ticket was assigned.

    Examples:
      | vehicle      | state       |
      | WW-TEST-3352 | RESERVED    |
      | WW-TEST-3353 | MAINTENANCE |
      | WW-TEST-3354 | RETIRED     |

  # ---------------------------------------------------------------------------------------------------------------------------
  # AC5 — Completing twice has no further effect
  # ---------------------------------------------------------------------------------------------------------------------------

  @TEST_pending @AC5
  Scenario: Repeating a completion returns the resolved relocation and moves nothing
    Given an active vehicle "WW-TEST-3360" of "Org-A" in state "AVAILABLE" at hub "North"
    And a relocation of vehicle "WW-TEST-3360" from hub "North" to hub "South" resolved by technician "carlos.mendes"
    And hub "South" holds 8 of 8
    When technician "carlos.mendes" resolves the relocation ticket of vehicle "WW-TEST-3360"
    Then the response status is 200
    And the relocation ticket of vehicle "WW-TEST-3360" has status "RESOLVED"
    And hub "South" holds 8 of 8
    And the vehicle "WW-TEST-3360" has current hub "South"
    And the history of the relocation ticket of vehicle "WW-TEST-3360" is "OPENED, ASSIGNED, IN_PROGRESS, RESOLVED"

  @TEST_pending @AC5 @concurrency
  Scenario: Five concurrent completions of one relocation have one effect and one history row
    Given an active vehicle "WW-TEST-3361" of "Org-A" in state "AVAILABLE" at hub "North"
    And a relocation of vehicle "WW-TEST-3361" from hub "North" to hub "South" started by technician "carlos.mendes"
    When technician "carlos.mendes" sends 5 completions of the relocation ticket of vehicle "WW-TEST-3361" at the same time
    Then every response has status 200 and shows status "RESOLVED"
    And hub "South" holds 8 of 8
    And the history of the relocation ticket of vehicle "WW-TEST-3361" has exactly 1 "RESOLVED" entry

  @TEST_pending @AC5 @concurrency
  Scenario: Five concurrent starts of one relocation have one effect and one history row
    Given an active vehicle "WW-TEST-3362" of "Org-A" in state "AVAILABLE" at hub "North"
    And a relocation of vehicle "WW-TEST-3362" from hub "North" to hub "South" assigned to technician "carlos.mendes"
    When technician "carlos.mendes" sends 5 starts of the relocation ticket of vehicle "WW-TEST-3362" at the same time
    Then every response has status 200 and shows status "IN_PROGRESS"
    And the history of the relocation ticket of vehicle "WW-TEST-3362" has exactly 1 "IN_PROGRESS" entry

  # ---------------------------------------------------------------------------------------------------------------------------
  # Reading relocations and tenant isolation (FR-016, FR-018; linked to AC1)
  # ---------------------------------------------------------------------------------------------------------------------------

  @TEST_pending @AC1 @FR-016 @Q12
  Scenario: A technician reads only relocations assigned to them, also once resolved
    Given an active vehicle "WW-TEST-3370" of "Org-A" in state "AVAILABLE" at hub "North"
    And a relocation of vehicle "WW-TEST-3370" from hub "North" to hub "South" resolved by technician "carlos.mendes"
    When I am signed in as technician "carlos.mendes" and read the relocation ticket of vehicle "WW-TEST-3370"
    Then the response status is 200
    And the relocation shows origin "North", destination "South" and status "RESOLVED"
    When I am signed in as technician "bruno.sousa" and read the relocation ticket of vehicle "WW-TEST-3370"
    Then the response status is 404

  @TEST_pending @AC1 @FR-016 @FR-018 @XD-14
  Scenario Outline: Client roles cannot read relocations of any organization
    Given an active vehicle "WW-TEST-3371" of "Org-A" in state "AVAILABLE" at hub "North"
    And I have opened a relocation of vehicle "WW-TEST-3371" from hub "North" to hub "South"
    When I am signed in as <role> and read the relocation ticket of vehicle "WW-TEST-3371"
    Then the response status is 403

    Examples:
      | role                          |
      | a client manager of "Org-A"   |
      | an employee of "Org-A"        |
      | a client manager of "Org-B"   |
