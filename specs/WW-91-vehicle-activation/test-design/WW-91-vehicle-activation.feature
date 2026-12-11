@REQ_WW-91
Feature: Activate, deactivate and retire vehicles (US22)
  As a fleet operations manager
  I want to activate, deactivate and retire vehicles without stranding the people who booked them
  So that only usable vehicles are offered and the business KPIs can be computed over active time

  # Independent test design, 2026-12-11, written from the requirements only (spec.md, contracts/, data-model.md, the
  # decision register review-decisions-i4.md, product-baseline.md, ADR 0003/0011/0013). No implementation exists. Not executed.
  #
  # Tags. @REQ_WW-91 on the feature; every scenario carries @TEST_pending (QA creates the Xray Tests, see traceability.md) and
  # the stable criterion id of the Jira issue: @AC1 .. @AC6. Where the proposed per-criterion Tests split one Jira criterion
  # into two Tests (traceability.md), the sub-id is added: @AC1a/@AC1b, @AC3a/@AC3b, @AC4a/@AC4b, @AC6a/@AC6b. Rules that are
  # not a Jira criterion are linked to the closest criterion and carry their decision id (@FR-006a, @Q10, @XD-12 ...).
  #   @pending_po          the expected result depends on an item still pending PO approval. The executable steps state only what
  #                        the official rule fixes; the proposed behaviour is written in "# PROPOSAL:" comment lines, to be turned
  #                        into steps if the PO accepts. These scenarios must not gate a merge until the PO decides.
  #   @po_confirmation     reviewer decision listed for PO confirmation in WW-153 (P1/B, P2/A); executable, but may change.
  #   @needs_WW-30 etc.    the scenario cannot run before that story exists (booking, trip start, hubs, tickets).
  #
  # Fixture conventions. Synthetic data only. Identifiers WW-TEST-91nn are unique to this file. The clock is fixed. Organization
  # "Hospital da Ria" (A) and "Org-B Test Clinic" (B); hubs belong to one organization (WW-105). States that only other stories
  # can produce (RESERVED, IN_USE) are written through the repository as a fixture until WW-87 exists, as vehicle-registration
  # does. "The lifecycle history of vehicle X" is read through the C3 query (contracts/fleet-api-lifecycle-history.md) in
  # system scope; there is no history endpoint. "Signals" are VehicleWithdrawn events captured after commit (C2).

  Background:
    Given the clock is fixed at "2026-12-14T09:00:00Z"
    And I am signed in as a fleet manager

  # ---------------------------------------------------------------------------------------------------------------------------
  # AC1 — Activating sets the active flag without changing the operational state; an inactive vehicle is never offered
  # ---------------------------------------------------------------------------------------------------------------------------

  @TEST_pending @AC1 @AC1a
  Scenario: Activating a newly registered vehicle makes it active and leaves it Available
    Given a registered vehicle with identifier "WW-TEST-9101", type "ELECTRIC_BIKE" and attributes "model=Test-E1"
    And the vehicle "WW-TEST-9101" has version 0
    When I activate vehicle "WW-TEST-9101" with version 0
    Then the response status is 200
    And the vehicle "WW-TEST-9101" has state "AVAILABLE"
    And the vehicle "WW-TEST-9101" is active
    And the vehicle "WW-TEST-9101" has version 1
    And the lifecycle history of vehicle "WW-TEST-9101" has 2 entries
    And the last lifecycle entry of vehicle "WW-TEST-9101" is cause "ACTIVATE" from "AVAILABLE"/inactive to "AVAILABLE"/active at "2026-12-14T09:00:00Z" by the signed-in fleet manager with vehicle version 1
    And no VehicleWithdrawn signal was published for vehicle "WW-TEST-9101"

  @TEST_pending @AC1 @AC1a
  Scenario Outline: Activation never changes the operational state
    Given an allocated vehicle "<vehicle>" of "Hospital da Ria" in state "<state>" and inactive
    When I activate vehicle "<vehicle>" with its current version
    Then the response status is 200
    And the vehicle "<vehicle>" has state "<state>"
    And the vehicle "<vehicle>" is active
    And the last lifecycle entry of vehicle "<vehicle>" is cause "ACTIVATE" from "<state>"/inactive to "<state>"/active

    Examples:
      | vehicle      | state     |
      | WW-TEST-9102 | AVAILABLE |
      | WW-TEST-9103 | RESERVED  |
      | WW-TEST-9104 | IN_USE    |

  @TEST_pending @AC1 @AC1a @Q10
  Scenario Outline: Repeating an action that changes nothing is a 200 no-op without history or signal
    Given an allocated vehicle "<vehicle>" of "Hospital da Ria" in state "<state>" and <flag>
    And the vehicle "<vehicle>" has version 7
    When I <operation> vehicle "<vehicle>" with version 7
    Then the response status is 200
    And the vehicle "<vehicle>" has version 7
    And the vehicle "<vehicle>" has state "<state>"
    And no lifecycle entry was added for vehicle "<vehicle>"
    And no VehicleWithdrawn signal was published for vehicle "<vehicle>"

    Examples:
      | vehicle      | state       | flag     | operation  |
      | WW-TEST-9105 | AVAILABLE   | active   | activate   |
      | WW-TEST-9106 | AVAILABLE   | inactive | deactivate |
      | WW-TEST-9107 | MAINTENANCE | inactive | deactivate |
      # Check order validation -> retired -> stale version -> no-op -> state guard: the no-op wins over the IN_USE guard.
      | WW-TEST-9108 | IN_USE      | inactive | deactivate |

  @TEST_pending @AC1 @AC1a @D-12
  Scenario: An unallocated vehicle can be activated; allocation, activation and state are independent
    Given a registered vehicle with identifier "WW-TEST-9109", type "ELECTRIC_BIKE" and attributes "model=Test-E1"
    And the vehicle "WW-TEST-9109" is unallocated
    When I activate vehicle "WW-TEST-9109" with its current version
    Then the response status is 200
    And the vehicle "WW-TEST-9109" is active
    And the vehicle "WW-TEST-9109" is unallocated

  @TEST_pending @AC1 @AC1a @FR-016
  Scenario: A stale version is refused and changes nothing
    Given an allocated vehicle "WW-TEST-9110" of "Hospital da Ria" in state "AVAILABLE" and inactive
    And the vehicle "WW-TEST-9110" has version 3
    When I activate vehicle "WW-TEST-9110" with version 2
    Then the response status is 409
    And the error code is "VEHICLE_VERSION_CONFLICT"
    And the vehicle "WW-TEST-9110" is inactive
    And the vehicle "WW-TEST-9110" has version 3
    And no lifecycle entry was added for vehicle "WW-TEST-9110"

  @TEST_pending @AC1 @AC1a
  Scenario Outline: Invalid lifecycle requests are refused before anything is read or changed
    When I send "<operation>" for vehicle id "<id>" with body "<body>"
    Then the response status is <status>
    And the error code is "<code>"

    Examples:
      | operation | id                                   | body          | status | code              |
      | activate  | 00000000-0000-0000-0000-000000009199 | {"version":0} | 404    | VEHICLE_NOT_FOUND |
      | activate  | not-a-uuid                           | {"version":0} | 404    | VEHICLE_NOT_FOUND |
      | retire    | 00000000-0000-0000-0000-000000009199 | {"version":0} | 404    | VEHICLE_NOT_FOUND |

  @TEST_pending @AC1 @AC1a
  Scenario: A lifecycle request without a version is a validation error
    Given an allocated vehicle "WW-TEST-9111" of "Hospital da Ria" in state "AVAILABLE" and inactive
    When I send "activate" for vehicle "WW-TEST-9111" with body "{}"
    Then the response status is 422
    And the error code is "VALIDATION_FAILED"
    And the error lists field "version"
    And the vehicle "WW-TEST-9111" is inactive

  @TEST_pending @AC1 @AC1b @needs_WW-29 @needs_WW-30
  Scenario: An inactive vehicle is never offered in search nor assigned by a booking
    # Owned by WW-29/WW-30 (FR-C1); WW-91 re-runs it once they exist. Both vehicles are identical except the active flag.
    Given hub "North" of "Hospital da Ria" with capacity 10
    And an active vehicle "WW-TEST-9112" of type "ELECTRIC_BIKE" at hub "North" with battery 90 percent
    And an inactive vehicle "WW-TEST-9113" of type "ELECTRIC_BIKE" at hub "North" with battery 95 percent
    When employee "emp-radiology-1" of department "Radiology" searches "ELECTRIC_BIKE" at hub "North" for "2026-12-15T10:00:00Z" to "2026-12-15T11:00:00Z"
    Then the search result does not contain vehicle "WW-TEST-9113"
    When employee "emp-radiology-1" books "ELECTRIC_BIKE" at hub "North" for "2026-12-15T10:00:00Z" to "2026-12-15T11:00:00Z"
    And employee "emp-radiology-2" books "ELECTRIC_BIKE" at hub "North" for "2026-12-15T10:00:00Z" to "2026-12-15T11:00:00Z"
    Then the first booking is on vehicle "WW-TEST-9112"
    And the second booking is refused
    And no booking exists on vehicle "WW-TEST-9113"

  # ---------------------------------------------------------------------------------------------------------------------------
  # AC2 — Activation never clears a blocking condition
  # ---------------------------------------------------------------------------------------------------------------------------

  @TEST_pending @AC2 @needs_WW-116
  Scenario: Activating a vehicle in maintenance keeps it in maintenance, unavailable and not offered
    Given an allocated vehicle "WW-TEST-9120" of "Hospital da Ria" in state "AVAILABLE" and inactive
    And a blocking "BRAKES" ticket on vehicle "WW-TEST-9120" assigned to technician "carlos.mendes"
    And the vehicle "WW-TEST-9120" has state "MAINTENANCE"
    When I activate vehicle "WW-TEST-9120" with its current version
    Then the response status is 200
    And the vehicle "WW-TEST-9120" is active
    And the vehicle "WW-TEST-9120" has state "MAINTENANCE"
    And the "BRAKES" ticket of vehicle "WW-TEST-9120" is still "ASSIGNED"
    And the last lifecycle entry of vehicle "WW-TEST-9120" is cause "ACTIVATE" from "MAINTENANCE"/inactive to "MAINTENANCE"/active

  @TEST_pending @AC2 @needs_WW-35
  Scenario: Only the WW-35 release takes an activated vehicle out of maintenance, and it keeps the flag
    Given an allocated vehicle "WW-TEST-9121" of "Hospital da Ria" in state "AVAILABLE" and inactive
    And a blocking "BRAKES" ticket on vehicle "WW-TEST-9121" assigned to technician "carlos.mendes"
    And I have activated vehicle "WW-TEST-9121"
    And technician "carlos.mendes" has started the "BRAKES" ticket of vehicle "WW-TEST-9121"
    When technician "carlos.mendes" resolves the "BRAKES" ticket of vehicle "WW-TEST-9121"
    Then the vehicle release is "RELEASED"
    And the stored vehicle "WW-TEST-9121" has state "AVAILABLE"
    And the vehicle "WW-TEST-9121" is active
    And the last lifecycle entry of vehicle "WW-TEST-9121" is cause "MAINTENANCE_RELEASED" from "MAINTENANCE"/active to "AVAILABLE"/active by actor kind "USER" with the ticket id of the "BRAKES" ticket

  # ---------------------------------------------------------------------------------------------------------------------------
  # AC3 — Deactivation moves bookings not yet started; the user is notified only when no equivalent exists
  # ---------------------------------------------------------------------------------------------------------------------------

  @TEST_pending @AC3 @AC3a
  Scenario Outline: Deactivation clears the flag, keeps the state and publishes one signal after commit
    Given an allocated vehicle "<vehicle>" of "Hospital da Ria" in state "<state>" and active
    And the vehicle "<vehicle>" has version 4
    When I deactivate vehicle "<vehicle>" with version 4
    Then the response status is 200
    And the vehicle "<vehicle>" is inactive
    And the vehicle "<vehicle>" has state "<state>"
    And the vehicle "<vehicle>" has version 5
    And the last lifecycle entry of vehicle "<vehicle>" is cause "DEACTIVATE" from "<state>"/active to "<state>"/inactive with vehicle version 5
    And exactly 1 VehicleWithdrawn signal was published for vehicle "<vehicle>" with reason "DEACTIVATED", organization "Hospital da Ria" and vehicle version 5

    Examples:
      | vehicle      | state       |
      # N8, ADR 0013: deactivation never becomes MAINTENANCE.
      | WW-TEST-9130 | AVAILABLE   |
      | WW-TEST-9131 | MAINTENANCE |

  @TEST_pending @AC3 @AC3a @po_confirmation @P2/A
  Scenario: A Reserved vehicle can be deactivated and keeps its state on the fleet side
    Given an allocated vehicle "WW-TEST-9132" of "Hospital da Ria" in state "RESERVED" and active
    When I deactivate vehicle "WW-TEST-9132" with its current version
    Then the response status is 200
    And the vehicle "WW-TEST-9132" is inactive
    And the vehicle "WW-TEST-9132" has state "RESERVED"
    And exactly 1 VehicleWithdrawn signal was published for vehicle "WW-TEST-9132" with reason "DEACTIVATED"

  @TEST_pending @AC3 @AC3a @needs_WW-30 @needs_WW-105
  Scenario: Deactivating a vehicle moves each booking not yet started to an equivalent vehicle without notice
    # Fixture: hub North of Hospital da Ria holds WW-TEST-9133 (to deactivate) and two equivalent vehicles, both active, at North,
    # same type, free. Bookings belong to department Radiology; quota 3. Turnaround 10 min (BR22).
    Given hub "North" of "Hospital da Ria" with capacity 10
    And active vehicles "WW-TEST-9133", "WW-TEST-9134" and "WW-TEST-9135" of type "ELECTRIC_BIKE" at hub "North"
    And a confirmed booking "BK-9133-1" of employee "emp-radiology-1" in department "Radiology" on vehicle "WW-TEST-9133" from "2026-12-15T10:00:00Z" to "2026-12-15T11:00:00Z"
    And a confirmed booking "BK-9133-2" of employee "emp-radiology-2" in department "Radiology" on vehicle "WW-TEST-9133" from "2026-12-16T14:00:00Z" to "2026-12-16T15:30:00Z"
    And vehicle "WW-TEST-9134" has a confirmed booking from "2026-12-15T10:30:00Z" to "2026-12-15T12:00:00Z"
    When I deactivate vehicle "WW-TEST-9133" with its current version
    And the reassignment for vehicle "WW-TEST-9133" has finished
    Then booking "BK-9133-1" is "CONFIRMED" on vehicle "WW-TEST-9135"
    And booking "BK-9133-2" is "CONFIRMED" on an equivalent vehicle of type "ELECTRIC_BIKE" at hub "North" other than "WW-TEST-9133"
    And bookings "BK-9133-1" and "BK-9133-2" keep their id, owner, department "Radiology", hub "North" and interval
    And department "Radiology" has the same quota usage at "2026-12-15T10:15:00Z" as before the deactivation
    And no booking remains on vehicle "WW-TEST-9133"
    And no notification and no My Bookings warning exists for "emp-radiology-1" or "emp-radiology-2"
    And no two bookings of any vehicle overlap including the turnaround buffer

  @TEST_pending @AC3 @AC3a @needs_WW-30 @needs_WW-105 @D-17
  Scenario Outline: Only an equivalent vehicle is chosen (D-17, P5/A, BR1, BR22, BR17)
    # One invalid and one valid candidate; the booking must land on the valid one, never on the invalid one.
    Given hub "North" of "Hospital da Ria" with capacity 10
    And an active vehicle "WW-TEST-9140" of type "ELECTRIC_BIKE" at hub "North" with battery 60 percent
    And a confirmed booking "BK-9140" in department "Radiology" on vehicle "WW-TEST-9140" from "2026-12-15T10:10:00Z" to "2026-12-15T11:00:00Z"
    And a candidate vehicle "WW-TEST-9141" that <defect> with battery 100 percent
    And an active vehicle "WW-TEST-9142" of type "ELECTRIC_BIKE" at hub "North" with battery 30 percent and no bookings
    When I deactivate vehicle "WW-TEST-9140" with its current version
    And the reassignment for vehicle "WW-TEST-9140" has finished
    Then booking "BK-9140" is "CONFIRMED" on vehicle "WW-TEST-9142"
    And no booking exists on vehicle "WW-TEST-9141" from "2026-12-15T10:10:00Z" to "2026-12-15T11:00:00Z"

    Examples:
      | defect                                                                                                         |
      | is of type "ELECTRIC_BIKE" at hub "North" but inactive                                                         |
      | is of type "ELECTRIC_BIKE" at hub "North" but in state "MAINTENANCE"                                           |
      | is of type "CARGO_BIKE" at hub "North"                                                                         |
      | is of type "ELECTRIC_BIKE" at hub "South" of "Hospital da Ria"                                                 |
      | is of type "ELECTRIC_BIKE" at hub "B-North" of "Org-B Test Clinic"                                             |
      | is of type "ELECTRIC_BIKE" at hub "North" with a booking ending at "2026-12-15T10:01:00Z"                       |
      | is of type "ELECTRIC_BIKE", in a trip planned to return to hub "North" at "2026-12-15T09:30:00Z"               |
      | is of type "ELECTRIC_BIKE", in transit to hub "North" on a started relocation                                  |
      | is of type "ELECTRIC_BIKE" at hub "North" but retired                                                          |

  @TEST_pending @AC3 @AC3a @needs_WW-30 @BR22
  Scenario Outline: The turnaround buffer boundary of the candidate (BR1, BR22, test-strategy boundary)
    Given hub "North" of "Hospital da Ria" with capacity 10
    And an active vehicle "<withdrawn>" of type "ELECTRIC_BIKE" at hub "North"
    And a confirmed booking "<booking>" in department "Radiology" on vehicle "<withdrawn>" from "2026-12-15T10:10:00Z" to "2026-12-15T11:00:00Z"
    And an active vehicle "<candidate>" of type "ELECTRIC_BIKE" at hub "North" whose only booking ends at "<previous end>"
    When I deactivate vehicle "<withdrawn>" with its current version
    And the reassignment for vehicle "<withdrawn>" has finished
    Then booking "<booking>" is <outcome> vehicle "<candidate>"

    Examples:
      | withdrawn    | booking | candidate    | previous end         | outcome  |
      | WW-TEST-9143 | BK-9143 | WW-TEST-9144 | 2026-12-15T10:00:00Z | on       |
      | WW-TEST-9145 | BK-9145 | WW-TEST-9146 | 2026-12-15T10:01:00Z | not on   |

  @TEST_pending @AC3 @AC3a @needs_WW-30 @BR20
  Scenario Outline: Among equivalent vehicles, BR20 ranking picks the most slack, then the highest battery
    Given hub "North" of "Hospital da Ria" with capacity 10
    And an active vehicle "<withdrawn>" of type "ELECTRIC_BIKE" at hub "North"
    And a confirmed booking "<booking>" in department "Radiology" on vehicle "<withdrawn>" from "2026-12-15T12:00:00Z" to "2026-12-15T13:00:00Z"
    And an active vehicle "<v1>" of type "ELECTRIC_BIKE" at hub "North" with battery <b1> percent whose previous booking ends at "<end1>"
    And an active vehicle "<v2>" of type "ELECTRIC_BIKE" at hub "North" with battery <b2> percent whose previous booking ends at "<end2>"
    When I deactivate vehicle "<withdrawn>" with its current version
    And the reassignment for vehicle "<withdrawn>" has finished
    Then booking "<booking>" is "CONFIRMED" on vehicle "<chosen>"

    Examples:
      | withdrawn    | booking | v1           | b1 | end1                 | v2           | b2 | end2                 | chosen       |
      | WW-TEST-9147 | BK-9147 | WW-TEST-9148 | 40 | 2026-12-15T08:00:00Z | WW-TEST-9149 | 90 | 2026-12-15T11:00:00Z | WW-TEST-9148 |
      | WW-TEST-9150 | BK-9150 | WW-TEST-9151 | 60 | 2026-12-15T08:00:00Z | WW-TEST-9152 | 80 | 2026-12-15T08:00:00Z | WW-TEST-9152 |

  @TEST_pending @AC3 @AC3a @needs_WW-30 @po_confirmation @P2/A
  Scenario Outline: Which bookings are in scope of the reassignment
    # Now is 09:00. No-show 15 min. In scope: Confirmed, trip not started, not expired, including an open window (P2/A).
    Given hub "North" of "Hospital da Ria" with capacity 10
    And an active vehicle "<withdrawn>" of type "ELECTRIC_BIKE" at hub "North"
    And an active vehicle "<spare>" of type "ELECTRIC_BIKE" at hub "North" with no bookings
    And a booking "<booking>" on vehicle "<withdrawn>" from "<start>" to "<end>" with status "<status>"
    When I deactivate vehicle "<withdrawn>" with its current version
    And the reassignment for vehicle "<withdrawn>" has finished
    Then booking "<booking>" is on vehicle "<expected vehicle>" with status "<expected status>"

    Examples:
      | withdrawn    | spare        | booking | start                | end                  | status    | expected vehicle | expected status |
      # window opened 1 s ago, trip not started
      | WW-TEST-9153 | WW-TEST-9154 | BK-9153 | 2026-12-14T08:59:59Z | 2026-12-14T10:00:00Z | CONFIRMED | WW-TEST-9154     | CONFIRMED       |
      # starts exactly now (edge case "a booking starting exactly now")
      | WW-TEST-9155 | WW-TEST-9156 | BK-9155 | 2026-12-14T09:00:00Z | 2026-12-14T10:00:00Z | CONFIRMED | WW-TEST-9156     | CONFIRMED       |
      | WW-TEST-9157 | WW-TEST-9158 | BK-9157 | 2026-12-14T09:00:01Z | 2026-12-14T10:00:00Z | CONFIRMED | WW-TEST-9158     | CONFIRMED       |
      | WW-TEST-9159 | WW-TEST-9160 | BK-9159 | 2026-12-14T08:00:00Z | 2026-12-14T08:30:00Z | RELEASED  | WW-TEST-9159     | RELEASED        |
      | WW-TEST-9161 | WW-TEST-9162 | BK-9161 | 2026-12-15T10:00:00Z | 2026-12-15T11:00:00Z | CANCELLED | WW-TEST-9161     | CANCELLED       |

  @TEST_pending @AC3 @AC3a @needs_WW-30 @needs_WW-87 @po_confirmation @P2/A
  Scenario: Reassigning an open-window booking moves the Reserved state to the new vehicle
    Given hub "North" of "Hospital da Ria" with capacity 10
    And an active vehicle "WW-TEST-9163" of type "ELECTRIC_BIKE" at hub "North" in state "RESERVED" for booking "BK-9163" from "2026-12-14T08:55:00Z" to "2026-12-14T10:00:00Z"
    And an active vehicle "WW-TEST-9164" of type "ELECTRIC_BIKE" at hub "North" in state "AVAILABLE" with no bookings
    When I deactivate vehicle "WW-TEST-9163" with its current version
    And the reassignment for vehicle "WW-TEST-9163" has finished
    Then booking "BK-9163" is "CONFIRMED" on vehicle "WW-TEST-9164"
    And the vehicle "WW-TEST-9163" has state "AVAILABLE"
    And the vehicle "WW-TEST-9163" is inactive
    And the vehicle "WW-TEST-9164" has state "RESERVED"
    And the lifecycle history records "WW-TEST-9163" RESERVED to AVAILABLE and "WW-TEST-9164" AVAILABLE to RESERVED with actor kind "SYSTEM"

  @TEST_pending @AC3 @AC3a @needs_WW-30 @needs_WW-23 @BR2
  Scenario: A booking is moved even if the department quota was lowered below its usage
    Given hub "North" of "Hospital da Ria" with capacity 10
    And department "Radiology" with quota 2 and two confirmed bookings from "2026-12-15T10:00:00Z" to "2026-12-15T11:00:00Z", one of them "BK-9165" on vehicle "WW-TEST-9165"
    And an active vehicle "WW-TEST-9166" of type "ELECTRIC_BIKE" at hub "North" with no bookings
    And the quota of department "Radiology" is lowered to 1
    When I deactivate vehicle "WW-TEST-9165" with its current version
    And the reassignment for vehicle "WW-TEST-9165" has finished
    Then booking "BK-9165" is "CONFIRMED" on vehicle "WW-TEST-9166"
    And department "Radiology" still has 2 confirmed bookings from "2026-12-15T10:00:00Z" to "2026-12-15T11:00:00Z"

  @TEST_pending @AC3 @AC3b @needs_WW-30
  Scenario: With no equivalent vehicle, the owner of the booking is notified in the app
    Given hub "North" of "Hospital da Ria" with capacity 10
    And an active vehicle "WW-TEST-9170" of type "CARGO_BIKE" at hub "North", the only "CARGO_BIKE" of the organization
    And a confirmed booking "BK-9170" of employee "emp-logistics-1" on vehicle "WW-TEST-9170" from "2026-12-15T10:00:00Z" to "2026-12-15T11:00:00Z"
    When I deactivate vehicle "WW-TEST-9170" with its current version
    And the reassignment for vehicle "WW-TEST-9170" has finished
    Then employee "emp-logistics-1" sees in the app a notice about booking "BK-9170"
    And no other employee sees a notice about booking "BK-9170"

  @TEST_pending @AC3 @AC3b @pending_po @XD-11 @P3/A @needs_WW-30 @needs_WW-87
  Scenario: No equivalent vehicle: what happens to the booking (P3/A)
    # Official rule (Jira AC3, ADR 0013): the owner is notified in the app when no equivalent exists. What happens to the booking
    # itself is not defined. The executable steps assert only invariants that hold under any reading: the booking is not silently
    # moved to a non-equivalent vehicle and no other booking is touched.
    Given hub "North" of "Hospital da Ria" with capacity 10
    And an active vehicle "WW-TEST-9171" of type "CARGO_BIKE" at hub "North", the only "CARGO_BIKE" of the organization
    And an active vehicle "WW-TEST-9172" of type "ELECTRIC_BIKE" at hub "North" with no bookings
    And a confirmed booking "BK-9171" of employee "emp-logistics-1" on vehicle "WW-TEST-9171" from "2026-12-15T10:00:00Z" to "2026-12-15T11:00:00Z"
    When I deactivate vehicle "WW-TEST-9171" with its current version
    And the reassignment for vehicle "WW-TEST-9171" has finished
    Then employee "emp-logistics-1" sees in the app a notice about booking "BK-9171"
    And booking "BK-9171" is not on vehicle "WW-TEST-9172"
    # PROPOSAL (P3/A, XD-11, pending PO approval):
    # And booking "BK-9171" is "CONFIRMED" on vehicle "WW-TEST-9171" with the same id, interval, department and quota usage
    # And My Bookings of "emp-logistics-1" shows exactly 1 warning, on booking "BK-9171"
    # And no warning row is stored (the warning is derived when My Bookings is read)
    # When I activate vehicle "WW-TEST-9171" with its current version
    # Then My Bookings of "emp-logistics-1" shows no warning
    # (window-open variant) When the clock reaches "2026-12-15T10:00:00Z" and no equivalent exists
    # Then the vehicle "WW-TEST-9171" has state "RESERVED" and is inactive
    # And the trip start of booking "BK-9171" on vehicle "WW-TEST-9171" is refused
    # And at "2026-12-15T10:15:00Z" booking "BK-9171" is released with no fee (BR21)
    # (retry variant) When an equivalent "CARGO_BIKE" arrives at hub "North" before "2026-12-15T10:00:00Z"
    # Then at window opening booking "BK-9171" is "CONFIRMED" on it and the warning disappears

  @TEST_pending @AC3 @AC3b @pending_po @XD-09 @P4/A @needs_WW-30 @needs_WW-23
  Scenario: Type eligibility accepted at confirmation is kept by the reassignment (P4/A)
    # Official rule D-17: the candidate must be "allowed for the department", read with the current rules. After the department
    # denies ELECTRIC_BIKE, no candidate is allowed, so the official outcome is the no-equivalent path (owner notified).
    Given hub "North" of "Hospital da Ria" with capacity 10
    And active vehicles "WW-TEST-9173" and "WW-TEST-9174" of type "ELECTRIC_BIKE" at hub "North"
    And a confirmed booking "BK-9173" of employee "emp-radiology-1" in department "Radiology" on vehicle "WW-TEST-9173" from "2026-12-15T10:00:00Z" to "2026-12-15T11:00:00Z"
    And department "Radiology" then denies vehicle type "ELECTRIC_BIKE"
    When I deactivate vehicle "WW-TEST-9173" with its current version
    And the reassignment for vehicle "WW-TEST-9173" has finished
    Then employee "emp-radiology-1" sees in the app a notice about booking "BK-9173"
    # PROPOSAL (P4/A, XD-09): the booking keeps the type eligibility accepted at confirmation:
    # Then booking "BK-9173" is "CONFIRMED" on vehicle "WW-TEST-9174"
    # And employee "emp-radiology-1" sees no notice about booking "BK-9173"

  @TEST_pending @AC3 @AC3a @pending_po @XD-09 @needs_WW-30
  Scenario: A short booking past its own end is not reassigned (start deadline min(start + no-show, end))
    # Official rule BR21: a booking is released 15 min after its start, so at 09:12 a 09:00-09:10 booking is still unreleased and
    # in scope (Confirmed, trip not started). The executable step asserts only what both readings share.
    Given the clock is fixed at "2026-12-14T09:12:00Z"
    And hub "North" of "Hospital da Ria" with capacity 10
    And an active vehicle "WW-TEST-9175" of type "ELECTRIC_BIKE" at hub "North"
    And an active vehicle "WW-TEST-9176" of type "ELECTRIC_BIKE" at hub "North" with no bookings
    And a confirmed booking "BK-9175" on vehicle "WW-TEST-9175" from "2026-12-14T09:00:00Z" to "2026-12-14T09:10:00Z" whose trip has not started
    When I deactivate vehicle "WW-TEST-9175" with its current version
    And the reassignment for vehicle "WW-TEST-9175" has finished
    Then no booking exists on vehicle "WW-TEST-9176" after "2026-12-14T09:10:00Z"
    # Official reading: Then booking "BK-9175" is "CONFIRMED" on vehicle "WW-TEST-9176" (still in scope until 09:15).
    # PROPOSAL (XD-09): the start deadline is min(09:15, 09:10) = 09:10, the booking is expired at 09:12:
    # Then booking "BK-9175" stays on vehicle "WW-TEST-9175" and is not reassigned.

  @TEST_pending @AC3 @AC3a @FR-013
  Scenario: No signal is published for a refusal, a no-op or a rolled-back change
    Given an allocated vehicle "WW-TEST-9177" of "Hospital da Ria" in state "IN_USE" and active
    And an allocated vehicle "WW-TEST-9178" of "Hospital da Ria" in state "AVAILABLE" and inactive
    And an allocated vehicle "WW-TEST-9179" of "Hospital da Ria" in state "AVAILABLE" and active
    And the history write for vehicle "WW-TEST-9179" is made to fail
    When I deactivate vehicle "WW-TEST-9177" with its current version
    And I deactivate vehicle "WW-TEST-9178" with its current version
    And I deactivate vehicle "WW-TEST-9179" with its current version
    Then no VehicleWithdrawn signal was published for vehicles "WW-TEST-9177", "WW-TEST-9178" or "WW-TEST-9179"
    And the vehicle "WW-TEST-9179" is active
    And no lifecycle entry was added for vehicle "WW-TEST-9179"

  # ---------------------------------------------------------------------------------------------------------------------------
  # AC4 — In use cannot be retired; Retired is final; the error shows the current state
  # ---------------------------------------------------------------------------------------------------------------------------

  @TEST_pending @AC4 @AC4a
  Scenario Outline: Retiring a vehicle In use or Reserved is refused and shows the current state
    Given an allocated vehicle "<vehicle>" of "Hospital da Ria" in state "<state>" and active
    When I retire vehicle "<vehicle>" with its current version
    Then the response status is 409
    And the error code is "VEHICLE_LIFECYCLE_CONFLICT"
    And the error shows current state "<state>" and active "true"
    And the vehicle "<vehicle>" has state "<state>"
    And the vehicle "<vehicle>" is active
    And no lifecycle entry was added for vehicle "<vehicle>"
    And no VehicleWithdrawn signal was published for vehicle "<vehicle>"

    Examples:
      | vehicle      | state    |
      | WW-TEST-9180 | IN_USE   |
      # Figure 3.3 has no Reserved -> Retired edge (Q7).
      | WW-TEST-9181 | RESERVED |

  @TEST_pending @AC4 @AC4a @po_confirmation @P1/B
  Scenario: Deactivating a vehicle In use is refused, the trip continues and nothing is scheduled
    Given an allocated vehicle "WW-TEST-9182" of "Hospital da Ria" in state "IN_USE" and active
    When I deactivate vehicle "WW-TEST-9182" with its current version
    Then the response status is 409
    And the error code is "VEHICLE_LIFECYCLE_CONFLICT"
    And the error shows current state "IN_USE" and active "true"
    And the vehicle "WW-TEST-9182" has state "IN_USE"
    And the vehicle "WW-TEST-9182" is active
    And no deferred deactivation exists for vehicle "WW-TEST-9182"

  @TEST_pending @AC4 @AC4a @Q8
  Scenario Outline: Retiring an Available or Maintenance vehicle sets Retired and inactive in one change
    Given an allocated vehicle "<vehicle>" of "Hospital da Ria" in state "<state>" and <flag> at hub "North"
    And the vehicle "<vehicle>" has version 6
    When I retire vehicle "<vehicle>" with version 6
    Then the response status is 200
    And the vehicle "<vehicle>" has state "RETIRED"
    And the vehicle "<vehicle>" is inactive
    And the vehicle "<vehicle>" has version 7
    And the lifecycle history of vehicle "<vehicle>" gained exactly 1 entry: cause "RETIRE" from "<state>"/<flag> to "RETIRED"/inactive
    And exactly 1 VehicleWithdrawn signal was published for vehicle "<vehicle>" with reason "RETIRED" and vehicle version 7
    And the vehicle "<vehicle>" is still allocated to "Hospital da Ria"
    And the vehicle "<vehicle>" still has current hub "North"

    Examples:
      | vehicle      | state       | flag     |
      | WW-TEST-9183 | AVAILABLE   | active   |
      | WW-TEST-9184 | AVAILABLE   | inactive |
      | WW-TEST-9185 | MAINTENANCE | active   |
      | WW-TEST-9186 | MAINTENANCE | inactive |

  @TEST_pending @AC4 @AC4a @FR-020 @XD-02 @XD-12 @needs_WW-105
  Scenario: Retirement and deactivation free no hub place and do not change the allocated count
    Given hub "North" of "Hospital da Ria" with capacity 10 holding 10 vehicles, among them "WW-TEST-9187" and "WW-TEST-9188"
    And "Hospital da Ria" has 12 allocated vehicles
    When I retire vehicle "WW-TEST-9187" with its current version
    And I deactivate vehicle "WW-TEST-9188" with its current version
    Then hub "North" holds 10 of 10
    And "Hospital da Ria" has 12 allocated vehicles
    And a return of another vehicle of "Hospital da Ria" to hub "North" is refused with "HUB_FULL"

  @TEST_pending @AC4 @AC4a @needs_WW-30
  Scenario: Retiring a vehicle with bookings not yet started reassigns them exactly as deactivation does
    # Official requirement: Jira intro "withdrawing a vehicle moves its future bookings". Only the no-candidate outcome is P3/A.
    Given hub "North" of "Hospital da Ria" with capacity 10
    And an active vehicle "WW-TEST-9189" of type "ELECTRIC_BIKE" at hub "North"
    And an active vehicle "WW-TEST-9190" of type "ELECTRIC_BIKE" at hub "North" with no bookings
    And a confirmed booking "BK-9189" of employee "emp-radiology-1" on vehicle "WW-TEST-9189" from "2026-12-15T10:00:00Z" to "2026-12-15T11:00:00Z"
    When I retire vehicle "WW-TEST-9189" with its current version
    And the reassignment for vehicle "WW-TEST-9189" has finished
    Then booking "BK-9189" is "CONFIRMED" on vehicle "WW-TEST-9190" with the same id and interval
    And no notification and no My Bookings warning exists for "emp-radiology-1"

  @TEST_pending @AC4 @AC4a @pending_po @XD-11 @needs_WW-30 @needs_WW-87
  Scenario: Retired vehicle with a booking and no equivalent (P3/A applied to retirement)
    # Official: the owner is notified in the app; the booking outcome is not defined.
    Given hub "North" of "Hospital da Ria" with capacity 10
    And an active vehicle "WW-TEST-9191" of type "CARGO_BIKE" at hub "North", the only "CARGO_BIKE" of the organization
    And a confirmed booking "BK-9191" of employee "emp-logistics-1" on vehicle "WW-TEST-9191" from "2026-12-15T10:00:00Z" to "2026-12-15T11:00:00Z"
    When I retire vehicle "WW-TEST-9191" with its current version
    And the reassignment for vehicle "WW-TEST-9191" has finished
    Then employee "emp-logistics-1" sees in the app a notice about booking "BK-9191"
    And the vehicle "WW-TEST-9191" has state "RETIRED"
    # PROPOSAL (P3/A, XD-11): booking "BK-9191" stays CONFIRMED with a derived warning; when the clock reaches 10:00 the vehicle
    # stays RETIRED (never RESERVED); the trip start is refused; at 10:15 the booking is released with no fee.

  @TEST_pending @AC4 @AC4b
  Scenario Outline: A retired vehicle refuses every later change and the error shows the current state
    Given a retired vehicle "<vehicle>" of "Hospital da Ria"
    And the vehicle "<vehicle>" has version 9
    When I <operation> vehicle "<vehicle>" with version 9
    Then the response status is 409
    And the error code is "<code>"
    And the error shows current state "RETIRED" and active "false"
    And the vehicle "<vehicle>" has state "RETIRED"
    And the vehicle "<vehicle>" has version 9
    And no lifecycle entry was added for vehicle "<vehicle>"
    And no VehicleWithdrawn signal was published for vehicle "<vehicle>"

    Examples:
      | vehicle      | operation                                                | code                       |
      | WW-TEST-9192 | activate                                                 | VEHICLE_LIFECYCLE_CONFLICT |
      # Not a no-op even though the flag already matches (edge case "Repeated actions").
      | WW-TEST-9193 | deactivate                                               | VEHICLE_LIFECYCLE_CONFLICT |
      | WW-TEST-9194 | retire                                                   | VEHICLE_LIFECYCLE_CONFLICT |
      # FR-008: the existing edit refusal keeps its code and gains currentState.
      | WW-TEST-9195 | change type to "ELECTRIC_BIKE" and attributes "model=X" of | VEHICLE_NOT_EDITABLE       |

  @TEST_pending @AC4 @AC4b
  Scenario: A retired vehicle is refused even with a stale version (retired is checked before the version)
    Given a retired vehicle "WW-TEST-9196" of "Hospital da Ria"
    And the vehicle "WW-TEST-9196" has version 9
    When I activate vehicle "WW-TEST-9196" with version 2
    Then the response status is 409
    And the error code is "VEHICLE_LIFECYCLE_CONFLICT"
    And the error shows current state "RETIRED" and active "false"

  @TEST_pending @AC4 @AC4b @Q9
  Scenario: A telemetry message that would change nothing on a retired vehicle stays a silent no-op
    Given a retired vehicle "WW-TEST-9197" of "Hospital da Ria"
    When vehicle "WW-TEST-9197" reports battery 80 percent at hub "HUB-AVEIRO" with no fault codes
    Then the vehicle "WW-TEST-9197" has state "RETIRED"
    And no lifecycle entry was added for vehicle "WW-TEST-9197"

  @TEST_pending @AC4 @AC4b @XD-12 @FR-006a @needs_WW-105
  Scenario: Confirming the physical removal of a retired vehicle deallocates it and frees its hub place
    # spec.md US3 scenario 6 (PO decision XD-12, 2026-12-09). Numbers: North 10 of 10 -> 9 of 10; F 12 -> 11.
    Given hub "North" of "Hospital da Ria" with capacity 10 holding 10 vehicles, among them "WW-TEST-9198"
    And "Hospital da Ria" has 12 allocated vehicles
    And the global retired total is 3
    And vehicle "WW-TEST-9198" has 2 past trips, 1 past booking and 1 resolved ticket
    And I have retired vehicle "WW-TEST-9198"
    And the global retired total is 4
    When I confirm the physical removal of vehicle "WW-TEST-9198" with its current version
    Then the response status is 200
    And the vehicle "WW-TEST-9198" is unallocated
    And the vehicle "WW-TEST-9198" has no current hub
    And the vehicle "WW-TEST-9198" has state "RETIRED"
    And hub "North" holds 9 of 10
    And "Hospital da Ria" has 11 allocated vehicles
    And the global retired total is 4
    And the lifecycle history of vehicle "WW-TEST-9198" gained exactly 1 entry with cause "DEALLOCATED"
    And vehicle "WW-TEST-9198" still has 2 past trips, 1 past booking, 1 resolved ticket and all earlier lifecycle entries
    And a return of another vehicle of "Hospital da Ria" to hub "North" is accepted

  @TEST_pending @AC4 @AC4b @XD-12 @FR-006a
  Scenario: Repeating the removal confirmation on a deallocated vehicle is a 200 no-op
    Given a retired vehicle "WW-TEST-9199" of "Hospital da Ria" whose physical removal was confirmed
    When I confirm the physical removal of vehicle "WW-TEST-9199" with its current version
    Then the response status is 200
    And no lifecycle entry was added for vehicle "WW-TEST-9199"
    And the vehicle "WW-TEST-9199" is unallocated

  @TEST_pending @AC4 @AC4b @XD-12 @FR-006a
  Scenario Outline: The removal can only be confirmed for a retired vehicle
    Given an allocated vehicle "<vehicle>" of "Hospital da Ria" in state "<state>" and active at hub "North"
    When I confirm the physical removal of vehicle "<vehicle>" with its current version
    Then the response status is 409
    And the error code is "VEHICLE_LIFECYCLE_CONFLICT"
    And the error shows current state "<state>" and active "true"
    And the vehicle "<vehicle>" is still allocated to "Hospital da Ria"
    And the vehicle "<vehicle>" still has current hub "North"

    Examples:
      | vehicle      | state       |
      | WW-TEST-9200 | AVAILABLE   |
      | WW-TEST-9201 | RESERVED    |
      | WW-TEST-9202 | IN_USE      |
      | WW-TEST-9203 | MAINTENANCE |

  @TEST_pending @AC4 @AC4b @pending_po @Q16 @needs_WW-116
  Scenario: Removal confirmation of a retired vehicle with an unresolved ticket (Q16)
    # Official rule (XD-12 PO decision): after the confirmation the vehicle is deallocated; nothing official refuses it because of a
    # ticket. The PO rule of PR #84 forbids *transferring* a vehicle with unresolved tickets to another organization; whether a
    # deallocation counts as a transfer is exactly what Q16 asks. The executable steps assert only what holds either way.
    Given a retired vehicle "WW-TEST-9204" of "Hospital da Ria" at hub "North"
    And a non-blocking "COSMETIC_BODY" ticket on vehicle "WW-TEST-9204" assigned to technician "carlos.mendes"
    When I confirm the physical removal of vehicle "WW-TEST-9204" with its current version
    Then the "COSMETIC_BODY" ticket of vehicle "WW-TEST-9204" keeps organization "Hospital da Ria"
    And the "COSMETIC_BODY" ticket of vehicle "WW-TEST-9204" is still "ASSIGNED"
    # PROPOSAL (Q16, engineering recommendation, proposal for PO confirmation):
    # Then the response status is 409
    # And the error code is "VEHICLE_HAS_UNRESOLVED_TICKETS"
    # And the vehicle "WW-TEST-9204" is still allocated to "Hospital da Ria" with current hub "North"
    # And no lifecycle entry was added for vehicle "WW-TEST-9204"
    # (also with an unresolved RELOCATION ticket, see README finding F-05)

  # ---------------------------------------------------------------------------------------------------------------------------
  # AC5 — Every change of state or active flag is recorded with its time and who made it
  # ---------------------------------------------------------------------------------------------------------------------------

  @TEST_pending @AC5 @needs_WW-13
  Scenario: Each operator change adds exactly one entry with time, actor, cause, before/after values and version
    Given a registered vehicle with identifier "WW-TEST-9210", type "ELECTRIC_BIKE" and attributes "model=Test-E1"
    And "WW-TEST-9210" is allocated to "Hospital da Ria"
    When I activate vehicle "WW-TEST-9210" with its current version at "2026-12-14T09:00:00Z"
    And I deactivate vehicle "WW-TEST-9210" with its current version at "2026-12-14T09:05:00Z"
    And I retire vehicle "WW-TEST-9210" with its current version at "2026-12-14T09:10:00Z"
    Then the lifecycle history of vehicle "WW-TEST-9210", ordered by vehicle version, is:
      | cause      | from state | to state  | from active | to active | changed at           | actor kind | actor subject          | organization    |
      | REGISTER   |            | AVAILABLE |             | false     | (registration time)  | USER       | (fleet manager)        |                 |
      | ALLOCATED  | AVAILABLE  | AVAILABLE | false       | false     | (allocation time)    | USER       | (fleet manager)        | Hospital da Ria |
      | ACTIVATE   | AVAILABLE  | AVAILABLE | false       | true      | 2026-12-14T09:00:00Z | USER       | (fleet manager)        | Hospital da Ria |
      | DEACTIVATE | AVAILABLE  | AVAILABLE | true        | false     | 2026-12-14T09:05:00Z | USER       | (fleet manager)        | Hospital da Ria |
      | RETIRE     | AVAILABLE  | RETIRED   | false       | false     | 2026-12-14T09:10:00Z | USER       | (fleet manager)        | Hospital da Ria |
    And the vehicle versions of these entries are strictly increasing and the last equals the vehicle's version

  @TEST_pending @AC5
  Scenario: A system-driven state change is recorded with the SYSTEM actor and no fake user
    Given an allocated vehicle "WW-TEST-9211" of "Hospital da Ria" in state "AVAILABLE" and active
    When vehicle "WW-TEST-9211" reports a blocking fault code "E30"
    Then the vehicle "WW-TEST-9211" has state "MAINTENANCE"
    And the last lifecycle entry of vehicle "WW-TEST-9211" is cause "BLOCKING_FAULT" from "AVAILABLE"/active to "MAINTENANCE"/active by actor kind "SYSTEM" with no actor subject

  @TEST_pending @AC5 @Q10
  Scenario: Refusals and no-ops add no entry, so entries equal effective changes (SC-003)
    Given an allocated vehicle "WW-TEST-9212" of "Hospital da Ria" in state "AVAILABLE" and inactive
    When I activate vehicle "WW-TEST-9212" with its current version
    And I activate vehicle "WW-TEST-9212" with its current version
    And I activate vehicle "WW-TEST-9212" with a stale version
    And I deactivate vehicle "WW-TEST-9212" with its current version
    And I deactivate vehicle "WW-TEST-9212" with its current version
    Then the lifecycle history of vehicle "WW-TEST-9212" has exactly 2 entries besides its initial and allocation entries

  @TEST_pending @AC5 @C3
  Scenario: The history query uses half-open periods and returns the last entry before a period
    Given an allocated vehicle "WW-TEST-9213" of "Hospital da Ria" registered at "2026-12-01T08:00:00Z"
    And vehicle "WW-TEST-9213" was activated at "2026-12-10T00:00:00Z"
    And vehicle "WW-TEST-9213" was deactivated at "2026-12-11T00:00:00Z"
    When WW-90 asks for changes between "2026-12-10T00:00:00Z" and "2026-12-11T00:00:00Z"
    Then the result for vehicle "WW-TEST-9213" contains only the ACTIVATE entry
    When WW-90 asks for the latest entry before "2026-12-10T00:00:00Z"
    Then the result for vehicle "WW-TEST-9213" is its ALLOCATED entry

  @TEST_pending @AC5 @FR-011
  Scenario: History entries are append-only for the application
    Given an allocated vehicle "WW-TEST-9214" of "Hospital da Ria" in state "AVAILABLE" and inactive
    And I have activated vehicle "WW-TEST-9214"
    When the application database user tries to update and to delete the lifecycle entries of vehicle "WW-TEST-9214"
    Then both statements are refused by the database
    And the lifecycle history of vehicle "WW-TEST-9214" is unchanged

  # ---------------------------------------------------------------------------------------------------------------------------
  # AC6 — Only operators change the lifecycle; never across organizations
  # ---------------------------------------------------------------------------------------------------------------------------

  @TEST_pending @AC6 @AC6a @XD-15
  Scenario Outline: Any role other than fleet manager is refused with 403 and nothing changes
    Given an allocated vehicle "WW-TEST-9220" of "Hospital da Ria" in state "AVAILABLE" and inactive
    And a retired vehicle "WW-TEST-9221" of "Hospital da Ria"
    And I am signed in as <role> of "Hospital da Ria"
    When I <operation> vehicle "<vehicle>" with its current version
    Then the response status is 403
    And the vehicle "<vehicle>" is unchanged
    And no lifecycle entry was added for vehicle "<vehicle>"

    Examples:
      | role                  | operation                         | vehicle      |
      | a client manager      | activate                          | WW-TEST-9220 |
      | an employee           | activate                          | WW-TEST-9220 |
      | technician            | deactivate                        | WW-TEST-9220 |
      | an admin              | retire                            | WW-TEST-9220 |
      | a client manager      | confirm the physical removal of   | WW-TEST-9221 |
      | technician            | confirm the physical removal of   | WW-TEST-9221 |
      | an admin              | confirm the physical removal of   | WW-TEST-9221 |

  @TEST_pending @AC6 @AC6a
  Scenario: Without a session or token the lifecycle routes answer 401
    Given an allocated vehicle "WW-TEST-9222" of "Hospital da Ria" in state "AVAILABLE" and inactive
    And I am not signed in
    When I activate vehicle "WW-TEST-9222" with its current version
    Then the response status is 401
    And the vehicle "WW-TEST-9222" is inactive

  @TEST_pending @AC6 @AC6b @XD-14 @XD-16
  Scenario: A user of organization A cannot reach organization B's vehicle or its history
    Given an allocated vehicle "WW-TEST-9223" of "Org-B Test Clinic" with 3 lifecycle entries
    And an allocated vehicle "WW-TEST-9224" of "Hospital da Ria" with 2 lifecycle entries
    And I am signed in as a client manager of "Hospital da Ria"
    When I read vehicle "WW-TEST-9223" through an organization-scoped read
    Then the response status is 404
    And the error code is "VEHICLE_NOT_FOUND"
    And the response body equals the one for an unknown vehicle id
    When I activate vehicle "WW-TEST-9223" with its current version
    Then the response status is 403
    And the lifecycle history read in the scope of "Hospital da Ria" contains 2 entries, none of vehicle "WW-TEST-9223"

  @TEST_pending @AC6 @AC6b @BR17 @needs_WW-30
  Scenario: A reassignment never picks a vehicle of another organization
    Given hub "North" of "Hospital da Ria" and hub "North" of "Org-B Test Clinic"
    And an active vehicle "WW-TEST-9225" of type "CARGO_BIKE" at hub "North" of "Hospital da Ria"
    And an active vehicle "WW-TEST-9226" of type "CARGO_BIKE" at hub "North" of "Org-B Test Clinic" with no bookings
    And a confirmed booking "BK-9225" of employee "emp-logistics-1" on vehicle "WW-TEST-9225" from "2026-12-15T10:00:00Z" to "2026-12-15T11:00:00Z"
    When I deactivate vehicle "WW-TEST-9225" with its current version
    And the reassignment for vehicle "WW-TEST-9225" has finished
    Then booking "BK-9225" is not on vehicle "WW-TEST-9226"
    And no booking of "Hospital da Ria" exists on any vehicle of "Org-B Test Clinic"

  @TEST_pending @AC6 @AC6b
  Scenario: A fleet manager is cross-organization by design
    Given an allocated vehicle "WW-TEST-9227" of "Org-B Test Clinic" in state "AVAILABLE" and inactive
    And I am signed in as a fleet manager
    When I activate vehicle "WW-TEST-9227" with its current version
    Then the response status is 200
    And the last lifecycle entry of vehicle "WW-TEST-9227" has organization "Org-B Test Clinic"
