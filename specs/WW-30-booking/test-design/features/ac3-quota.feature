# QA design approval reported by the PO. Designed only; not executed or imported to Xray.
@REQ_WW-30
Feature: A department at its quota is refused and nothing changes; back-to-back is not simultaneous (AC3, WW-110)

  # Independent test design, 2026-12-13. Status: design approval reported by the PO; NOT executed or imported to Xray.
  # Derived from: Jira WW-30 AC3, WW-110; Product Spec BR2 (Table 3.3: "N accepted, N+1 QUOTA_EXCEEDED; lowered quota keeps existing
  # bookings and blocks new ones; adjacent intervals are not simultaneous"), BR22 (the buffer does not count for quota), BR19, S2.
  # Quota is a SIMULTANEOUS limit: the oracle is the peak number of the department's active bookings at any instant of the requested
  # interval (half-open [start, end)), plus the request itself. Active = confirmed or started. Cancelled and released do not count.
  #
  # FIXTURE NOTE (finding F-14): in WW-110 the data "quota 2, two bookings 10:00-11:00, then book 11:00-12:00 -> CONFIRMED" only works
  # when a THIRD vehicle exists: the two vehicles of the earlier bookings are blocked until 11:10 by the buffer. Every scenario below
  # states its vehicles explicitly. With only two vehicles the 11:00 request is a vehicle refusal, not a quota refusal (SCN_AC3_03).

  Background:
    Given the clock is fixed at "2026-12-14T09:00:00Z"
    And organization "Hospital da Ria" has the rules maximum duration 120, turnaround buffer 10, minimum battery 20 and booking horizon 30 days
    And department "Rehabilitation" of "Hospital da Ria" has a quota of 2
    And department "Pediatrics" of "Hospital da Ria" has a quota of 2
    And employee "marta" and employee "joao" belong to department "Rehabilitation"
    And employee "ana" belongs to department "Pediatrics"
    And hub "Outpatient Clinic" and hub "Main Building" belong to "Hospital da Ria"
    And an active vehicle "WW-TEST-3201" of type "ELECTRIC_BIKE" allocated to "Hospital da Ria" is "AVAILABLE" at hub "Outpatient Clinic" with battery 80
    And an active vehicle "WW-TEST-3202" of type "ELECTRIC_BIKE" allocated to "Hospital da Ria" is "AVAILABLE" at hub "Outpatient Clinic" with battery 80
    And an active vehicle "WW-TEST-3203" of type "ELECTRIC_BIKE" allocated to "Hospital da Ria" is "AVAILABLE" at hub "Outpatient Clinic" with battery 80
    And an active vehicle "WW-TEST-3204" of type "ELECTRIC_BIKE" allocated to "Hospital da Ria" is "AVAILABLE" at hub "Outpatient Clinic" with battery 80
    And I am signed in as employee "marta"

  @TEST_WW-110 @AC3 @SCN_AC3_01 @critical
  Scenario: A department at quota is refused with QUOTA_EXCEEDED and nothing changes
    Given a confirmed booking of "joao" of department "Rehabilitation" on vehicle "WW-TEST-3201" from "2026-12-15T10:00:00Z" to "2026-12-15T11:00:00Z"
    And a confirmed booking of "joao" of department "Rehabilitation" on vehicle "WW-TEST-3202" from "2026-12-15T10:00:00Z" to "2026-12-15T11:00:00Z"
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T10:30:00Z" for 60 minutes
    Then the booking is refused with code "QUOTA_EXCEEDED"
    And the committed state is identical to the state before the request
    And the quota usage of department "Rehabilitation" at "2026-12-15T10:30:00Z" is 2
    And the committed bookings of department "Rehabilitation" number 2
    # Vehicles WW-TEST-3203 and 3204 are free: the refusal can only be the quota.

  @TEST_WW-110 @AC3 @SCN_AC3_02 @critical
  Scenario: Back-to-back bookings do not count as overlapping for the quota
    Given a confirmed booking of "joao" of department "Rehabilitation" on vehicle "WW-TEST-3201" from "2026-12-15T10:00:00Z" to "2026-12-15T11:00:00Z"
    And a confirmed booking of "joao" of department "Rehabilitation" on vehicle "WW-TEST-3202" from "2026-12-15T10:00:00Z" to "2026-12-15T11:00:00Z"
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T11:00:00Z" for 60 minutes
    Then the response status is 201
    And the booking is on one of the vehicles "WW-TEST-3203, WW-TEST-3204"
    And the quota usage of department "Rehabilitation" at "2026-12-15T10:59:59Z" is 2
    And the quota usage of department "Rehabilitation" at "2026-12-15T11:00:00Z" is 1

  @TEST_WW-110 @AC3 @SCN_AC3_03 @critical
  Scenario Outline: With only the two earlier vehicles the 11:00 request is a vehicle refusal, never a quota refusal
    # Isolates quota (which ends at 11:00) from the turnaround buffer (which keeps the vehicles until 11:10). Needs both rules to hold.
    Given the vehicles "WW-TEST-3203" and "WW-TEST-3204" are deactivated
    And a confirmed booking of "joao" of department "Rehabilitation" on vehicle "WW-TEST-3201" from "2026-12-15T10:00:00Z" to "2026-12-15T11:00:00Z"
    And a confirmed booking of "joao" of department "Rehabilitation" on vehicle "WW-TEST-3202" from "2026-12-15T10:00:00Z" to "2026-12-15T11:00:00Z"
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "<start>" for 30 minutes
    Then <outcome>

    # OVERLAP vs VEHICLE_UNAVAILABLE is RQ-01: the oracle asserts "a vehicle refusal", not QUOTA_EXCEEDED.
    Examples:
      | start                | outcome                                                        |
      | 2026-12-15T11:00:00Z | the booking is refused with a vehicle code and not with "QUOTA_EXCEEDED" |
      | 2026-12-15T11:09:00Z | the booking is refused with a vehicle code and not with "QUOTA_EXCEEDED" |
      | 2026-12-15T11:10:00Z | the response status is 201                                      |

  @TEST_WW-110 @AC3 @SCN_AC3_04 @critical
  Scenario Outline: N bookings are accepted and booking N+1 is refused, for several quotas
    Given department "Rehabilitation" of "Hospital da Ria" has a quota of <quota>
    And department "Rehabilitation" holds <held> confirmed bookings from "2026-12-15T10:00:00Z" to "2026-12-15T11:00:00Z" on distinct vehicles
    And the organization has at least 6 active vehicles of type "ELECTRIC_BIKE" at hub "Outpatient Clinic"
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T10:00:00Z" for 60 minutes
    Then <outcome>

    Examples:
      | quota | held | outcome                                                  |
      | 1     | 0    | the response status is 201                               |
      | 1     | 1    | the booking is refused with code "QUOTA_EXCEEDED"        |
      | 2     | 1    | the response status is 201                               |
      | 2     | 2    | the booking is refused with code "QUOTA_EXCEEDED"        |
      | 5     | 4    | the response status is 201                               |
      | 5     | 5    | the booking is refused with code "QUOTA_EXCEEDED"        |

  @TEST_WW-110 @AC3 @SCN_AC3_05 @critical
  Scenario: Quota counts simultaneous bookings, not overlapping ones: peak 2 with quota 2 is accepted
    Given a confirmed booking of "joao" of department "Rehabilitation" on vehicle "WW-TEST-3201" from "2026-12-15T09:00:00Z" to "2026-12-15T10:00:00Z"
    And a confirmed booking of "joao" of department "Rehabilitation" on vehicle "WW-TEST-3202" from "2026-12-15T10:00:00Z" to "2026-12-15T11:00:00Z"
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T09:30:00Z" for 60 minutes
    Then the response status is 201
    # The request overlaps both existing bookings but never more than one of them at the same instant: peak 2 <= quota 2.

  @TEST_WW-110 @AC3 @SCN_AC3_06 @critical
  Scenario Outline: The peak over the requested interval decides, at the exact edges of the existing bookings
    Given a confirmed booking of "joao" of department "Rehabilitation" on vehicle "WW-TEST-3201" from "2026-12-15T09:00:00Z" to "2026-12-15T10:30:00Z"
    And a confirmed booking of "joao" of department "Rehabilitation" on vehicle "WW-TEST-3202" from "2026-12-15T10:00:00Z" to "2026-12-15T11:00:00Z"
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "<start>" for <minutes> minutes
    Then <outcome>

    # Existing: A 09:00-10:30 and B 10:00-11:00 are both active 10:00-10:30 (that is the peak 2 = quota).
    # A request touching 10:00-10:30 at any instant would make 3; a request wholly before 10:00 or from 10:30 does not.
    Examples:
      | start                | minutes | outcome                                           |
      | 2026-12-15T08:00:00Z | 60      | the response status is 201                        |
      | 2026-12-15T08:00:00Z | 120     | the response status is 201                        |
      | 2026-12-15T08:01:00Z | 120     | the booking is refused with code "QUOTA_EXCEEDED" |
      | 2026-12-15T09:00:00Z | 60      | the response status is 201                        |
      | 2026-12-15T09:00:00Z | 61      | the booking is refused with code "QUOTA_EXCEEDED" |
      | 2026-12-15T10:15:00Z | 15      | the booking is refused with code "QUOTA_EXCEEDED" |
      | 2026-12-15T10:29:00Z | 1       | the booking is refused with code "QUOTA_EXCEEDED" |
      | 2026-12-15T10:30:00Z | 30      | the response status is 201                        |
      | 2026-12-15T11:00:00Z | 60      | the response status is 201                        |

  @TEST_WW-110 @AC3 @SCN_AC3_07 @critical
  Scenario: The turnaround buffer does not consume quota
    Given department "Rehabilitation" of "Hospital da Ria" has a quota of 1
    And a confirmed booking of "joao" of department "Rehabilitation" on vehicle "WW-TEST-3201" from "2026-12-15T09:00:00Z" to "2026-12-15T10:00:00Z"
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T10:00:00Z" for 60 minutes
    Then the response status is 201
    And the booking is not on vehicle "WW-TEST-3201"
    # 10:00-10:10 is inside the buffer of vehicle 3201: a vehicle matter, not a quota matter.

  @TEST_WW-110 @AC3 @SCN_AC3_08 @critical
  Scenario: Lowering the quota keeps existing bookings and blocks new ones
    Given department "Rehabilitation" of "Hospital da Ria" has a quota of 3
    And a confirmed booking of "joao" of department "Rehabilitation" on vehicle "WW-TEST-3201" from "2026-12-15T10:00:00Z" to "2026-12-15T11:00:00Z"
    And a confirmed booking of "joao" of department "Rehabilitation" on vehicle "WW-TEST-3202" from "2026-12-15T10:00:00Z" to "2026-12-15T11:00:00Z"
    And a confirmed booking of "joao" of department "Rehabilitation" on vehicle "WW-TEST-3203" from "2026-12-15T10:00:00Z" to "2026-12-15T11:00:00Z"
    When the quota of department "Rehabilitation" is lowered to 1
    Then the department still holds exactly the 3 confirmed bookings, unchanged
    And the quota usage of department "Rehabilitation" at "2026-12-15T10:30:00Z" is 3
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T10:30:00Z" for 30 minutes
    Then the booking is refused with code "QUOTA_EXCEEDED"
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T11:00:00Z" for 30 minutes
    Then the response status is 201
    # The quota limits simultaneous bookings, so a later non-overlapping request is valid even though the total is above the quota.

  @TEST_WW-110 @AC3 @SCN_AC3_09
  Scenario: Raising the quota admits a request that was refused
    Given department "Rehabilitation" holds 2 confirmed bookings from "2026-12-15T10:00:00Z" to "2026-12-15T11:00:00Z" on distinct vehicles
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T10:00:00Z" for 60 minutes
    Then the booking is refused with code "QUOTA_EXCEEDED"
    When the quota of department "Rehabilitation" is raised to 3
    And I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T10:00:00Z" for 60 minutes
    Then the response status is 201

  @TEST_WW-110 @AC3 @SCN_AC3_10
  Scenario: A department at quota does not block another department of the same organization
    Given department "Rehabilitation" holds 2 confirmed bookings from "2026-12-15T10:00:00Z" to "2026-12-15T11:00:00Z" on distinct vehicles
    And I am signed in as employee "ana"
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T10:00:00Z" for 60 minutes
    Then the response status is 201
    And the booking belongs to department "Pediatrics"

  @TEST_WW-110 @AC3 @SCN_AC3_11
  Scenario: The quota is not scoped to a hub or a vehicle type
    Given an active vehicle "WW-TEST-3205" of type "CARGO_BIKE" allocated to "Hospital da Ria" is "AVAILABLE" at hub "Main Building" with battery 80
    And a confirmed booking of "joao" of department "Rehabilitation" on vehicle "WW-TEST-3205" from "2026-12-15T10:00:00Z" to "2026-12-15T11:00:00Z"
    And a confirmed booking of "joao" of department "Rehabilitation" on vehicle "WW-TEST-3201" from "2026-12-15T10:00:00Z" to "2026-12-15T11:00:00Z"
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T10:30:00Z" for 30 minutes
    Then the booking is refused with code "QUOTA_EXCEEDED"

  @TEST_WW-110 @AC3 @SCN_AC3_12 @needs_fixture
  Scenario Outline: Only confirmed and started bookings count; cancelled and released ones do not
    Given a booking of "joao" of department "Rehabilitation" with status "<status>" on vehicle "WW-TEST-3201" from "2026-12-15T10:00:00Z" to "2026-12-15T11:00:00Z"
    And a booking of "joao" of department "Rehabilitation" with status "CONFIRMED" on vehicle "WW-TEST-3202" from "2026-12-15T10:00:00Z" to "2026-12-15T11:00:00Z"
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T10:00:00Z" for 60 minutes
    Then <outcome>

    # Product Spec lifecycle: "No-show releases vehicle and quota"; cancellation frees the slot; an in-progress booking holds it.
    # COMPLETED (trip already ended) is not listed here because its effect after an early return is XD-22, pending PO.
    Examples:
      | status    | outcome                                           |
      | CONFIRMED | the booking is refused with code "QUOTA_EXCEEDED" |
      | STARTED   | the booking is refused with code "QUOTA_EXCEEDED" |
      | CANCELLED | the response status is 201                        |
      | RELEASED  | the response status is 201                        |

  @TEST_WW-110 @AC3 @SCN_AC3_13 @needs_fixture @pending_po
  Scenario: A trip that ended early frees its quota only if the PO decides so (XD-22)
    # Official: "A quota is a simultaneous reservation limit". After an early return the planned interval is in the future but the trip
    # is over. ALT-1 (proposal XD-22): quota usage ends at the actual end, so the request below is accepted.
    # ALT-2: the planned interval keeps counting until its planned end, so the request is refused with QUOTA_EXCEEDED.
    Given a booking of "joao" of department "Rehabilitation" planned "2026-12-14T09:00:00Z" to "2026-12-14T11:00:00Z", ended early at "2026-12-14T09:30:00Z"
    And a booking of "joao" of department "Rehabilitation" with status "CONFIRMED" on vehicle "WW-TEST-3202" from "2026-12-14T10:00:00Z" to "2026-12-14T11:00:00Z"
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-14T10:00:00Z" for 30 minutes
    Then the response status is 201

  @TEST_WW-110 @AC3 @SCN_AC3_14 @critical
  Scenario: The department is the one at acceptance: a move between departments keeps old bookings on the old department (BR19)
    Given department "Rehabilitation" holds 2 confirmed bookings from "2026-12-15T10:00:00Z" to "2026-12-15T11:00:00Z" on distinct vehicles, one of them by "marta"
    When employee "marta" is moved to department "Pediatrics"
    Then the quota usage of department "Rehabilitation" at "2026-12-15T10:30:00Z" is 2
    And the quota usage of department "Pediatrics" at "2026-12-15T10:30:00Z" is 0
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T10:30:00Z" for 30 minutes
    Then the response status is 201
    And the booking belongs to department "Pediatrics"

  @TEST_WW-110 @AC3 @SCN_AC3_15
  Scenario: A department with quota 0 can never book
    Given department "Rehabilitation" of "Hospital da Ria" has a quota of 0
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T10:00:00Z" for 30 minutes
    Then the booking is refused with code "QUOTA_EXCEEDED"
    And the committed state is identical to the state before the request

  @TEST_WW-110 @AC3 @SCN_AC3_16 @pending_po
  Scenario: A quota refusal for an immediate booking behaves like any other quota refusal
    # BR8: immediate use is a booking that starts now; no special quota path.
    Given the latest battery reading of vehicle "WW-TEST-3203" was observed at "2026-12-14T08:59:00Z"
    And department "Rehabilitation" holds 2 confirmed bookings from "2026-12-14T08:00:00Z" to "2026-12-14T10:00:00Z" on distinct vehicles
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting now for 30 minutes
    Then the booking is refused with code "QUOTA_EXCEEDED"
    # pending_po only because "which department rows count at the exact start instant" repeats SCN_AC3_06; no new decision is needed.

  @TEST_WW-110 @AC3 @SCN_AC3_17 @contract_proposal
  Scenario: A quota refusal is a 409 problem document
    # Contract proposal rest-bookings.md; XD-14 (all developers) says 409 for state-dependent refusals. MAX_DURATION is in AC2.
    Given department "Rehabilitation" holds 2 confirmed bookings from "2026-12-15T10:00:00Z" to "2026-12-15T11:00:00Z" on distinct vehicles
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T10:30:00Z" for 30 minutes
    Then the response status is 409
    And the error code is "QUOTA_EXCEEDED"
    And the response content type is "application/problem+json"
