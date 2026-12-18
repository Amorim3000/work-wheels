# QA design approval reported by the PO. Designed only; not executed or imported to Xray.
@REQ_WW-30 @concurrency
Feature: Many people book the last vehicle or the last quota slot at the same time: exactly one succeeds (AC5, WW-112, SLO4)

  # Independent test design, 2026-12-13. Status: design approval reported by the PO; NOT executed or imported to Xray.
  # Derived from: Jira WW-30 AC5, WW-112; Product Spec SLO4 ("0 overlapping bookings and 0 quota overruns; 200 concurrent attempts on
  # the last slot of one vehicle and of one department"; "integration test with Testcontainers"), §3.2.2 verification note
  # ("independent transactions against real PostgreSQL, synchronize competing attempts, assert committed booking ranges, quota and stable
  # refusal codes, not only HTTP success counts"), BR1, BR2, ADR 0003.
  #
  # How these run: NOT as plain Cucumber threads. The steps "N employees ... at the same instant" are implemented by the race harness of
  # concurrency-and-isolation.md (one transaction per attempt, a barrier releasing all attempts together, committed rows read afterwards
  # from a fresh session in system scope). A scenario is one ROUND; the harness repeats it (see "Repetitions").
  #
  # Oracles on committed data, used by every scenario ("the committed-state checks"):
  #   CS1 no two active bookings of one vehicle overlap, each extended by its buffer, half-open;
  #   CS2 for every department and every instant, active bookings at that instant <= quota in force (no quota change in these scenarios);
  #   CS3 the number of 201 responses equals the number of new committed bookings;
  #   CS4 NO SPURIOUS REFUSAL: every refused request would still be refused against the FINAL committed state. This is sound because
  #       nothing is cancelled during the round, so refusals can only become more justified over time (monotone constraints).
  # Loser codes: official codes only, no 5xx. A 503 BOOKING_BUSY is a PROPOSED refusal (RQ?, contract): counted separately and reported;
  # a round with a 5xx or an unexpected code FAILS, a round with 503 is reported as "technical refusal" and fails CS4 for that request.

  Background:
    Given the clock is fixed at "2026-12-14T09:00:00Z"
    And organization "Hospital da Ria" has the rules maximum duration 120, turnaround buffer 10, minimum battery 20 and booking horizon 30 days
    And hub "Outpatient Clinic" belongs to "Hospital da Ria"
    And 200 employees "emp001" to "emp200" belong to department "Rehabilitation" of "Hospital da Ria"

  @TEST_WW-112 @AC5 @SCN_AC5_01 @critical
  Scenario: 200 attempts on the last vehicle: exactly one booking, every other attempt refused for the vehicle
    Given department "Rehabilitation" has a quota of 200
    And exactly one active vehicle "WW-TEST-3401" of type "ELECTRIC_BIKE" is allocated to "Hospital da Ria" and available at hub "Outpatient Clinic" with battery 80
    When 200 employees "emp001" to "emp200" each book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T10:00:00Z" for 60 minutes at the same instant
    Then exactly 1 response is 201
    And exactly 199 responses are refusals with a vehicle code ("OVERLAP" or "VEHICLE_UNAVAILABLE", RQ-01) and none is "QUOTA_EXCEEDED"
    And no response is a 5xx
    And the committed bookings of vehicle "WW-TEST-3401" number exactly 1
    And the committed-state checks CS1 to CS4 hold
    # Quota 200 is never reached by one acceptance, so a QUOTA_EXCEEDED loser would be a wrong code.

  @TEST_WW-112 @AC5 @SCN_AC5_02 @critical
  Scenario: 200 attempts on the last quota slot with many free vehicles: exactly one booking, every other attempt refused for the quota
    Given department "Rehabilitation" has a quota of 5
    And department "Rehabilitation" already holds 4 confirmed bookings from "2026-12-15T10:00:00Z" to "2026-12-15T11:00:00Z" on distinct vehicles
    And 200 further active vehicles of type "ELECTRIC_BIKE" are allocated to "Hospital da Ria" and available at hub "Outpatient Clinic"
    When 200 employees "emp001" to "emp200" each book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T10:30:00Z" for 30 minutes at the same instant
    Then exactly 1 response is 201
    And exactly 199 responses are refusals with code "QUOTA_EXCEEDED"
    And no response is a 5xx
    And the quota usage of department "Rehabilitation" at "2026-12-15T10:45:00Z" is exactly 5
    And the committed-state checks CS1 to CS4 hold
    # Free vehicles are plentiful: the only possible refusal reason is the quota, so the code is exact.

  @TEST_WW-112 @AC5 @SCN_AC5_03 @critical
  Scenario: 200 attempts when one vehicle and one quota slot are both left (WW-112 as written)
    Given department "Rehabilitation" has a quota of 3
    And department "Rehabilitation" already holds 2 confirmed bookings from "2026-12-15T10:00:00Z" to "2026-12-15T11:00:00Z" on distinct vehicles
    And exactly one more active vehicle "WW-TEST-3402" of type "ELECTRIC_BIKE" is allocated to "Hospital da Ria" and available at hub "Outpatient Clinic" with battery 80
    When 200 employees "emp001" to "emp200" each book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T10:00:00Z" for 60 minutes at the same instant
    Then exactly 1 response is 201
    And every other response is a refusal with code "QUOTA_EXCEEDED" or a vehicle code, and none is a 5xx
    And the committed bookings of department "Rehabilitation" number exactly 3
    And the committed-state checks CS1 to CS4 hold

  @TEST_WW-112 @AC5 @SCN_AC5_04 @critical
  Scenario: Two departments compete for the last vehicle and each has quota left
    Given department "Rehabilitation" has a quota of 100 and department "Pediatrics" has a quota of 100
    And 100 employees "ped001" to "ped100" belong to department "Pediatrics"
    And exactly one active vehicle "WW-TEST-3403" of type "ELECTRIC_BIKE" is allocated to "Hospital da Ria" and available at hub "Outpatient Clinic" with battery 80
    When 100 employees "emp001" to "emp100" and 100 employees "ped001" to "ped100" each book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T10:00:00Z" for 60 minutes at the same instant
    Then exactly 1 response is 201
    And exactly 199 responses are refusals with a vehicle code and none is "QUOTA_EXCEEDED"
    And no response is a 5xx and no request failed with a deadlock or lock timeout
    And the committed-state checks CS1 to CS4 hold

  @TEST_WW-112 @AC5 @SCN_AC5_05 @critical
  Scenario: Overlapping and adjacent windows contending for three vehicles never produce an overlap or a quota overrun
    Given department "Rehabilitation" has a quota of 3
    And exactly 3 active vehicles of type "ELECTRIC_BIKE" are allocated to "Hospital da Ria" and available at hub "Outpatient Clinic" with batteries 60, 75 and 90
    When 200 employees each book at the same instant one of the windows "10:00+60, 10:30+60, 11:00+60, 11:10+30, 10:10+20" on "2026-12-15" (employee n takes window n modulo 5)
    Then at least 3 responses are 201
    And no response is a 5xx
    And every refusal is a refusal justified against the final committed state (CS4)
    And the committed-state checks CS1 to CS4 hold
    # Lower bound 3 is arrival-order independent: while fewer than 3 bookings exist, at least one of the 3 vehicles is empty and the
    # quota peak is at most 2, so the next request must be accepted. The exact number above 3 depends on arrival order and is NOT asserted.

  @TEST_WW-112 @AC5 @SCN_AC5_06 @critical
  Scenario: Two organizations race for their own last vehicle at the same time and never affect each other
    Given organization "Câmara de Vale Verde" has the same rules and 200 employees "vv001" to "vv200" of department "Operations" with quota 200
    And exactly one active vehicle "WW-TEST-3404" is allocated to "Hospital da Ria" at hub "Outpatient Clinic" and exactly one active vehicle "WW-TEST-3405" is allocated to "Câmara de Vale Verde" at hub "North Depot"
    And department "Rehabilitation" has a quota of 200
    When 200 employees "emp001" to "emp200" book at "Outpatient Clinic" and 200 employees "vv001" to "vv200" book at "North Depot" for the same window at the same instant
    Then exactly 1 response of Hospital da Ria employees is 201 and exactly 1 response of Câmara de Vale Verde employees is 201
    And no response contains an identifier, name or id of the other organization
    And the committed-state checks CS1 to CS4 hold for both organizations

  @TEST_WW-112 @AC5 @SCN_AC5_07 @critical
  Scenario: A round that repeats keeps the invariant: 50 rounds of SCN_AC5_01 and 50 of SCN_AC5_02 on fresh fixtures
    When the race of "SCN_AC5_01" is run 50 times on a fresh database state each time
    And the race of "SCN_AC5_02" is run 50 times on a fresh database state each time
    Then every round satisfies its expectations, with 0 overlaps and 0 quota overruns in all 100 rounds
    And the seeds, round numbers and the thread interleaving log of any failing round are retained
    # A single green round proves little: the failure window of a missing lock is small.

  @TEST_WW-112 @AC5 @SCN_AC5_08 @contract_proposal @pending_po
  Scenario: 200 retries of the same request with the same Idempotency-Key create one booking
    Given department "Rehabilitation" has a quota of 200 and 200 active vehicles of type "ELECTRIC_BIKE" at hub "Outpatient Clinic"
    When employee "emp001" sends 200 identical requests with Idempotency-Key "K-5001" at the same instant
    Then exactly 1 response is 201 and the other 199 are 200 with the same booking id
    And the committed bookings of "emp001" number exactly 1
    And no response is a 5xx

  @TEST_WW-112 @AC5 @SCN_AC5_09 @critical
  Scenario: Deadlock probe: opposite candidate orders on two vehicles with different batteries and slacks
    Given department "Rehabilitation" has a quota of 200
    And two active vehicles of type "ELECTRIC_BIKE" at hub "Outpatient Clinic": "WW-TEST-3406" battery 90 with no booking, and "WW-TEST-3407" battery 50 with a booking ending "2026-12-15T08:00:00Z"
    When 100 employees book window "10:00+60" and 100 employees book window "10:30+60" on "2026-12-15" at the same instant, repeated in 20 rounds with the two vehicles' batteries swapped in every other round
    Then no response is a 5xx and no database deadlock (SQLSTATE 40P01) or lock timeout is logged
    And in each round exactly 2 responses are 201 (the two windows overlap, so each vehicle holds at most one of them: one per vehicle)
    And the committed-state checks CS1 to CS4 hold

  @TEST_WW-112 @AC5 @SCN_AC5_10 @contract_proposal @pending_po
  Scenario: A lock wait that exceeds the timeout is a clean technical refusal that stores nothing
    # Proposal X5: 503 BOOKING_BUSY with Retry-After 1. The OFFICIAL requirement is only "nothing changes"; the status is proposed.
    # ALT: any non-2xx that is not a rule refusal and leaves no partial state is acceptable if the PO prefers another status.
    Given a probe session holds the row lock that a booking of department "Rehabilitation" needs, and the lock timeout of the service is 1 second
    When employee "emp001" books type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T10:00:00Z" for 60 minutes
    Then the response status is 503 with code "BOOKING_BUSY" and a "Retry-After" header
    And the committed state is identical to the state before the request
    When the probe session releases the lock and employee "emp001" repeats the request
    Then the response status is 201
