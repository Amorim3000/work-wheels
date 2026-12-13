# Draft / Pending independent approval. Approver: none.
@REQ_WW-31
Feature: Modify or cancel a booking (US11)
  As an employee
  I want to change the start or duration of a future booking, or cancel it
  So that the vehicle and my department's quota are free for colleagues

  # Independent test design, 2026-12-13, Draft / Pending independent approval. Designed only: not implemented, not executed, not approved.
  # Written from: Jira WW-31 (5 ACs), umbrella Xray WW-46, Product Specification BR1 BR2 BR3 BR9 BR19 BR20 BR21 BR22 BR26,
  # the decision records (D-09, D-10, P-4 in PR #80, recorded and unmerged; XD-09, XD-14, XD-15b, XD-15c proposals), spec.md and the PUBLIC
  # contracts/ of this story. Oracles hold for any correct implementation; no lock order, table or class is assumed.
  #
  # Tags
  #   @REQ_WW-31 (feature), @TEST_TBD-new-split-of-WW-46-<n> (proposed atomic Test, see oracle-matrix.md), @AC1..@AC5 (Jira AC),
  #   @critical (money-free but data-integrity critical), @concurrency (run by the race harness of concurrency-and-isolation.md),
  #   @isolation (cross-tenant or cross-user), @port (PersonBookingsPort, no HTTP), @noshow, @deposit,
  #   @pending_po (rests on an open PO question or an unapproved proposal; the executable steps state only what the official text
  #   fixes, the alternative is in a "# PROPOSAL:" comment), @pending_afonso (rests on a cross-story contract Afonso must confirm),
  #   @contract_proposal (the response code is only in the Proposed contracts/ of this story, not in any official source; the step asserts the
  #   status and the content, the code is in a comment).
  #
  # Fixture (synthetic). Now = Monday 2026-12-14T09:00:00Z. Org-A: hub "North" with vehicle type "E-bike"; departments "Sales" and
  # "Ops"; employees marta and joao (Sales), ines (Ops). Rules: max duration 120 min, turnaround buffer 10 min, no-show timeout
  # 15 min, horizon 30 days. Org-B: hub "B-North", department "Sales" (same name on purpose), employee bruno. Vehicles WW-TEST-31nn.
  # All instants UTC. "Tomorrow" = 2026-12-15. The horizon limit is 2027-01-13T09:00:00Z.
  # Step vocabulary is NEW (no booking steps exist on main); align with WW-30's steps when they land (README finding F-10).

  Background:
    Given the clock is fixed at "2026-12-14T09:00:00Z"
    And organization "Org-A" has rules "max duration 120 minutes, buffer 10 minutes, no-show 15 minutes, horizon 30 days"
    And hub "North" of "Org-A" has vehicle type "E-bike"
    And "Org-A" has departments "Sales" and "Ops" and employees "marta" and "joao" in "Sales" and "ines" in "Ops"
    And organization "Org-B" has hub "B-North", a department "Sales" and an employee "bruno"

  # ===================================================================== AC1  Free cancellation, released once

  @AC1 @critical @TEST_TBD-new-split-of-WW-46-1
  Scenario: AC1 - cancelling a future booking is free and releases vehicle and quota
    Given vehicle "WW-TEST-3101" is the only E-bike at "North"
    And "Sales" has quota 1 for "E-bike"
    And marta has a CONFIRMED booking of "WW-TEST-3101" from "2026-12-15T14:00:00Z" for 60 minutes
    And "Sales" usage at "2026-12-15T14:00:00Z" is 1
    When marta cancels the booking
    Then the response is 200 and the booking status is "CANCELLED"
    And "Sales" usage at "2026-12-15T14:00:00Z" is 0
    And joao can book "WW-TEST-3101" from "2026-12-15T14:00:00Z" for 60 minutes
    And no charge or deposit entry exists for marta

  @AC1 @TEST_TBD-new-split-of-WW-46-1
  Scenario: AC1 - the cancelled booking stays readable as CANCELLED with its cancellation time
    Given marta has a CONFIRMED booking from "2026-12-15T14:00:00Z" for 60 minutes
    When marta cancels the booking at "2026-12-14T09:30:00Z"
    Then marta reads the booking and its status is "CANCELLED" and "cancelledAt" is "2026-12-14T09:30:00Z"
    And the booking still has its interval "2026-12-15T14:00:00Z" to "2026-12-15T15:00:00Z"

  @AC1 @TEST_TBD-new-split-of-WW-46-1
  Scenario: AC1 - the turnaround buffer of a cancelled booking no longer blocks the vehicle
    Given vehicle "WW-TEST-3101" is the only E-bike at "North" and "Sales" has quota 5
    And marta has a CONFIRMED booking of "WW-TEST-3101" from "2026-12-15T14:00:00Z" for 60 minutes
    When marta cancels the booking
    Then joao can book "WW-TEST-3101" from "2026-12-15T13:00:00Z" for 70 minutes
    And joao can book "WW-TEST-3101" from "2026-12-15T14:30:00Z" for 30 minutes

  @AC1 @TEST_TBD-new-split-of-WW-46-1
  Scenario: AC1 - cancelling one booking releases only that booking
    Given "Sales" has quota 2 and two vehicles "WW-TEST-3101" and "WW-TEST-3102" at "North"
    And marta has a CONFIRMED booking "B1" of "WW-TEST-3101" from "2026-12-15T14:00:00Z" for 60 minutes
    And joao has a CONFIRMED booking "B2" of "WW-TEST-3102" from "2026-12-15T14:00:00Z" for 60 minutes
    When marta cancels "B1"
    Then "Sales" usage at "2026-12-15T14:00:00Z" is 1
    And "B2" is "CONFIRMED" on "WW-TEST-3102" with an unchanged interval

  @AC1 @TEST_TBD-new-split-of-WW-46-1
  Scenario Outline: AC1 - cancel is accepted at any time before the start, from far ahead to one minute before
    Given marta has a CONFIRMED booking from "<start>" for 60 minutes
    When marta cancels the booking at "<now>"
    Then the response is 200 and the booking status is "CANCELLED"

    Examples:
      | start                | now                  | note                  |
      | 2027-01-13T09:00:00Z | 2026-12-14T09:00:00Z | at the 30-day horizon |
      | 2026-12-15T14:00:00Z | 2026-12-15T13:00:00Z | one hour before       |
      | 2026-12-15T14:00:00Z | 2026-12-15T13:59:00Z | one minute before     |

  @AC1 @pending_po @TEST_TBD-new-split-of-WW-46-1
  Scenario: AC1 - cancel exactly at the start instant (boundary of "before the start", Q1)
    # PROPOSAL (Q1 option A): allowed until the trip starts. Option B: refused. Jira only says "before the start".
    # Executable oracle shared by both options: the response is deterministic and the booking is never left half-cancelled.
    Given marta has a CONFIRMED booking from "2026-12-15T14:00:00Z" for 60 minutes and no trip
    When marta cancels the booking at "2026-12-15T14:00:00Z"
    Then either the response is 200 and the status is "CANCELLED" and the vehicle and quota are released or the response is 409 and the status is "CONFIRMED" and the vehicle and quota are still held

  @AC1 @pending_po @TEST_TBD-new-split-of-WW-46-1
  Scenario: AC1 - cancel inside the open start window with no trip (Q1, D-03 immediate use whose deposit was refused)
    # PROPOSAL (Q1 A, XD-15b): 200 CANCELLED, vehicle goes from RESERVED to AVAILABLE. Option B: 409 BOOKING_IN_PROGRESS.
    Given marta has a CONFIRMED booking from "2026-12-14T08:55:00Z" for 60 minutes and no trip
    When marta cancels the booking
    Then either the response is 200 and the status is "CANCELLED" and no charge exists or the response is 409 and the status is "CONFIRMED"

  @AC1 @TEST_TBD-new-split-of-WW-46-1
  Scenario: AC1 - cancel works although the vehicle left service and never resurrects it
    Given marta has a CONFIRMED booking of "WW-TEST-3101" from "2026-12-15T14:00:00Z" for 60 minutes
    And vehicle "WW-TEST-3101" is then put in maintenance
    When marta cancels the booking
    Then the response is 200 and the booking status is "CANCELLED"
    And vehicle "WW-TEST-3101" is still in maintenance and not offered by availability search

  @AC1 @pending_po @TEST_TBD-new-split-of-WW-46-1
  Scenario: AC1 - cancelling does not change the hub's vehicle count ("capacity" wording of WW-46 scenario 1)
    # WW-46 sc.1 says "quota and capacity are released"; a booking holds no hub place (spec FR-018, HubCapacity decision not a reservation).
    # PROPOSAL: reword to "vehicle availability". Oracle below is the reading under which both texts are consistent.
    Given hub "North" holds 3 vehicles and marta has a CONFIRMED booking of one of them
    When marta cancels the booking
    Then hub "North" still holds 3 vehicles and its capacity usage is unchanged

  # ===================================================================== AC2  Atomic change, full re-validation

  @AC2 @critical @TEST_TBD-new-split-of-WW-46-2
  Scenario Outline: AC2 - a valid new start and/or duration is saved
    Given vehicle "WW-TEST-3101" is the only E-bike at "North" and "Sales" has quota 1
    And marta has a CONFIRMED booking "B1" of "WW-TEST-3101" from "2026-12-15T14:00:00Z" for 60 minutes
    When marta changes "B1" with start "<newStart>" and duration <newDuration>
    Then the response is 200 and "B1" keeps its id and owner marta and department "Sales"
    And "B1" has interval "<newStart>" for <newDuration> minutes
    And "Sales" usage is 1 at "<probe>" and 0 at "<oldOnly>"

    Examples:
      | newStart             | newDuration | probe                | oldOnly             |
      | 2026-12-15T15:00:00Z | 60          | 2026-12-15T15:30:00Z | 2026-12-15T14:30:00Z |
      | 2026-12-15T14:00:00Z | 90          | 2026-12-15T15:15:00Z | 2026-12-15T16:00:00Z |
      | 2026-12-15T14:00:00Z | 30          | 2026-12-15T14:15:00Z | 2026-12-15T14:45:00Z |
      | 2026-12-15T15:00:00Z | 90          | 2026-12-15T16:00:00Z | 2026-12-15T14:30:00Z |

  @AC2 @TEST_TBD-new-split-of-WW-46-2
  Scenario: AC2 - changing only the start keeps the duration, changing only the duration keeps the start
    Given marta has a CONFIRMED booking "B1" from "2026-12-15T14:00:00Z" for 60 minutes
    When marta changes "B1" with start "2026-12-15T16:00:00Z" only
    Then "B1" has interval "2026-12-15T16:00:00Z" for 60 minutes
    When marta changes "B1" with duration 45 only
    Then "B1" has interval "2026-12-15T16:00:00Z" for 45 minutes

  @AC2 @TEST_TBD-new-split-of-WW-46-2
  Scenario: AC2 - the booking never conflicts with its own old interval or buffer
    Given vehicle "WW-TEST-3101" is the only E-bike at "North" and "Sales" has quota 1
    And marta has a CONFIRMED booking "B1" of "WW-TEST-3101" from "2026-12-15T14:00:00Z" for 60 minutes
    When marta changes "B1" with start "2026-12-15T14:10:00Z" and duration 60
    Then the response is 200 and "B1" has interval "2026-12-15T14:10:00Z" for 60 minutes on "WW-TEST-3101"

  @AC2 @TEST_TBD-new-split-of-WW-46-2
  Scenario: AC2 - a change keeps the booking's department even if the owner moved department later (BR19)
    Given "Sales" has quota 1 and "Ops" has quota 1
    And marta has a CONFIRMED booking "B1" in department "Sales" from "2026-12-15T14:00:00Z" for 60 minutes
    And marta is then moved to department "Ops"
    And ines has a CONFIRMED booking from "2026-12-15T16:00:00Z" for 60 minutes
    When marta changes "B1" to start "2026-12-15T16:00:00Z"
    Then the response is 200 and "B1" is attributed to "Sales"
    And "Sales" usage at "2026-12-15T16:30:00Z" is 1 and "Ops" usage at "2026-12-15T16:30:00Z" is 1

  @AC2 @TEST_TBD-new-split-of-WW-46-2
  Scenario: AC2 - a cancelled booking of someone else does not block the new interval
    Given vehicle "WW-TEST-3101" is the only E-bike at "North" and "Sales" has quota 5
    And joao has a CANCELLED booking of "WW-TEST-3101" from "2026-12-15T16:00:00Z" for 60 minutes
    And marta has a CONFIRMED booking "B1" of "WW-TEST-3101" from "2026-12-15T14:00:00Z" for 60 minutes
    When marta changes "B1" with start "2026-12-15T16:00:00Z"
    Then the response is 200 and "B1" starts at "2026-12-15T16:00:00Z"

  # ---- AC2 refusals: overlap with turnaround buffer (BR1, BR22)

  @AC2 @critical @TEST_TBD-new-split-of-WW-46-3 @pending_po
  Scenario Outline: AC2 - a change that overlaps another booking of the only vehicle is refused and the original stays unchanged
    Given vehicle "WW-TEST-3101" is the only E-bike at "North" and "Sales" has quota 5
    And joao has a CONFIRMED booking of "WW-TEST-3101" from "2026-12-15T09:00:00Z" for 60 minutes
    And marta has a CONFIRMED booking "B1" of "WW-TEST-3101" from "2026-12-15T14:00:00Z" for 60 minutes
    When marta changes "B1" with start "<newStart>" and duration 60
    Then the response is <status>
    And <result>

    Examples: boundary of the 10-minute buffer after a booking ending 10:00
      | newStart             | status                                | result                                          |
      | 2026-12-15T10:09:00Z | 409 with code OVERLAP                | "B1" is unchanged at "2026-12-15T14:00:00Z"     |
      | 2026-12-15T10:10:00Z | 200                                   | "B1" starts at "2026-12-15T10:10:00Z"           |
      | 2026-12-15T09:30:00Z | 409 with code OVERLAP                | "B1" is unchanged at "2026-12-15T14:00:00Z"     |
      | 2026-12-15T08:00:00Z | 409 with code OVERLAP                | "B1" is unchanged at "2026-12-15T14:00:00Z"     |

  @AC2 @TEST_TBD-new-split-of-WW-46-3 @pending_po @pending_po
  Scenario Outline: AC2 - buffer boundary before a following booking
    Given vehicle "WW-TEST-3101" is the only E-bike at "North" and "Sales" has quota 5
    And joao has a CONFIRMED booking of "WW-TEST-3101" from "2026-12-15T12:00:00Z" for 60 minutes
    And marta has a CONFIRMED booking "B1" of "WW-TEST-3101" from "2026-12-15T14:00:00Z" for 60 minutes
    When marta changes "B1" with start "2026-12-15T10:00:00Z" and duration <duration>
    Then the response is <status>

    Examples: new end 11:50 is exactly 10 minutes before 12:00
      | duration | status                            |
      | 110      | 200                               |
      | 111      | 409 with code OVERLAP |

  @AC2 @TEST_TBD-new-split-of-WW-46-3 @pending_po @pending_po
  Scenario: AC2 - refusal because of overlap changes nothing at all, including the version
    Given vehicle "WW-TEST-3101" is the only E-bike at "North" and "Sales" has quota 5
    And joao has a CONFIRMED booking of "WW-TEST-3101" from "2026-12-15T15:00:00Z" for 60 minutes
    And marta has a CONFIRMED booking "B1" of "WW-TEST-3101" from "2026-12-15T14:00:00Z" for 60 minutes
    And a snapshot is taken of every column of "B1", of joao's booking and of "Sales" usage
    When marta changes "B1" with start "2026-12-15T14:30:00Z" and duration 60
    Then the response is 409 with code OVERLAP
    And the snapshot is identical to the current committed state

  # ---- AC2 refusals: quota (BR2)

  @AC2 @critical @TEST_TBD-new-split-of-WW-46-4
  Scenario Outline: AC2 - a change that would exceed the department quota is refused and the original stays unchanged
    Given "Sales" has quota 2 and enough E-bikes at "North"
    And joao has two CONFIRMED bookings of "Sales" each from "2026-12-15T10:00:00Z" for 60 minutes
    And marta has a CONFIRMED booking "B1" from "2026-12-15T14:00:00Z" for 30 minutes
    When marta changes "B1" with start "<newStart>" and duration 30
    Then the response is <status>

    Examples: simultaneity, not the buffer, decides (both bookings of joao are 10:00-11:00)
      | newStart             | status                          | note                           |
      | 2026-12-15T10:30:00Z | 409 with code QUOTA_EXCEEDED    | third simultaneous booking     |
      | 2026-12-15T10:00:00Z | 409 with code QUOTA_EXCEEDED    | same start                     |
      | 2026-12-15T09:45:00Z | 409 with code QUOTA_EXCEEDED    | overlaps by 15 minutes         |
      | 2026-12-15T11:00:00Z | 200                             | adjacent, not simultaneous     |
      | 2026-12-15T09:30:00Z | 200                             | ends exactly when theirs start |

  @AC2 @TEST_TBD-new-split-of-WW-46-4
  Scenario: AC2 - the turnaround buffer is not counted for quota
    Given "Sales" has quota 1 and two E-bikes "WW-TEST-3101" and "WW-TEST-3102" at "North"
    And joao has a CONFIRMED booking of "WW-TEST-3101" from "2026-12-15T09:00:00Z" for 60 minutes
    And marta has a CONFIRMED booking "B1" of "WW-TEST-3102" from "2026-12-15T14:00:00Z" for 60 minutes
    # B1 is pinned to the other vehicle (TD-18), so only the quota rule is under test and the buffer of joao's vehicle is irrelevant.
    When marta changes "B1" with start "2026-12-15T10:00:00Z" and duration 60
    Then the response is 200 and "B1" starts at "2026-12-15T10:00:00Z"

  @AC2 @TEST_TBD-new-split-of-WW-46-4
  Scenario: AC2 - extending into a full slot is refused and the original duration is kept
    Given "Sales" has quota 1 and two E-bikes at "North"
    And marta has a CONFIRMED booking "B1" from "2026-12-15T14:00:00Z" for 60 minutes
    And joao has a CONFIRMED booking from "2026-12-15T15:00:00Z" for 60 minutes
    When marta changes "B1" with duration 90
    Then the response is 409 with code QUOTA_EXCEEDED
    And "B1" is unchanged at "2026-12-15T14:00:00Z" for 60 minutes

  @AC2 @TEST_TBD-new-split-of-WW-46-4
  Scenario: AC2 - quota lowered after booking keeps the booking but blocks a move to another crowded slot (BR2)
    Given "Sales" had quota 2 and the quota is then lowered to 1
    And joao has a CONFIRMED booking from "2026-12-15T10:00:00Z" for 60 minutes
    And marta has a CONFIRMED booking "B1" from "2026-12-15T14:00:00Z" for 60 minutes
    Then "B1" is still CONFIRMED
    When marta changes "B1" with start "2026-12-15T10:30:00Z" and duration 60
    Then the response is 409 with code QUOTA_EXCEEDED

  @AC2 @pending_po @TEST_TBD-new-split-of-WW-46-4
  Scenario: AC2 - shortening a booking while the department is already above its lowered quota (Q6)
    # PROPOSAL (Q6): accept a change whose new quota interval lies inside the old one. Strict re-validation would refuse it.
    # Official text (BR2 + AC2 "re-validate") does not decide. Oracle common to both: the booking is never made longer or moved,
    # and whatever the answer, it is all-or-nothing.
    Given "Sales" quota was lowered from 2 to 1 and two Sales bookings overlap at "2026-12-15T14:30:00Z"
    And marta owns one of them from "2026-12-15T14:00:00Z" for 60 minutes
    When marta changes it to duration 30
    Then either the response is 200 and the booking lasts 30 minutes or the response is 409 with code QUOTA_EXCEEDED and the booking still lasts 60 minutes

  # ---- AC2 refusals: maximum duration (BR3)

  @AC2 @critical @TEST_TBD-new-split-of-WW-46-5
  Scenario Outline: AC2 - the maximum duration is enforced on a change, equal accepted and plus one minute refused
    Given marta has a CONFIRMED booking "B1" from "2026-12-15T14:00:00Z" for 60 minutes
    When marta changes "B1" with duration <duration>
    Then <outcome>

    Examples: limit 120
      | duration | outcome                                                                  |
      | 120      | the response is 200 and "B1" lasts 120 minutes                           |
      | 121      | the change is refused with code MAX_DURATION and "B1" lasts 60 minutes   |
      | 1        | the response is 200 and "B1" lasts 1 minute                              |

  @AC2 @TEST_TBD-new-split-of-WW-46-5
  Scenario: AC2 - moving the start does not hide an over-long duration sent in the same request
    Given marta has a CONFIRMED booking "B1" from "2026-12-15T14:00:00Z" for 60 minutes
    When marta changes "B1" with start "2026-12-15T16:00:00Z" and duration 121
    Then the change is refused with code MAX_DURATION
    And "B1" is unchanged at "2026-12-15T14:00:00Z" for 60 minutes

  # ---- AC2 refusals: horizon (BR26 first sentence) and input validation

  @AC2 @TEST_TBD-new-split-of-WW-46-6
  Scenario Outline: AC2 - the 30-day horizon is enforced on a change
    Given marta has a CONFIRMED booking "B1" from "2026-12-15T14:00:00Z" for 60 minutes
    When marta changes "B1" with start "<newStart>"
    Then <outcome>

    Examples: now + 30 days = 2027-01-13T09:00:00Z
      | newStart             | outcome                                                                      |
      | 2027-01-13T09:00:00Z | the response is 200 and "B1" starts at "2027-01-13T09:00:00Z"                |
      | 2027-01-13T09:00:01Z | the response is 422 with code VALIDATION_FAILED and "B1" is unchanged        |

  @AC2 @TEST_TBD-new-split-of-WW-46-6
  Scenario Outline: AC2 - invalid change requests are rejected before any state is touched
    Given marta has a CONFIRMED booking "B1" from "2026-12-15T14:00:00Z" for 60 minutes
    When marta sends a change to "B1" with body <body>
    Then the response is 422 with code VALIDATION_FAILED and a "fields" entry for <field>
    And "B1" is unchanged

    Examples:
      | body                                        | field           |
      | {}                                          | start, durationMinutes |
      | {"durationMinutes": 0}                      | durationMinutes |
      | {"durationMinutes": -15}                    | durationMinutes |
      | {"durationMinutes": 30.5}                   | durationMinutes |
      | {"start": "2026-12-13T14:00:00Z"}           | start           |
      | {"start": "not-a-date"}                     | start           |
      | {"start": "2026-12-15T14:00:00"}            | start           |
      | {"start": "now"}                            | start           |

  @AC2 @pending_afonso @TEST_TBD-new-split-of-WW-46-6
  Scenario: AC2 - a start equal to the present instant is not accepted as a "future" change (FR-006, engineering)
    Given marta has a CONFIRMED booking "B1" from "2026-12-15T14:00:00Z" for 60 minutes
    When marta changes "B1" with start "2026-12-14T09:00:00Z"
    Then the response is 422 with code VALIDATION_FAILED and "B1" is unchanged

  @AC2 @TEST_TBD-new-split-of-WW-46-6
  Scenario: AC2 - a start with a non-UTC offset keeps the real instant
    Given marta has a CONFIRMED booking "B1" from "2026-12-15T14:00:00Z" for 60 minutes
    When marta changes "B1" with start "2026-12-15T16:00:00+02:00"
    Then the response is 200 and "B1" starts at the instant "2026-12-15T14:00:00Z"

  @AC2 @TEST_TBD-new-split-of-WW-46-6
  Scenario: AC2 - fields that are not changeable are not changed by the request
    Given marta has a CONFIRMED booking "B1" of "WW-TEST-3101" at hub "North"
    When marta sends a change to "B1" with body {"durationMinutes":45,"hubId":"B-North","vehicleIdentifier":"WW-TEST-3102","status":"CONFIRMED","subject":"joao","departmentId":"Ops"}
    Then the hub, owner, department and status of "B1" are unchanged
    And either the response is 422 and nothing changed, or the response is 200 and only the duration changed

  # ---- AC2 vehicle choice (BR20, D-17)

  @AC2 @pending_afonso @TEST_TBD-new-split-of-WW-46-3
  Scenario: AC2 - the vehicle is swapped for an equivalent one when the current one is not free for the new interval (BR20, D-17)
    # Contract (public): 200 with warning VEHICLE_CHANGED. BR20 says the system chooses and may swap; the warning is a proposed contract.
    Given "North" has E-bikes "WW-TEST-3101" and "WW-TEST-3102" and "Sales" has quota 5
    And joao has a CONFIRMED booking of "WW-TEST-3101" from "2026-12-15T16:00:00Z" for 60 minutes
    And marta has a CONFIRMED booking "B1" of "WW-TEST-3101" from "2026-12-15T14:00:00Z" for 60 minutes
    When marta changes "B1" with start "2026-12-15T16:00:00Z"
    Then the response is 200 with warning "VEHICLE_CHANGED" and "B1" is on "WW-TEST-3102"
    And "WW-TEST-3101" is free again from "2026-12-15T14:00:00Z" to "2026-12-15T15:00:00Z"
    And "WW-TEST-3102" is not available to others from "2026-12-15T16:00:00Z" to "2026-12-15T17:10:00Z"

  @AC2 @TEST_TBD-new-split-of-WW-46-3 @pending_po
  Scenario: AC2 - the vehicle is not swapped when the current one is free
    Given "North" has E-bikes "WW-TEST-3101" and "WW-TEST-3102" and "Sales" has quota 5
    And marta has a CONFIRMED booking "B1" of "WW-TEST-3101" from "2026-12-15T14:00:00Z" for 60 minutes
    When marta changes "B1" with start "2026-12-15T15:00:00Z"
    Then "B1" is on "WW-TEST-3101" and the response has no warning "VEHICLE_CHANGED"

  @AC2 @TEST_TBD-new-split-of-WW-46-3 @pending_po
  Scenario: AC2 - no vehicle fits: refusal, and the old vehicle and interval are still held
    Given "North" has E-bikes "WW-TEST-3101" and "WW-TEST-3102" and "Sales" has quota 5
    And joao has CONFIRMED bookings of "WW-TEST-3101" and of "WW-TEST-3102" from "2026-12-15T16:00:00Z" for 60 minutes
    And marta has a CONFIRMED booking "B1" of "WW-TEST-3101" from "2026-12-15T14:00:00Z" for 60 minutes
    When marta changes "B1" with start "2026-12-15T16:00:00Z"
    # Corrected after review (TD-03): was "409 with code VEHICLE_UNAVAILABLE". Both candidates fail only on time, so BR1 gives OVERLAP.
    Then the response is 409 with code OVERLAP
    And "B1" is on "WW-TEST-3101" at "2026-12-15T14:00:00Z" and no other vehicle gained or lost a booking

  @AC2 @TEST_TBD-new-split-of-WW-46-3 @pending_po @isolation @pending_po
  Scenario: AC2 - a swap never uses a vehicle of another organization, hub or type
    Given "North" has only E-bike "WW-TEST-3101" and "Org-B" hub "B-North" has an E-bike "WW-TEST-3190" free at every time
    And "Sales" of Org-A has another vehicle "WW-TEST-3105" of type "Scooter" at "North" free at every time
    And joao has a CONFIRMED booking of "WW-TEST-3101" from "2026-12-15T16:00:00Z" for 60 minutes
    And marta has a CONFIRMED booking "B1" of "WW-TEST-3101" from "2026-12-15T14:00:00Z" for 60 minutes
    When marta changes "B1" with start "2026-12-15T16:00:00Z"
    Then the response is 409 with code OVERLAP and "B1" is unchanged

  # ---- AC2 states and idempotency of the change

  @AC2 @contract_proposal @TEST_TBD-new-split-of-WW-46-3
  Scenario Outline: AC2 - a booking that is no longer a future CONFIRMED booking cannot be changed, and is not resurrected
    # Corrected after review (TD-04): the code names are Proposed in contracts/ only (CANCELLED: BOOKING_CANCELLED, RELEASED: BOOKING_RELEASED); no official source has them.
    Given marta has a booking "B1" from "2026-12-15T14:00:00Z" for 60 minutes in state "<state>"
    When marta changes "B1" with duration 30
    Then the response is 409
    And "B1" is unchanged and still "<state>"

    Examples:
      | state     |
      | CANCELLED |
      | RELEASED  |

  @AC2 @contract_proposal @TEST_TBD-new-split-of-WW-46-3
  Scenario: AC2 - a booking whose start has been reached cannot be changed
    # Corrected after review (TD-04): the contract proposes code BOOKING_WINDOW_OPEN; no official source has it.
    Given marta has a CONFIRMED booking "B1" from "2026-12-14T08:55:00Z" for 60 minutes and no trip
    When marta changes "B1" with duration 90
    Then the response is 409 and "B1" lasts 60 minutes

  @AC2 @pending_afonso @TEST_TBD-new-split-of-WW-46-2
  Scenario: AC2 - repeating the same change is a no-op
    Given marta has a CONFIRMED booking "B1" from "2026-12-15T14:00:00Z" for 60 minutes
    When marta changes "B1" with start "2026-12-15T15:00:00Z" twice in a row
    Then both responses are 200 and "B1" has the interval from "2026-12-15T15:00:00Z" for 60 minutes
    And "Sales" usage is counted once

  @AC2 @pending_afonso @contract_proposal @TEST_TBD-new-split-of-WW-46-2
  Scenario: AC2 - a change carrying a stale version is refused (optimistic check, contract field "version")
    Given marta has a CONFIRMED booking "B1" with version 3
    And the booking is then changed so that its version is 4
    When marta changes "B1" with duration 30 and version 3
    # Corrected after review (TD-04): the contract proposes code BOOKING_VERSION_CONFLICT; no official source has it.
    Then the response is 409 and the duration is unchanged

  # ---- AC2 rules that depend on pending decisions

  @AC2 @pending_po @TEST_TBD-new-split-of-WW-46-5
  Scenario: AC2 - maximum duration lowered after booking (XD-09, Q5)
    # PROPOSAL (Q5/XD-09): a change is checked against the CURRENT rules. Official BR3 only says the duration "may not exceed the maximum".
    Given marta has a CONFIRMED booking "B1" of 120 minutes
    And the maximum duration of "Org-A" is then lowered to 60 minutes
    When marta changes "B1" to start one hour later with duration 90
    Then the response is 409 or 422 with code MAX_DURATION and "B1" is unchanged
    And cancelling "B1" is still accepted

  @AC2 @pending_po @TEST_TBD-new-split-of-WW-46-3
  Scenario: AC2 - vehicle type denied to the department after booking (XD-09)
    # PROPOSAL (XD-09): the type stays eligible for this booking and a change keeps the type. Official text silent.
    Given marta has a CONFIRMED booking of an "E-bike"
    And "Sales" is then denied the type "E-bike"
    When marta changes the booking to start one hour later
    Then either the response is 200 and the vehicle type is still "E-bike" or the response is 409 and the booking is unchanged

  # ---- BR26 second sentence: extension of a trip in progress

  @AC2 @pending_po @EXTENSION @TEST_TBD-new-split-of-WW-46-7
  Scenario Outline: BR26 - extension of a trip in progress (no story, no endpoint, owner undecided: Q2, WW-46 "Q7")
    # NOT executable until the PO assigns an owner story. Oracle derived from the BR26 sentence only:
    # "may be extended if no conflicting booking or quota limit prevents it and the total stays within BR3".
    Given marta's trip is in progress with a booking that began 60 minutes ago for 60 minutes and the vehicle has <next>
    When the trip is extended by <extra> minutes
    Then <outcome>

    Examples:
      | next                                          | extra | outcome                                                 |
      | no later booking                              | 60    | accepted, total 120 minutes                             |
      | no later booking                              | 61    | refused, total would be 121 and exceed BR3              |
      | a booking starting 10 minutes after the end   | 10    | refused: the buffer-extended interval conflicts         |
      | a booking starting 70 minutes after the end   | 30    | accepted if quota allows                                |

  # ===================================================================== AC3  Trip in progress cannot be cancelled

  @AC3 @critical @contract_proposal @TEST_TBD-new-split-of-WW-46-8
  Scenario Outline: AC3 - a booking whose trip is in progress cannot be cancelled and the user is told to end the trip
    # Corrected after review (TD-04): the contract proposes code BOOKING_IN_PROGRESS; no official source has it, so only status, detail and trip id are asserted.
    Given marta has a booking "B1" in state "STARTED" whose trip "T1" is "<tripState>"
    When marta cancels "B1"
    Then the response is 409
    And the problem detail tells the user to end the trip instead and carries the trip id "T1"
    And "B1" is still "STARTED", trip "T1" is still "<tripState>" and the vehicle is still in use
    And "Sales" usage still counts "B1"

    Examples:
      | tripState   |
      | IN_PROGRESS |
      | OVERDUE     |

  @AC3 @contract_proposal @TEST_TBD-new-split-of-WW-46-8
  Scenario: AC3 - the refusal of a cancel leaves no ledger entry and no side effect
    # Corrected after review (TD-04): was "409 with code BOOKING_IN_PROGRESS" (Proposed code, see the first AC3 scenario).
    Given marta has a booking "B1" in state "STARTED" with an open trip and a deposit hold
    When marta cancels "B1" three times
    Then every response is 409 and its detail tells the user to end the trip
    And the deposit hold is neither voided nor released and no new ledger entry exists

  @AC3 @contract_proposal @TEST_TBD-new-split-of-WW-46-8
  Scenario: AC3 - a booking in progress cannot be changed either
    # Corrected after review (TD-04): was "409 with code BOOKING_IN_PROGRESS" (Proposed code).
    Given marta has a booking "B1" in state "STARTED" whose trip is "IN_PROGRESS"
    When marta changes "B1" with duration 30
    Then the response is 409 and "B1" is unchanged and the quota interval is unchanged

  @AC3 @TEST_TBD-new-split-of-WW-46-8
  Scenario: AC3 - ending the trip is the way out (the user can end it after the refusal)
    Given marta has a booking "B1" in state "STARTED" whose trip "T1" is "IN_PROGRESS"
    When marta cancels "B1" and then ends trip "T1" at hub "North"
    Then the cancel is refused with 409 and the trip ends normally

  @AC3 @pending_afonso @TEST_TBD-new-split-of-WW-46-8
  Scenario: AC3 - cancel after the trip already ended (Q13, terminal booking status unknown)
    # PROPOSAL (Q13): 409 BOOKING_ALREADY_USED. Official text silent. Oracle common to any answer: not 2xx and nothing changes.
    Given marta has a booking "B1" whose trip "T1" is "COMPLETED"
    When marta cancels "B1"
    Then the response is a 409 and the booking, the trip, the quota and any charge are unchanged

  @AC3 @contract_proposal @TEST_TBD-new-split-of-WW-46-8
  Scenario: AC3 - a booking released as no-show cannot be cancelled and stays RELEASED
    # Corrected after review (TD-04): was "409 with code BOOKING_RELEASED" (Proposed code).
    Given marta has a booking "B1" in state "RELEASED"
    When marta cancels "B1"
    Then the response is 409 and "B1" is still "RELEASED"
    And no charge exists

  # ===================================================================== AC4  Other people's bookings

  @AC4 @critical @isolation @TEST_TBD-new-split-of-WW-46-9
  Scenario Outline: AC4 - an employee cannot change or cancel a colleague's booking
    Given joao has a CONFIRMED booking "BJ" of "WW-TEST-3101" from "2026-12-15T14:00:00Z" for 60 minutes
    And a snapshot is taken of every column of "BJ" and of "Sales" usage
    When marta <action> "BJ"
    Then the request is denied: a 4xx response that does not return any data of "BJ"
    And the snapshot is identical to the current committed state

    Examples:
      | action                                |
      | cancels                               |
      | changes duration to 30 of             |
      | changes start to "2026-12-15T16:00:00Z" of |

  @AC4 @pending_po @isolation @TEST_TBD-new-split-of-WW-46-9
  Scenario: AC4 - the denial of a colleague's booking is 404 BOOKING_NOT_FOUND, same as an unknown id (XD-14, Q7)
    # PROPOSAL (Q7): 404 so a stranger learns nothing. The PO may prefer 403. Jira AC4 only says "can't change".
    Given joao has a CONFIRMED booking "BJ"
    When marta cancels "BJ" and, separately, cancels an unknown booking id
    Then both responses are 404 with code BOOKING_NOT_FOUND and equal bodies apart from "instance"

  @AC4 @isolation @critical @TEST_TBD-new-split-of-WW-46-9
  Scenario Outline: AC4 - another organization's booking is indistinguishable from an unknown id
    Given bruno of "Org-B" has a CONFIRMED booking "BB" of department "Sales"
    And marta of "Org-A" is signed in
    When marta <action> "BB"
    Then the response equals the response for a random unknown booking id, apart from "instance"
    And "BB", the "Sales" usage of Org-B and its vehicle are unchanged
    And the "Sales" usage of Org-A is unchanged

    Examples:
      | action                  |
      | cancels                 |
      | changes duration to 30 of |

  @AC4 @TEST_TBD-new-split-of-WW-46-9
  Scenario Outline: AC4 - roles other than employee have no access to either route
    Given marta has a CONFIRMED booking "B1"
    And a user "<user>" with role "<role>" in "Org-A" is signed in
    When "<user>" cancels "B1" and changes "B1" with duration 30
    Then both responses are 403 with code ACCESS_DENIED and "B1" is unchanged

    Examples:
      | user  | role            |
      | carla | CLIENT_MANAGER  |
      | fabio | FLEET_MANAGER   |
      | otto  | OPERATOR        |
      | tina  | TECHNICIAN      |
      | adm   | ADMIN           |

  @AC4 @TEST_TBD-new-split-of-WW-46-9
  Scenario: AC4 - an unauthenticated request is rejected
    Given marta has a CONFIRMED booking "B1"
    When an unauthenticated client cancels "B1" and changes "B1"
    Then both responses are 401 and "B1" is unchanged

  @AC4 @pending_afonso @TEST_TBD-new-split-of-WW-46-9
  Scenario: AC4 - a deactivated account is refused even for its own booking (WW-86, XD-17)
    Given marta's account is "DEACTIVATED" and her booking "B1" is CONFIRMED
    When marta cancels "B1"
    Then the response is 403 and "B1" is unchanged by this request

  @AC4 @pending_po @TEST_TBD-new-split-of-WW-46-9
  Scenario: AC4 - a user who lost the EMPLOYEE role is refused for the next request (XD-15d proposal)
    Given marta's membership in "Sales" no longer has the role "EMPLOYEE" but her token is still valid
    When marta cancels her booking "B1"
    Then the response is 403 with code ACCESS_DENIED

  @AC4 @TEST_TBD-new-split-of-WW-46-9
  Scenario: AC4 - the owner's identity comes from the session, never from the request
    Given joao has a CONFIRMED booking "BJ"
    When marta cancels "BJ" with a body or header that names joao as the owner
    Then the request is denied and "BJ" is unchanged

  # ===================================================================== AC5  Cancelling twice never releases twice

  @AC5 @critical @TEST_TBD-new-split-of-WW-46-10
  Scenario: AC5 - a second cancel returns the first answer and releases nothing more
    Given vehicle "WW-TEST-3101" is the only E-bike at "North" and "Sales" has quota 1
    And marta has a CONFIRMED booking "B1" of "WW-TEST-3101" from "2026-12-15T14:00:00Z" for 60 minutes
    And marta cancels "B1" and gets response "R1" with "cancelledAt" "2026-12-14T09:10:00Z"
    And joao then books "WW-TEST-3101" from "2026-12-15T14:00:00Z" for 60 minutes as "BJ"
    When marta cancels "B1" again at "2026-12-14T09:20:00Z"
    Then the response is 200 with the same body as "R1" including "cancelledAt" "2026-12-14T09:10:00Z"
    And "BJ" is still CONFIRMED on "WW-TEST-3101" and "Sales" usage at "2026-12-15T14:30:00Z" is 1
    And a third colleague booking in "Sales" at that time is refused with code QUOTA_EXCEEDED

  @AC5 @critical @TEST_TBD-new-split-of-WW-46-10
  Scenario: AC5 - usage never goes below zero and never frees a slot of someone else after a replay
    Given "Sales" has quota 2 and marta has one CONFIRMED booking and joao has one overlapping CONFIRMED booking
    When marta cancels her booking 5 times
    Then "Sales" usage over that interval is exactly 1 and not 0 or less
    And a new Sales booking over that interval is accepted once and the next is refused with QUOTA_EXCEEDED

  @AC5 @TEST_TBD-new-split-of-WW-46-10
  Scenario: AC5 - a retried cancel after a lost response behaves like the first
    Given marta cancels "B1" and the response is lost before it reaches her
    When her client retries the cancel with the same request
    Then the response is 200 with status "CANCELLED" and the original "cancelledAt"
    And the vehicle is released exactly once (one release effect recorded)

  @AC5 @pending_afonso @deposit @TEST_TBD-new-split-of-WW-46-10
  Scenario: AC5 - repeating the cancel never creates a second deposit-release entry
    Given marta's booking "B1" has a pending deposit hold and is CONFIRMED
    When marta cancels "B1" twice
    Then at most one DEPOSIT_RELEASE ledger entry exists for "B1"

  @AC5 @isolation @TEST_TBD-new-split-of-WW-46-10
  Scenario: AC5 - a replayed cancel by another user is still a denial, not a 200
    Given marta's booking "B1" is "CANCELLED"
    When joao cancels "B1"
    Then the response is a denial (4xx) that reveals nothing, and not the 200 given to marta

  @AC5 @critical @concurrency @TEST_TBD-new-split-of-WW-46-10
  Scenario: AC5 - 50 simultaneous cancels of one booking perform exactly one transition
    Given marta has a CONFIRMED booking "B1" and "Sales" usage at its slot is 1 and quota is 1
    When 50 identical cancel requests for "B1" are released at the same instant
    Then every response is 200 with the same body, and "B1" is "CANCELLED" with a single "cancelledAt"
    And committed state shows exactly one CONFIRMED to CANCELLED transition and usage 0 (never negative)
    And the vehicle shows exactly one release effect
    And no deadlock or lock timeout was reported by the database

  # ===================================================================== Concurrency pairs (see concurrency-and-isolation.md)

  @critical @concurrency @AC1 @AC2 @TEST_TBD-new-split-of-WW-46-11 @pending_po
  Scenario: Cancel versus create of the same vehicle and slot - never both active, never lost
    Given "WW-TEST-3101" is the only E-bike, "Sales" quota 1, and marta's CONFIRMED booking "B1" holds the slot "2026-12-15T14:00:00Z" for 60 minutes
    When marta cancels "B1" and joao books "WW-TEST-3101" for the same slot, at the same instant, both orders, 100 times
    Then in every run the cancel is 200 and joao's request is either accepted or refused with OVERLAP or QUOTA_EXCEEDED
    And never are two ACTIVE bookings overlapping on the vehicle, and never do "Sales" bookings exceed 1 at any instant
    And after both finished, if joao was refused, a retry of joao's booking succeeds

  @critical @concurrency @AC2 @contract_proposal @TEST_TBD-new-split-of-WW-46-11 @pending_po
  Scenario: Change versus create - the target slot goes to exactly one of them
    Given "WW-TEST-3101" is the only E-bike, "Sales" quota 5, marta's "B1" at 14:00-15:00 and the slot 16:00-17:00 is free
    When marta changes "B1" to 16:00-17:00 and joao books 16:00-17:00 on "WW-TEST-3101" at the same instant, both orders, 100 times
    Then exactly one of them holds "WW-TEST-3101" at 16:00 and the other is refused with OVERLAP
    And if the change was refused, "B1" is still 14:00-15:00 on "WW-TEST-3101"
    And no two ACTIVE bookings overlap on the vehicle including the buffer

  @critical @concurrency @AC2 @contract_proposal @TEST_TBD-new-split-of-WW-46-11
  Scenario: Change versus create at the quota limit - the last slot goes to exactly one
    Given "Sales" quota 1 held by nobody at 16:00, two vehicles free, marta's "B1" at 14:00 belongs to "Sales" and has quota 1 at 14:00 only
    When marta changes "B1" to 16:00 and joao books 16:00 in "Sales" at the same instant, 100 times
    Then "Sales" simultaneous bookings at 16:00 are never above 1 in committed data
    And exactly one succeeded and the other got QUOTA_EXCEEDED

  @critical @concurrency @AC2 @contract_proposal @TEST_TBD-new-split-of-WW-46-11
  Scenario: Change versus a quota change by the client manager (BR2)
    Given "Sales" quota 2 with one booking at 16:00, and marta's "B1" at 14:00
    When marta changes "B1" to 16:00 while the client manager lowers the quota of "Sales" to 1, both orders, 100 times
    Then either the change was accepted and the quota is 1 (existing bookings are kept, BR2), or the change was refused with QUOTA_EXCEEDED and "B1" is at 14:00
    And never is the change accepted on the strength of the old quota after the new quota is visible to a later request

  @critical @concurrency @AC2 @contract_proposal @TEST_TBD-new-split-of-WW-46-11
  Scenario: Cancel versus change of the same booking
    Given marta's "B1" at 14:00 and a free slot at 16:00
    When two requests of marta, a cancel and a change to 16:00, are released at the same instant, both orders, 100 times
    Then the cancel is always 200
    And the final status is CANCELLED in every run, never CONFIRMED
    And the change was either applied before the cancel or refused with BOOKING_CANCELLED
    And no quota or vehicle interval stays held by "B1"

  @concurrency @AC2 @TEST_TBD-new-split-of-WW-46-11
  Scenario: Two concurrent changes of the same booking never mix their values
    Given marta's "B1" at 14:00 for 60 minutes
    When change X (start 15:00, duration 60) and change Y (start 17:00, duration 90) are released at the same instant, 100 times
    Then the final interval is exactly X's or exactly Y's, never 15:00 for 90 or 17:00 for 60
    And the quota and vehicle hold exactly the final interval and no leftover of the other

  @concurrency @AC2 @TEST_TBD-new-split-of-WW-46-11
  Scenario: Two bookings swapping slots - no deadlock, invariants kept
    Given marta's "B1" at 14:00 and joao's "B2" at 16:00 on the same vehicle with buffers allowing
    When marta changes "B1" to 16:00 and joao changes "B2" to 14:00 at the same instant, 100 times
    Then the database reports no deadlock (SQLSTATE 40P01) and each request ends with 200 or a refusal code
    And no two ACTIVE bookings overlap on the vehicle

  @critical @concurrency @AC3 @noshow @contract_proposal @TEST_TBD-new-split-of-WW-46-12
  Scenario: Cancel versus the start of the trip
    Given marta's CONFIRMED booking at 14:00 with its start window open and the account able to pay
    When marta cancels it and her start-trip request arrives at the same instant, both orders, 100 times
    Then the final committed state is exactly one of: (a) booking CANCELLED, no trip in progress, no deposit held, or (b) booking STARTED, trip IN_PROGRESS, and the cancel answered 409 BOOKING_IN_PROGRESS
    And never CANCELLED with a trip IN_PROGRESS, and never a deposit held without a trip in progress or pending

  @critical @concurrency @AC1 @noshow @contract_proposal @TEST_TBD-new-split-of-WW-46-12
  Scenario: Cancel versus the no-show release at the deadline (BR21)
    Given marta's CONFIRMED booking from 14:00 and the no-show deadline 14:15
    When marta cancels at 14:15 and the no-show job runs at 14:15 at the same instant, 100 times
    Then the final status is CANCELLED or RELEASED, exactly one, never overwritten afterwards
    And the loser answered according to its own contract (cancel on RELEASED is 409 BOOKING_RELEASED)
    And no charge exists in either outcome and the vehicle and quota are released once

  # ===================================================================== No-show interaction (BR21)

  @AC1 @noshow @TEST_TBD-new-split-of-WW-46-12
  Scenario: A cancelled booking is not later released as a no-show
    Given marta cancels her booking from 14:00 at 13:00
    When the no-show job runs at 14:30
    Then the booking is still "CANCELLED" and has no no-show mark and no charge

  @AC2 @noshow @TEST_TBD-new-split-of-WW-46-12
  Scenario Outline: A change moves the no-show deadline with the start (BR21 "15 minutes after its start")
    Given marta has a CONFIRMED booking "B1" from "2026-12-15T14:00:00Z" for 60 minutes
    And she changes "B1" to start "<newStart>"
    When the no-show job runs at "<runAt>" with no trip started
    Then "B1" is "<status>"

    Examples:
      | newStart             | runAt                | status    |
      | 2026-12-15T16:00:00Z | 2026-12-15T14:16:00Z | CONFIRMED |
      | 2026-12-15T16:00:00Z | 2026-12-15T16:14:00Z | CONFIRMED |
      | 2026-12-15T16:00:00Z | 2026-12-15T16:15:00Z | RELEASED  |
      | 2026-12-15T13:00:00Z | 2026-12-15T13:15:00Z | RELEASED  |

  # ===================================================================== Pending deposit reconciliation (P-4, ADR 0020)

  @AC1 @deposit @pending_afonso @TEST_TBD-new-split-of-WW-46-13
  Scenario: Cancel while the deposit hold is pending (trip STARTING)
    Given marta pressed start, trip "T1" is "STARTING" and the hold is "PENDING"
    When marta cancels the booking
    Then the booking is "CANCELLED" and trip "T1" is "START_FAILED"
    And the hold is voided exactly once, no deposit remains held and no charge is captured

  @AC1 @deposit @concurrency @pending_afonso @TEST_TBD-new-split-of-WW-46-13
  Scenario: The hold succeeds at the provider after the cancel (late confirmation)
    Given the booking was cancelled while the hold was "PENDING"
    When the provider's confirmation of the hold arrives later, and again as a duplicate
    Then the hold ends up released exactly once and the net deposit held for marta is 0

  @AC1 @deposit @pending_afonso @TEST_TBD-new-split-of-WW-46-13
  Scenario: Cancel when no hold exists
    Given marta's booking "B1" is CONFIRMED and no deposit was ever requested
    When marta cancels "B1"
    Then no provider call is made inside the cancel transaction and no ledger entry of kind DEPOSIT_RELEASE is created

  @AC1 @deposit @pending_afonso @TEST_TBD-new-split-of-WW-46-13
  Scenario: The provider is unavailable when the void is attempted
    Given the booking was cancelled while the hold was "PENDING" and the provider is unreachable
    When the reconciliation runs, fails twice, and the provider returns
    Then the hold is voided exactly once and the booking stays CANCELLED
    # Open: is the cancel itself answered 200 while the void is still owed? Not stated in any source. See README F-7.

  # ===================================================================== Account deactivation and role change (PersonBookingsPort)

  @AC1 @port @TEST_TBD-new-split-of-WW-46-14
  Scenario: D-10 - deactivating an account cancels the person's future bookings free of charge
    Given marta has CONFIRMED bookings "B1" and "B2" in the future and joao has "BJ" in the future
    When marta's account is deactivated
    Then "B1" and "B2" are "CANCELLED", their vehicles and "Sales" usage are released, and no charge exists
    And "BJ" is unchanged
    And the cancellation count returned to the deactivation is 2

  @AC5 @port @TEST_TBD-new-split-of-WW-46-14
  Scenario: D-10 - a repeat of the person-level cancel returns 0 and releases nothing more
    Given marta's bookings were cancelled by her deactivation
    When the person-level cancel runs again for marta
    Then it returns 0 and usage and vehicle state are unchanged

  @AC3 @port @contract_proposal @TEST_TBD-new-split-of-WW-46-14
  Scenario: D-10 - deactivation is refused while a trip is in progress and cancels nothing
    # Corrected after review (TD-04): was "409 ACTIVE_TRIP"; the code is only in the XD-14 proposal (PR #102, pending).
    Given marta has a trip IN_PROGRESS and a future CONFIRMED booking "B2"
    When her account deactivation is attempted
    Then it is refused with 409 and "B2" is still CONFIRMED and the account is still active

  @AC3 @port @TEST_TBD-new-split-of-WW-46-14
  Scenario: The person-level cancel skips a booking whose trip is in progress
    Given marta has "B1" STARTED with an IN_PROGRESS trip and "B2" CONFIRMED in the future
    When the person-level cancel runs for marta
    Then it returns 1 and "B1" is still STARTED

  @AC4 @port @isolation @TEST_TBD-new-split-of-WW-46-14
  Scenario: The person-level cancel touches only that person's bookings, and only in that organization
    Given marta (Org-A, Sales) and bruno (Org-B, Sales) each have a future CONFIRMED booking, and joao has one
    When the person-level cancel runs for marta
    Then only marta's booking is CANCELLED and the "Sales" usage of Org-B and the booking of joao are unchanged

  @AC1 @port @TEST_TBD-new-split-of-WW-46-14
  Scenario: Failure of the deactivation after the person-level cancel rolls everything back
    Given marta has two future CONFIRMED bookings
    When the deactivation fails after the person-level cancel but before it commits
    Then both bookings are still CONFIRMED, usage and vehicles are unchanged and the account is still active

  @AC1 @port @pending_po @TEST_TBD-new-split-of-WW-46-14
  Scenario: XD-15b - deactivation also cancels a booking whose start window is open with no trip
    # PROPOSAL (XD-15b, Q3). D-10 text says "future" only; without XD-15b the open-window booking is left to the no-show job.
    Given marta has a CONFIRMED booking from "2026-12-14T08:50:00Z" for 60 minutes with no trip
    When marta's account is deactivated
    Then either the booking is "CANCELLED" (XD-15b) or it is still "CONFIRMED" and is released by the no-show job later with no charge
    And in both cases no charge exists and the account is deactivated

  @AC1 @port @pending_po @TEST_TBD-new-split-of-WW-46-14
  Scenario: XD-15c - removing the EMPLOYEE role cancels the person's future bookings in the same transaction
    # PROPOSAL (XD-15c, Q4). Official text silent on role removal.
    Given marta has two future CONFIRMED bookings
    When marta loses the role "EMPLOYEE"
    Then the bookings are CANCELLED in the same transaction as the role removal and the quota is released
    And if the role removal is refused or rolled back the bookings are still CONFIRMED

  @AC3 @port @pending_po @TEST_TBD-new-split-of-WW-46-14
  Scenario: XD-15c - removing the role is refused while a trip is in progress
    Given marta has a trip IN_PROGRESS and a future CONFIRMED booking
    When marta loses the role "EMPLOYEE"
    Then it is refused and the future booking is still CONFIRMED

  @AC1 @port @concurrency @TEST_TBD-new-split-of-WW-46-14
  Scenario: Deactivation versus marta's own cancel and versus a new booking attempt
    Given marta has one future CONFIRMED booking "B1"
    When her account is deactivated while she cancels "B1" and while she tries to book another vehicle, 100 times
    Then "B1" ends CANCELLED exactly once and usage is released once
    And no booking created by marta is CONFIRMED after the deactivation committed
