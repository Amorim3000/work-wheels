# Draft / Pending independent approval. Designed only; not executed, not approved.
@REQ_WW-30
Feature: Turnaround buffer: a vehicle booked until 10:00 can be booked again from 10:10, not 10:09 (AC4, WW-111)

  # Independent test design, 2026-12-13. Status: designed, NOT executed, NOT approved. Draft / Pending independent approval.
  # Derived from: Jira WW-30 AC4, WW-111; Product Spec BR1 and BR22 (Table 3.2: each booking's interval is extended by the turnaround
  # buffer, half-open; "end plus buffer equal to the next start is accepted; one minute less is refused with OVERLAP"; enforced by an
  # exclusion constraint on (vehicle_id, tstzrange)), Table 3.1 (buffer is per organization, default 10), ADR 0003, ADR 0010.
  #
  # CONFLICT (finding F-01): Product Spec BR1 and ADR 0003 say the refusal code is OVERLAP; Jira WW-111 and WW-114 expect
  # VEHICLE_UNAVAILABLE. The executable steps below hold the OFFICIAL document (OVERLAP) and every such scenario is @pending_po.
  # ALT: replace "OVERLAP" by "VEHICLE_UNAVAILABLE" in the expected-outcome cells of the Examples if the PO chooses Jira's reading.
  #
  # The vehicle is the ONLY candidate at its hub in these scenarios, so the refusal can only come from time. Buffer arithmetic is done
  # on instants (UTC). Both directions are tested: a request AFTER an existing booking and a request BEFORE one.

  Background:
    Given the clock is fixed at "2026-12-14T09:00:00Z"
    And organization "Hospital da Ria" has the rules maximum duration 120, turnaround buffer 10, minimum battery 20 and booking horizon 30 days
    And department "Rehabilitation" of "Hospital da Ria" has a quota of 5
    And employee "marta" and employee "joao" belong to department "Rehabilitation"
    And hub "Main Building" belongs to "Hospital da Ria"
    And an active vehicle "WW-TEST-3301" of type "CARGO_BIKE" allocated to "Hospital da Ria" is "AVAILABLE" at hub "Main Building" with battery 80
    And I am signed in as employee "marta"

  @TEST_WW-111 @AC4 @SCN_AC4_01 @critical @pending_po
  Scenario Outline: The next booking of the same vehicle is allowed from end + 10 minutes and refused one minute earlier
    Given a confirmed booking of "joao" of department "Rehabilitation" on vehicle "WW-TEST-3301" from "2026-12-15T09:00:00Z" to "2026-12-15T10:00:00Z"
    When I book type "CARGO_BIKE" at hub "Main Building" starting "<start>" for 30 minutes
    Then <outcome>

    Examples:
      | start                | outcome                                                                                                              |
      | 2026-12-15T09:30:00Z | the booking is refused with code "OVERLAP" and the committed state is identical to the state before the request    |
      | 2026-12-15T09:59:00Z | the booking is refused with code "OVERLAP" and the committed state is identical to the state before the request    |
      | 2026-12-15T10:00:00Z | the booking is refused with code "OVERLAP" and the committed state is identical to the state before the request    |
      | 2026-12-15T10:08:00Z | the booking is refused with code "OVERLAP" and the committed state is identical to the state before the request    |
      | 2026-12-15T10:09:00Z | the booking is refused with code "OVERLAP" and the committed state is identical to the state before the request    |
      | 2026-12-15T10:09:59Z | the booking is refused with code "OVERLAP" and the committed state is identical to the state before the request    |
      | 2026-12-15T10:10:00Z | the response status is 201                                                                                           |
      | 2026-12-15T10:10:01Z | the response status is 201                                                                                           |
      | 2026-12-15T10:11:00Z | the response status is 201                                                                                           |

  @TEST_WW-111 @AC4 @SCN_AC4_02 @critical @pending_po
  Scenario Outline: The buffer also protects the booking that comes later: a new booking BEFORE an existing one needs end + buffer <= next start
    Given a confirmed booking of "joao" of department "Rehabilitation" on vehicle "WW-TEST-3301" from "2026-12-15T10:10:00Z" to "2026-12-15T11:00:00Z"
    When I book type "CARGO_BIKE" at hub "Main Building" starting "<start>" for <minutes> minutes
    Then <outcome>

    # The new booking [start, start+minutes) is extended by the buffer: it must end at or before 10:00 to allow the 10:10 start.
    Examples:
      | start                | minutes | outcome                                                       |
      | 2026-12-15T09:00:00Z | 60      | the response status is 201                                    |
      | 2026-12-15T09:01:00Z | 60      | the booking is refused with code "OVERLAP"                    |
      | 2026-12-15T09:00:00Z | 61      | the booking is refused with code "OVERLAP"                    |
      | 2026-12-15T09:00:00Z | 59      | the response status is 201                                    |
      | 2026-12-15T10:00:00Z | 1       | the booking is refused with code "OVERLAP"                    |

  @TEST_WW-111 @AC4 @SCN_AC4_03 @critical @pending_po
  Scenario Outline: A request between two bookings of one vehicle needs the buffer on both sides
    Given a confirmed booking of "joao" of department "Rehabilitation" on vehicle "WW-TEST-3301" from "2026-12-15T09:00:00Z" to "2026-12-15T10:00:00Z"
    And a confirmed booking of "joao" of department "Rehabilitation" on vehicle "WW-TEST-3301" from "2026-12-15T11:20:00Z" to "2026-12-15T12:00:00Z"
    When I book type "CARGO_BIKE" at hub "Main Building" starting "<start>" for <minutes> minutes
    Then <outcome>

    Examples:
      | start                | minutes | outcome                                       |
      | 2026-12-15T10:10:00Z | 60      | the response status is 201                    |
      | 2026-12-15T10:09:00Z | 60      | the booking is refused with code "OVERLAP"    |
      | 2026-12-15T10:10:00Z | 61      | the booking is refused with code "OVERLAP"    |
      | 2026-12-15T10:10:00Z | 120     | the booking is refused with code "OVERLAP"    |

  @TEST_WW-111 @AC4 @SCN_AC4_04 @critical @pending_po
  Scenario Outline: Any overlap of the requested interval with an existing one is refused, whatever the shape
    Given a confirmed booking of "joao" of department "Rehabilitation" on vehicle "WW-TEST-3301" from "2026-12-15T10:00:00Z" to "2026-12-15T11:00:00Z"
    When I book type "CARGO_BIKE" at hub "Main Building" starting "<start>" for <minutes> minutes
    Then the booking is refused with code "OVERLAP"

    Examples:
      | shape                  | start                | minutes |
      | identical              | 2026-12-15T10:00:00Z | 60      |
      | contained              | 2026-12-15T10:20:00Z | 20      |
      | containing             | 2026-12-15T09:00:00Z | 120     |
      | overlaps the start     | 2026-12-15T09:30:00Z | 45      |
      | overlaps the end       | 2026-12-15T10:45:00Z | 30      |
      | same start, shorter    | 2026-12-15T10:00:00Z | 10      |

  @TEST_WW-111 @AC4 @SCN_AC4_05 @critical @pending_po
  Scenario Outline: The buffer is the organization's rule, not a constant
    Given organization "Hospital da Ria" has the rules maximum duration 120, turnaround buffer <buffer>, minimum battery 20 and booking horizon 30 days
    And a confirmed booking of "joao" of department "Rehabilitation" on vehicle "WW-TEST-3301" from "2026-12-15T09:00:00Z" to "2026-12-15T10:00:00Z", accepted under the same buffer <buffer>
    When I book type "CARGO_BIKE" at hub "Main Building" starting "<start>" for 30 minutes
    Then <outcome>

    # Ranges the PO allows for the buffer are open (XD-21). 5, 15 and 20 are used if technical validation accepts them.
    Examples:
      | buffer | start                | outcome                                       |
      | 5      | 2026-12-15T10:04:00Z | the booking is refused with code "OVERLAP"    |
      | 5      | 2026-12-15T10:05:00Z | the response status is 201                    |
      | 15     | 2026-12-15T10:14:00Z | the booking is refused with code "OVERLAP"    |
      | 15     | 2026-12-15T10:15:00Z | the response status is 201                    |
      | 20     | 2026-12-15T10:19:00Z | the booking is refused with code "OVERLAP"    |
      | 20     | 2026-12-15T10:20:00Z | the response status is 201                    |

  @TEST_WW-111 @AC4 @SCN_AC4_06 @pending_po
  Scenario Outline: When the organization changes the buffer after a booking was accepted, one of two readings applies
    # Official text: silent (digest: XD-09 proposes that the buffer is stored with the booking; the question "which booking's buffer applies
    # between two bookings with different buffers" is open). Only the oracle for the earlier booking's own buffer is proposed here.
    # READING A (proposal XD-09, spec.md): the buffer in force when the earlier booking was accepted governs.
    # READING B: the current organization buffer governs. Expected outcomes are written for A; for B the two rows swap.
    Given a confirmed booking of "joao" of department "Rehabilitation" on vehicle "WW-TEST-3301" from "2026-12-15T09:00:00Z" to "2026-12-15T10:00:00Z", accepted under buffer <old buffer>
    And organization "Hospital da Ria" has the rules maximum duration 120, turnaround buffer <new buffer>, minimum battery 20 and booking horizon 30 days
    When I book type "CARGO_BIKE" at hub "Main Building" starting "<start>" for 30 minutes
    Then <outcome A>

    Examples:
      | old buffer | new buffer | start                | outcome A                                      |
      | 10         | 20         | 2026-12-15T10:10:00Z | the response status is 201                     |
      | 20         | 10         | 2026-12-15T10:10:00Z | the booking is refused with code "OVERLAP"     |
      | 20         | 10         | 2026-12-15T10:20:00Z | the response status is 201                     |

  @TEST_WW-111 @AC4 @SCN_AC4_07 @critical
  Scenario: The buffer belongs to a vehicle, not to a hub or a person: another vehicle is free right away
    Given an active vehicle "WW-TEST-3302" of type "CARGO_BIKE" allocated to "Hospital da Ria" is "AVAILABLE" at hub "Main Building" with battery 70
    And a confirmed booking of "joao" of department "Rehabilitation" on vehicle "WW-TEST-3301" from "2026-12-15T09:00:00Z" to "2026-12-15T10:00:00Z"
    When I book type "CARGO_BIKE" at hub "Main Building" starting "2026-12-15T10:00:00Z" for 30 minutes
    Then the response status is 201
    And the booking is on vehicle "WW-TEST-3302"

  @TEST_WW-111 @AC4 @SCN_AC4_08 @critical @pending_po
  Scenario: The buffer applies between bookings of the same person and of different departments
    Given a confirmed booking of "marta" of department "Rehabilitation" on vehicle "WW-TEST-3301" from "2026-12-15T09:00:00Z" to "2026-12-15T10:00:00Z"
    When I book type "CARGO_BIKE" at hub "Main Building" starting "2026-12-15T10:05:00Z" for 30 minutes
    Then the booking is refused with code "OVERLAP"
    Given department "Pediatrics" of "Hospital da Ria" has a quota of 5 and employee "ana" belongs to it
    And I am signed in as employee "ana"
    When I book type "CARGO_BIKE" at hub "Main Building" starting "2026-12-15T10:05:00Z" for 30 minutes
    Then the booking is refused with code "OVERLAP"

  @TEST_WW-111 @AC4 @SCN_AC4_09 @needs_fixture @pending_po
  Scenario Outline: A booking that no longer holds the vehicle frees it and its buffer
    Given a booking of "joao" of department "Rehabilitation" with status "<status>" on vehicle "WW-TEST-3301" from "2026-12-15T09:00:00Z" to "2026-12-15T10:00:00Z"
    When I book type "CARGO_BIKE" at hub "Main Building" starting "2026-12-15T10:00:00Z" for 30 minutes
    Then <outcome>

    Examples:
      | status    | outcome                                       |
      | CONFIRMED | the booking is refused with code "OVERLAP"    |
      | CANCELLED | the response status is 201                    |
      | RELEASED  | the response status is 201                    |

  @TEST_TBD-new-split-of-WW-45-3 @AC4 @SCN_AC4_10 @critical @pending_po
  Scenario Outline: The buffer is added to instants, so a daylight-saving change does not move the boundary
    # Spring forward: Europe/Lisbon skips 01:00-02:00 local on 2027-03-28 (01:00Z). Local 00:55 + 10 min would be a non-existent time.
    # Fall back: on 2027-10-31 at 01:00Z the local time goes 02:00 -> 01:00; 00:55Z is 01:55 local (summer), 01:05Z is 01:05 local (winter).
    # Expected values are instants and independent of any local-time rule. Organization time zone is not an official input.
    Given the clock is fixed at "<clock>"
    And a confirmed booking of "joao" of department "Rehabilitation" on vehicle "WW-TEST-3301" from "<begin>" to "<end>"
    When I book type "CARGO_BIKE" at hub "Main Building" starting "<start>" for 30 minutes
    Then <outcome>

    Examples:
      | clock                | begin                | end                  | start                | outcome                                       |
      | 2027-03-25T09:00:00Z | 2027-03-27T23:55:00Z | 2027-03-28T00:55:00Z | 2027-03-28T01:04:00Z | the booking is refused with code "OVERLAP"    |
      | 2027-03-25T09:00:00Z | 2027-03-27T23:55:00Z | 2027-03-28T00:55:00Z | 2027-03-28T01:05:00Z | the response status is 201                    |
      | 2027-10-28T09:00:00Z | 2027-10-30T23:55:00Z | 2027-10-31T00:55:00Z | 2027-10-31T01:04:00Z | the booking is refused with code "OVERLAP"    |
      | 2027-10-28T09:00:00Z | 2027-10-30T23:55:00Z | 2027-10-31T00:55:00Z | 2027-10-31T01:05:00Z | the response status is 201                    |

  @TEST_TBD-new-split-of-WW-45-3 @AC4 @SCN_AC4_11 @critical @pending_po
  Scenario Outline: The same instant written with different offsets is the same instant for the overlap decision
    Given a confirmed booking of "joao" of department "Rehabilitation" on vehicle "WW-TEST-3301" from "2026-12-15T09:00:00Z" to "2026-12-15T10:00:00Z"
    When I book type "CARGO_BIKE" at hub "Main Building" starting "<start>" for 30 minutes
    Then <outcome>

    # 10:10Z written as +01:00, -05:00, +05:30, -03:30 and +05:45; and the same wall-clock digits with a different offset (a trap).
    Examples:
      | start                       | outcome                                       |
      | 2026-12-15T11:10:00+01:00   | the response status is 201                    |
      | 2026-12-15T05:10:00-05:00   | the response status is 201                    |
      | 2026-12-15T15:40:00+05:30   | the response status is 201                    |
      | 2026-12-15T06:40:00-03:30   | the response status is 201                    |
      | 2026-12-15T15:55:00+05:45   | the response status is 201                    |
      | 2026-12-15T10:10:00+01:00   | the booking is refused with code "OVERLAP"    |
      | 2026-12-15T10:09:00Z        | the booking is refused with code "OVERLAP"    |
      | 2026-12-15T11:09:00+01:00   | the booking is refused with code "OVERLAP"    |

  @TEST_WW-111 @AC4 @SCN_AC4_12 @db_level @critical @pending_afonso
  Scenario: The database refuses two active bookings of one vehicle whose buffered ranges intersect, whatever the application does
    # Last guard of ADR 0003. Schema names are not a public contract: the steps are written by role and are bound to the real table at
    # implementation (finding F-13). Rows are inserted by a test session that bypasses the booking service, in two sessions.
    Given an empty booking table and one vehicle "WW-TEST-3301"
    When session 1 inserts an active booking of that vehicle from "2026-12-15T09:00:00Z" to "2026-12-15T10:00:00Z" with buffer 10 minutes and commits
    And session 2 inserts an active booking of that vehicle from "2026-12-15T10:09:00Z" to "2026-12-15T10:39:00Z" with buffer 10 minutes
    Then session 2 fails with an exclusion violation (SQLSTATE 23P01) and nothing of session 2 is committed
    When session 2 inserts an active booking of that vehicle from "2026-12-15T10:10:00Z" to "2026-12-15T10:40:00Z" with buffer 10 minutes and commits
    Then both bookings are committed
    When session 3 inserts a CANCELLED booking of that vehicle from "2026-12-15T09:30:00Z" to "2026-12-15T09:45:00Z" and commits
    Then it is committed (a cancelled booking does not hold the vehicle)

  @TEST_WW-111 @AC4 @SCN_AC4_13 @db_level @critical @pending_afonso
  Scenario: A conflict detected only by the database is reported as a normal refusal, not as a server error
    # Forces the path "application check passed, exclusion constraint fired": the test session commits the competing row between the
    # application's read and its insert (needs a seam, e.g. a latch in the adapter or a trigger-based delay in the test database).
    Given a vehicle "WW-TEST-3301" with no bookings
    When a competing active booking is committed after the service checked availability and before it inserted
    Then my request is refused with a vehicle code ("OVERLAP" or "VEHICLE_UNAVAILABLE" as decided in RQ-01), status 409
    And the response is not 500 and contains no SQL state, constraint name or table name
    And the committed state shows only the competing booking
