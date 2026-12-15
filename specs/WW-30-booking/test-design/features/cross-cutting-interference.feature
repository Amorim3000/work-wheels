# QA design approval reported by the PO. Designed only; not executed or imported to Xray.
@REQ_WW-30
Feature: Booking creation next to other operations: rollback, maintenance, quota changes, withdrawal and relocation (cross-cutting)

  # Independent test design, 2026-12-13. Status: design approval reported by the PO; NOT executed or imported to Xray.
  # These scenarios are NOT Jira acceptance criteria. They test invariants of AC3, AC5 and BR1/BR2 when booking creation meets other
  # operations. They need other stories to exist (WW-23 quota changes, WW-28/32/116 maintenance tickets, WW-91 deactivation, WW-33
  # relocation). Where the other story's behaviour is not official, the scenario is @pending_po or @pending_afonso.
  # Tags: @TEST_TBD-new-WW-30-1 = a new Xray Test that does not exist; WW-112/WW-45 do not cover it.
  # Sources: Product Spec S4 (a blocking fault puts the vehicle into maintenance and "reassigns future bookings to equivalent vehicles"),
  # BR1, BR2, BR20, D-04/D-17 (recorded in PR #80), ADR 0003 ("booking and relocation both lock the vehicle row"; "relocation must not
  # interleave with a booking on the same vehicle"), contracts/booking-ports.md and booking-reassignment.md (proposed).
  # Race harness: concurrency-and-isolation.md. A "race" scenario is run in BOTH forced orders and then 100 free races.

  Background:
    Given the clock is fixed at "2026-12-14T09:00:00Z"
    And organization "Hospital da Ria" has the rules maximum duration 120, turnaround buffer 10, minimum battery 20 and booking horizon 30 days
    And department "Rehabilitation" of "Hospital da Ria" has a quota of 3 with employees "marta" and "joao"
    And hub "Outpatient Clinic" belongs to "Hospital da Ria"
    And I am signed in as employee "marta"

  # --- Rollback consistency ("nothing changes") -----------------------------------------------------------------------------

  @TEST_TBD-new-split-of-WW-45-2 @XC @SCN_XC_01 @critical
  Scenario Outline: Every refusal leaves the committed data exactly as it was
    Given a fixture with vehicles, bookings, a quota usage and a vehicle history, snapshotted in full before the request
    When I send a request that is refused because of <cause>
    Then the full snapshot taken afterwards is identical: booking rows, vehicle rows (state, hub, version, last-change time), history rows, event or outbox rows, quota usage
    And no sequence-driven value such as a booking number is observable as a gap in my bookings

    Examples:
      | cause                         |
      | the quota                     |
      | a time-blocked vehicle        |
      | no eligible vehicle           |
      | a duration above the maximum  |
      | a start beyond the horizon    |
      | a hub of another organization |
      | a deactivated account         |

  @TEST_TBD-new-split-of-WW-45-2 @XC @SCN_XC_02 @critical @pending_afonso
  Scenario: A failure after the department was counted and before the booking is stored leaves nothing behind
    # Failure injection (needs a seam in the test configuration): throw after the quota decision and before commit, then
    # kill the database connection after the insert and before commit.
    Given a fixture with one vehicle and a department below quota, snapshotted in full
    When the request fails with an injected exception after the decision and before the commit
    Then the response is a 5xx problem document without internals
    And the full snapshot is identical to the one taken before
    When the database connection is terminated after the insert and before the commit
    Then the full snapshot is identical to the one taken before
    When I repeat the request without any injected failure
    Then the response status is 201 and the committed bookings number exactly 1

  @TEST_TBD-new-split-of-WW-45-2 @XC @SCN_XC_03 @critical @pending_afonso
  Scenario: The application is killed after the commit and before the response: the booking exists and the retry does not hide it
    Given one vehicle and a department below quota
    When the application process is stopped right after the booking was committed and before the response was sent
    And the application is restarted
    Then my bookings contain exactly 1 booking for that request
    When I repeat the same request without an Idempotency-Key
    Then the booking is refused with a vehicle code (the first booking holds the only vehicle)
    And my bookings still contain exactly 1 booking
    # With an Idempotency-Key (proposal RQ-08) the repeat returns the first booking (200) instead of a refusal: see SCN_AC1_18.

  # --- Booking creation and maintenance ticket opening on the same vehicle ----------------------------------------------------

  @TEST_TBD-new-WW-30-1 @XC @SCN_XC_04 @concurrency @critical @pending_po
  Scenario Outline: A blocking ticket and a booking on the same only vehicle race: either the booking is refused or it is moved, never left silently on a broken vehicle
    Given an active vehicle "WW-TEST-3801" of type "ELECTRIC_BIKE" allocated to "Hospital da Ria" is "AVAILABLE" at hub "Outpatient Clinic" with battery 80
    And <spare>
    When employee "marta" books type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T10:00:00Z" for 60 minutes and, in the order "<order>", a blocking maintenance ticket is opened on vehicle "WW-TEST-3801"
    And the recovery of withdrawn vehicles has run once
    Then <outcome>
    And the committed-state checks CS1, CS2 and CS3 of ac5-concurrency.feature hold

    # Product Spec S4: the blocking fault puts the vehicle into maintenance and reassigns FUTURE bookings to equivalent vehicles (BR6, BR20).
    # With no equivalent vehicle the behaviour is not official (XD-11, pending PO, RQ-05): not asserted beyond "visible to the user".
    Examples:
      | order           | spare                                                                                                                                         | outcome                                                                                                                                         |
      | booking first   | an active vehicle "WW-TEST-3802" of type "ELECTRIC_BIKE" allocated to "Hospital da Ria" is "AVAILABLE" at hub "Outpatient Clinic" with battery 70 | the booking is CONFIRMED on vehicle "WW-TEST-3802", same id, same interval, same owner, same department                                          |
      | ticket first    | an active vehicle "WW-TEST-3802" of type "ELECTRIC_BIKE" allocated to "Hospital da Ria" is "AVAILABLE" at hub "Outpatient Clinic" with battery 70 | the booking is CONFIRMED on vehicle "WW-TEST-3802" (the broken vehicle was never chosen)                                                         |
      | booking first   | no other vehicle exists                                                                                                                       | the booking stays CONFIRMED on "WW-TEST-3801" and my bookings show that its vehicle is unusable (wording pending RQ-05)                          |
      | ticket first    | no other vehicle exists                                                                                                                       | the booking is refused with code "VEHICLE_UNAVAILABLE" and nothing is stored                                                                     |
      | free race       | an active vehicle "WW-TEST-3802" of type "ELECTRIC_BIKE" allocated to "Hospital da Ria" is "AVAILABLE" at hub "Outpatient Clinic" with battery 70 | after the race and one recovery run: no CONFIRMED future booking is on a vehicle in MAINTENANCE; the booking exists once                        |

  @TEST_TBD-new-WW-30-1 @XC @SCN_XC_05 @concurrency @critical @pending_po
  Scenario: Deactivation of the vehicle and a booking on it race (WW-91): same invariant as the maintenance race
    Given an active vehicle "WW-TEST-3803" of type "ELECTRIC_BIKE" allocated to "Hospital da Ria" is "AVAILABLE" at hub "Outpatient Clinic" with battery 80
    And an active vehicle "WW-TEST-3804" of type "ELECTRIC_BIKE" allocated to "Hospital da Ria" is "AVAILABLE" at hub "Outpatient Clinic" with battery 70
    When a booking by "marta" for "2026-12-15T10:00:00Z" 60 minutes and the deactivation of vehicle "WW-TEST-3803" race in both orders and 100 free races, each followed by one recovery run
    Then in every case the booking is CONFIRMED on an active vehicle, or refused with a vehicle code, and is never on an inactive vehicle after the recovery run
    And in no case is the booking duplicated or lost
    And in no case does the quota usage of "Rehabilitation" change because of the move of a booking

  @TEST_TBD-new-WW-30-1 @XC @SCN_XC_06 @concurrency @critical
  Scenario Outline: A quota change and a booking race: the outcome equals one of the serial orders (linearizability on three operations)
    Given department "Rehabilitation" has a quota of <quota before> and holds <held> confirmed bookings from "2026-12-15T10:00:00Z" to "2026-12-15T11:00:00Z" on distinct vehicles
    And 4 further active vehicles are available at hub "Outpatient Clinic"
    When "marta" books "2026-12-15T10:00:00Z" 60 minutes and, at the same instant, the quota of "Rehabilitation" is set to <quota after>
    Then the pair (booking result, final bookings, final quota) equals one of the two serial results of the reference model:
      | serial order        | booking result | final active bookings in the slot | final quota |
      | booking then change | <result 1>     | <count 1>                         | <quota after> |
      | change then booking | <result 2>     | <count 2>                         | <quota after> |
    And in no case is the booking accepted AFTER a quota refusal was already visible to a later request
    And existing bookings are never cancelled by a lowering

    Examples:
      | quota before | held | quota after | result 1 | count 1 | result 2          | count 2 |
      | 3            | 2    | 2           | 201      | 3       | QUOTA_EXCEEDED    | 2       |
      | 3            | 2    | 1           | 201      | 3       | QUOTA_EXCEEDED    | 2       |
      | 2            | 2    | 3           | QUOTA_EXCEEDED | 2 | 201               | 3       |
      | 3            | 1    | 2           | 201      | 2       | 201               | 2       |

  @TEST_TBD-new-WW-30-1 @XC @SCN_XC_07 @concurrency @critical
  Scenario: Many bookings race with a lowering of the quota: no booking is accepted that no serial order could accept
    Given department "Rehabilitation" has a quota of 100 and holds 10 bookings in the slot, with 200 free vehicles
    When 150 employees book the slot at the same instant and, during the race, the quota is lowered 5 times down to 20
    Then the number of accepted new bookings is between 0 and 90
    And at the end, bookings accepted after the quota reached its final value are 0 if the final active count was already at or above 20
    And the committed-state checks CS1 and CS3 hold
    # CS2 is not asserted as "<= final quota": a lowering keeps existing bookings (BR2). The invariant is per acceptance, see
    # concurrency-and-isolation.md section "Quota-change oracle": every accepted booking satisfied peak + 1 <= the quota value that was in
    # force at its decision, checked with commit timestamps.

  @TEST_TBD-new-WW-30-1 @XC @SCN_XC_08 @concurrency @critical @pending_po
  Scenario: A relocation start and a booking on the same vehicle race (ADR 0003): exactly one of the two wins
    # ADR 0003: relocation must not interleave with a booking on the same vehicle. WW-33 Q2 (pending PO): a not-ended booking refuses the
    # relocation start with VEHICLE_HAS_BOOKINGS. ALT: far-future bookings do not block (then only the "near" booking is asserted).
    Given exactly one active vehicle "WW-TEST-3805" of type "ELECTRIC_BIKE" allocated to "Hospital da Ria" is "AVAILABLE" at hub "Outpatient Clinic" with battery 80
    And a relocation of that vehicle to hub "Main Building" is assigned to a technician and ready to start
    When the booking by "marta" for tomorrow 10:00 for 60 minutes and the start of the relocation race in both orders and 100 free races
    Then in every case exactly one of these holds: (booking 201 and relocation start refused) or (booking refused and relocation started)
    And in no case does a CONFIRMED booking exist on a vehicle that is in transit
    And in no case do both succeed

  @TEST_TBD-new-WW-30-1 @XC @SCN_XC_09 @concurrency @critical @pending_po
  Scenario: Account deactivation and a booking by that person race: no confirmed future booking of a deactivated account remains
    # D-10 and XD-15b are recorded or proposed, not merged: ALT = the PO keeps the booking until the end for an open window.
    Given a vehicle available at hub "Outpatient Clinic" and employee "marta"
    When the account of "marta" is deactivated and "marta" books for tomorrow 10:00 for 60 minutes, in both orders and 100 free races
    Then afterwards "marta" has no CONFIRMED booking without a started trip
    And the booking either was never created (403 ACCESS_DENIED on role gate or 409 ACCOUNT_DEACTIVATED in race) or was cancelled by the deactivation
    And the vehicle and the quota are free for other people

  @TEST_TBD-new-WW-30-1 @XC @SCN_XC_10 @critical
  Scenario: A booking never changes a vehicle's operational state or its history
    Given an active vehicle "WW-TEST-3806" of type "ELECTRIC_BIKE" allocated to "Hospital da Ria" is "AVAILABLE" at hub "Outpatient Clinic" with battery 80 and a recorded history
    When "marta" books it for tomorrow 10:00 and the booking is later removed by a fixture
    Then the vehicle rows, state, hub, version and history are identical to those before the booking
    # Product Spec: a future booking only becomes Reserved when its window opens (WW-87).

  # --- Time-zone and instant handling that crosses features (WW-45 scenario 6) -------------------------------------------------

  @TEST_TBD-new-split-of-WW-45-3 @XC @SCN_XC_11 @critical
  Scenario Outline: The same instant written in any offset gives the same stored instant and the same answer
    Given an active vehicle "WW-TEST-3807" of type "ELECTRIC_BIKE" allocated to "Hospital da Ria" is "AVAILABLE" at hub "Outpatient Clinic" with battery 80
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "<start>" for 90 minutes
    Then the response status is 201
    And the stored start is "2026-12-15T13:00:00Z" and the stored end is "2026-12-15T14:30:00Z"
    And the response shows start "2026-12-15T13:00:00Z" and end "2026-12-15T14:30:00Z"

    Examples:
      | start                      |
      | 2026-12-15T13:00:00Z       |
      | 2026-12-15T13:00:00+00:00  |
      | 2026-12-15T14:00:00+01:00  |
      | 2026-12-15T08:00:00-05:00  |
      | 2026-12-15T18:30:00+05:30  |
      | 2026-12-15T09:30:00-03:30  |
      | 2026-12-15T18:45:00+05:45  |
      | 2026-12-16T03:00:00+14:00  |
      | 2026-12-15T01:00:00-12:00  |

  @TEST_TBD-new-split-of-WW-45-3 @XC @SCN_XC_12 @critical
  Scenario: An instant stored with microsecond precision is compared exactly at the boundaries
    # Truncation is a proposal (spec.md FR-004). The oracle: two requests that differ by one microsecond at the buffer boundary are decided
    # on the real difference or both on the truncated value; an implementation may not compare a truncated value with an untruncated one.
    Given an active vehicle "WW-TEST-3808" of type "ELECTRIC_BIKE" allocated to "Hospital da Ria" is "AVAILABLE" at hub "Outpatient Clinic" with battery 80
    And a confirmed booking of "joao" of department "Rehabilitation" on vehicle "WW-TEST-3808" from "2026-12-15T09:00:00Z" to "2026-12-15T10:00:00Z"
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T10:10:00.000000Z" for 30 minutes
    Then the response status is 201
    When the fixture is rebuilt and I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T10:09:59.999999Z" for 30 minutes
    Then the booking is refused with a vehicle code
    When the fixture is rebuilt and I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T10:10:00.000001Z" for 30 minutes
    Then the response status is 201
