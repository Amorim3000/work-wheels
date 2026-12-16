# QA design approval reported by the PO. Designed only; not executed or imported to Xray.
@REQ_WW-30
Feature: A valid request creates a confirmed booking with a vehicle chosen by the system (AC1, WW-108)
  As an employee
  I want to ask for a vehicle type at a hub, a start and a duration
  So that the system confirms a booking and picks the vehicle for me

  # Independent test design, 2026-12-13. Status: design approval reported by the PO; NOT executed or imported to Xray.
  # Derived from: Jira WW-30 AC1 and WW-108, Product Specification UC2, FR-U2, BR3, BR8, BR19, BR20, BR26, Table 3.1,
  # ADR 0010, ADR 0016, and the PUBLIC contract specs/WW-30-booking/contracts/rest-bookings.md. No implementation was read.
  #
  # Tags. @REQ_WW-30 on the Feature. Every scenario: @TEST_<Xray key> @AC<n> @SCN_<id> (stable id used by oracle-matrix.md).
  #   @TEST_WW-108               existing Xray Test of AC1.   @TEST_TBD-new-split-of-WW-<umbrella>-<n>   a Test that does not exist yet (see README).
  #   @critical                  AI4 critical rule (BR1, BR2, BR3, BR22 or tenant isolation).
  #   @pending_po                the oracle depends on a decision not yet taken; the executable steps hold the OFFICIAL reading and
  #                              the alternative is written as "# ALT:" lines. Do not approve these oracles before the decision.
  #   @pending_afonso            depends on a contract that Afonso (WW-29 / WW-30) must fix.
  #   @contract_proposal         asserts the proposed REST contract (rest-bookings.md), which is not an official requirement.
  #   @needs_fixture             the state can only be put in place by writing a row (booking, telemetry, ticket) in a test fixture.
  #   @db_level                  runs against PostgreSQL directly (committed rows), not only through the API.
  #
  # Fixture "F30" (synthetic data only, identifiers WW-TEST-30nn are unique to this design):
  #   Clock fixed at 2026-12-14T09:00:00Z (a Monday, winter time, Europe/Lisbon = UTC+0). "Tomorrow" is 2026-12-15.
  #   Organization "Hospital da Ria", rules = Table 3.1 defaults (max 120 min, buffer 10 min, minimum battery 20 %, horizon 30 days).
  #   Departments "Rehabilitation" (quota 2) and "Pediatrics" (quota 2). Employees "marta" and "joao" (Rehabilitation), "ana" (Pediatrics).
  #   Hubs "Outpatient Clinic" and "Main Building". Organization "Câmara de Vale Verde" with hub "North Depot" and employee "rui.vv".
  # Types are the values of the existing fleet contract: ELECTRIC_BIKE and CARGO_BIKE (Jira's "E_BIKE" is shorthand, see README F-10).
  # Response times of booking steps are not asserted here (SLO1 has its own design).

  Background:
    Given the clock is fixed at "2026-12-14T09:00:00Z"
    And organization "Hospital da Ria" has the rules maximum duration 120, turnaround buffer 10, minimum battery 20 and booking horizon 30 days
    And department "Rehabilitation" of "Hospital da Ria" has a quota of 2
    And employee "marta" and employee "joao" belong to department "Rehabilitation"
    And hub "Outpatient Clinic" and hub "Main Building" belong to "Hospital da Ria"
    And I am signed in as employee "marta"

  # ---------------------------------------------------------------------------------------------------------------------------
  # AC1 — a valid request creates a confirmed booking, the vehicle is chosen by the system, it shows up in my bookings
  # ---------------------------------------------------------------------------------------------------------------------------

  @TEST_WW-108 @AC1 @SCN_AC1_01 @critical
  Scenario: Marta books an e-bike for tomorrow 14:00 for 120 minutes and the system picks the vehicle
    # Data of WW-108: Rehabilitation below quota, hub "Outpatient Clinic" with two active AVAILABLE e-bikes, battery 80.
    Given an active vehicle "WW-TEST-3001" of type "ELECTRIC_BIKE" allocated to "Hospital da Ria" is "AVAILABLE" at hub "Outpatient Clinic" with battery 80
    And an active vehicle "WW-TEST-3002" of type "ELECTRIC_BIKE" allocated to "Hospital da Ria" is "AVAILABLE" at hub "Outpatient Clinic" with battery 80
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T14:00:00Z" for 120 minutes
    Then the response status is 201
    And the booking has status "CONFIRMED"
    And the booking is on one of the vehicles "WW-TEST-3001, WW-TEST-3002"
    And the booking starts "2026-12-15T14:00:00Z" and ends "2026-12-15T16:00:00Z"
    And the booking belongs to department "Rehabilitation"
    And my bookings contain exactly that booking
    And the committed bookings of vehicle "WW-TEST-3001" and "WW-TEST-3002" together number 1

  @TEST_WW-108 @AC1 @SCN_AC1_02
  Scenario Outline: The vehicle type of the booking is the type that was requested and the vehicle is at the requested hub
    Given an active vehicle "WW-TEST-3003" of type "ELECTRIC_BIKE" allocated to "Hospital da Ria" is "AVAILABLE" at hub "Outpatient Clinic" with battery 80
    And an active vehicle "WW-TEST-3004" of type "CARGO_BIKE" allocated to "Hospital da Ria" is "AVAILABLE" at hub "Outpatient Clinic" with battery 80
    And an active vehicle "WW-TEST-3005" of type "<other type>" allocated to "Hospital da Ria" is "AVAILABLE" at hub "Main Building" with battery 99
    When I book type "<type>" at hub "Outpatient Clinic" starting "2026-12-15T14:00:00Z" for 60 minutes
    Then the response status is 201
    And the booking is on vehicle "<expected vehicle>"

    # The distractor at the other hub has the highest battery: it must never be chosen (hub is a hard filter, battery only ranks).
    Examples:
      | type          | other type    | expected vehicle |
      | ELECTRIC_BIKE | ELECTRIC_BIKE | WW-TEST-3003     |
      | CARGO_BIKE    | CARGO_BIKE    | WW-TEST-3004     |

  @TEST_WW-108 @AC1 @SCN_AC1_03
  Scenario: The booking can be read back by its location and is the same booking as in the list
    Given an active vehicle "WW-TEST-3006" of type "ELECTRIC_BIKE" allocated to "Hospital da Ria" is "AVAILABLE" at hub "Outpatient Clinic" with battery 80
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T14:00:00Z" for 30 minutes
    Then the response status is 201
    And the response has a Location of that booking
    And reading that Location returns status 200 and the same id, status, vehicle, start and end
    And my bookings contain exactly that booking

  @TEST_WW-108 @AC1 @SCN_AC1_04 @contract_proposal
  Scenario: My bookings are listed with the newest start first and never cross a page limit silently
    Given an active vehicle "WW-TEST-3007" of type "ELECTRIC_BIKE" allocated to "Hospital da Ria" is "AVAILABLE" at hub "Outpatient Clinic" with battery 80
    And an active vehicle "WW-TEST-3008" of type "ELECTRIC_BIKE" allocated to "Hospital da Ria" is "AVAILABLE" at hub "Outpatient Clinic" with battery 80
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T10:00:00Z" for 30 minutes
    And I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-16T10:00:00Z" for 30 minutes
    Then my bookings are listed in the order "2026-12-16T10:00:00Z, 2026-12-15T10:00:00Z"
    And the total of my bookings is 2

  @TEST_WW-108 @AC1 @SCN_AC1_05
  Scenario: An immediate booking starts now and ends now plus the duration (BR8)
    Given an active vehicle "WW-TEST-3009" of type "ELECTRIC_BIKE" allocated to "Hospital da Ria" is "AVAILABLE" at hub "Outpatient Clinic" with battery 80
    And the latest battery reading of vehicle "WW-TEST-3009" was observed at "2026-12-14T08:59:00Z"
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting now for 45 minutes
    Then the response status is 201
    And the booking starts "2026-12-14T09:00:00Z" and ends "2026-12-14T09:45:00Z"
    And the booking has status "CONFIRMED"

  @TEST_WW-108 @AC1 @SCN_AC1_06
  Scenario: Making a booking starts no trip, holds no deposit and does not change the vehicle (ADR 0016, Product Spec lifecycle)
    Given an active vehicle "WW-TEST-3010" of type "ELECTRIC_BIKE" allocated to "Hospital da Ria" is "AVAILABLE" at hub "Outpatient Clinic" with battery 80
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T14:00:00Z" for 60 minutes
    Then the response status is 201
    And vehicle "WW-TEST-3010" is still in state "AVAILABLE" at hub "Outpatient Clinic"
    And no trip exists for vehicle "WW-TEST-3010"
    And no deposit or ledger entry exists for "marta"

  # --- BR20: filter eligibility first; select one global ranking mode from the complete eligible set -------------------------

  @TEST_WW-108 @AC1 @SCN_AC1_07 @pending_qa_review
  Scenario Outline: Below the global 60-minute threshold the largest previous-booking gap wins
    Given an active vehicle "<first>" of type "ELECTRIC_BIKE" allocated to "Hospital da Ria" is "AVAILABLE" at hub "Outpatient Clinic" with battery <battery of first>
    And an active vehicle "<second>" of type "ELECTRIC_BIKE" allocated to "Hospital da Ria" is "AVAILABLE" at hub "Outpatient Clinic" with battery <battery of second>
    And a confirmed booking of "joao" of department "Pediatrics" on vehicle "<first>" from "2026-12-15T08:00:00Z" to "<first ends>"
    And a confirmed booking of "joao" of department "Pediatrics" on vehicle "<second>" from "2026-12-15T08:00:00Z" to "<second ends>"
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T14:00:00Z" for 60 minutes
    Then the response status is 201
    And the booking is on vehicle "<chosen>"

    # Gap = request start minus the previous reservation end_at. It is not the remaining margin after blocked_until.
    # Rehabilitation (Marta) is not charged by these fixture bookings: they belong to Pediatrics.
    Examples:
      | first        | second       | battery of first | battery of second | first ends           | second ends          | chosen       |
      | WW-TEST-3011 | WW-TEST-3012 | 70               | 90                | 2026-12-15T09:00:00Z | 2026-12-15T11:00:00Z | WW-TEST-3011 |
      | WW-TEST-3011 | WW-TEST-3012 | 70               | 90                | 2026-12-15T11:00:00Z | 2026-12-15T09:00:00Z | WW-TEST-3012 |
      | WW-TEST-3013 | WW-TEST-3014 | 95               | 25                | 2026-12-15T12:00:00Z | 2026-12-15T09:00:00Z | WW-TEST-3014 |

  @TEST_WW-108 @AC1 @SCN_AC1_08 @pending_qa_review
  Scenario Outline: Any eligible gap at least 60 minutes makes fresh battery the global first rank
    Given an active vehicle "<first>" of type "ELECTRIC_BIKE" allocated to "Hospital da Ria" is "AVAILABLE" at hub "Outpatient Clinic" with battery <battery of first>
    And an active vehicle "<second>" of type "ELECTRIC_BIKE" allocated to "Hospital da Ria" is "AVAILABLE" at hub "Outpatient Clinic" with battery <battery of second>
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T14:00:00Z" for 60 minutes
    Then the response status is 201
    And the booking is on vehicle "<chosen>"

    # Every listed vehicle participates in the same battery-first mode, including a candidate with a gap below 60 minutes.
    Examples:
      | first        | second       | battery of first | battery of second | chosen       |
      | WW-TEST-3015 | WW-TEST-3016 | 60               | 85                | WW-TEST-3016 |
      | WW-TEST-3015 | WW-TEST-3016 | 85               | 60                | WW-TEST-3015 |

  @TEST_WW-108 @AC1 @SCN_AC1_22 @pending_qa_review
  Scenario Outline: The 60-minute switch is inclusive and uses the raw previous end
    Given eligible vehicle "<first>" has a previous booking gap of <gap first> minutes and battery <battery first>
    And eligible vehicle "<second>" has a previous booking gap of <gap second> minutes and battery <battery second>
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T14:00:00Z" for 60 minutes
    Then the response status is 201
    And the booking is on vehicle "<chosen>"

    # Explicit boundary oracle: 59 does not switch; 60 and 61 do. The gap derives from end_at, while blocked_until still controls eligibility.
    Examples:
      | first        | second       | gap first | gap second | battery first | battery second | chosen       |
      | WW-TEST-3021 | WW-TEST-3022 | 59        | 58         | 40            | 90             | WW-TEST-3021 |
      | WW-TEST-3023 | WW-TEST-3024 | 59        | 60         | 90            | 40             | WW-TEST-3023 |
      | WW-TEST-3025 | WW-TEST-3026 | 59        | 61         | 90            | 40             | WW-TEST-3025 |

  @TEST_WW-108 @AC1 @SCN_AC1_23 @pending_qa_review
  Scenario: An ineligible candidate above the threshold cannot activate battery-first mode
    Given two eligible vehicles have previous booking gaps of 59 and 58 minutes with batteries 40 and 90
    And an ineligible vehicle has a previous booking gap of 90 minutes and battery 100
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T14:00:00Z" for 60 minutes
    Then the response status is 201
    And the vehicle with the 59-minute gap is assigned
    # The 90-minute candidate is in MAINTENANCE; eligibility is evaluated before selecting the global ranking mode.

  @TEST_WW-108 @AC1 @SCN_AC1_24 @pending_qa_review
  Scenario: A multi-candidate eligible set has one order-independent global ranking mode
    Given eligible vehicles have gaps and batteries (30 minutes, 95), (59 minutes, 90), (60 minutes, 40), and (61 minutes, 80)
    When the candidate order is permuted and I book the same request
    Then the vehicle with the 95 battery is assigned in every permutation
    # The existence of a qualifying candidate changes priority globally; no pairwise comparator may select a different mode.

  @TEST_WW-108 @AC1 @SCN_AC1_25 @pending_qa_review
  Scenario: A 5-minute gap follows existing turnaround eligibility before BR20 ranking
    Given a prior booking gap of 5 minutes with 10-minute turnaround and battery 99
    And another eligible vehicle has a 60-minute gap and battery 40
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T14:00:00Z" for 60 minutes
    Then the first vehicle is ineligible and the second vehicle is assigned
    # If existing turnaround rules legitimately allow the 5-minute gap, that vehicle remains eligible and can win by battery.

  @TEST_WW-108 @AC1 @SCN_AC1_09 @pending_qa_review
  Scenario: With equal slack and equal battery the choice is deterministic and does not depend on creation order
    # Existing deterministic tie-breaks are preserved and now confirmed by the PO instruction to retain them.
    Given the fixture "two equal vehicles" with vehicles "WW-TEST-3017" and "WW-TEST-3018", both ELECTRIC_BIKE at "Outpatient Clinic" with battery 80 and no bookings, created in the order "WW-TEST-3017, WW-TEST-3018"
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T14:00:00Z" for 60 minutes
    Then the response status is 201
    And the booking is on vehicle "WW-TEST-3017"
    When the fixture is rebuilt identically but the vehicles are created in the order "WW-TEST-3018, WW-TEST-3017"
    And I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T14:00:00Z" for 60 minutes
    Then the booking is on vehicle "WW-TEST-3017"

  @TEST_WW-108 @AC1 @SCN_AC1_10
  Scenario: A vehicle already booked at another time is still a candidate and the booking never touches the other bookings
    Given an active vehicle "WW-TEST-3019" of type "ELECTRIC_BIKE" allocated to "Hospital da Ria" is "AVAILABLE" at hub "Outpatient Clinic" with battery 80
    And a confirmed booking of "joao" of department "Pediatrics" on vehicle "WW-TEST-3019" from "2026-12-15T08:00:00Z" to "2026-12-15T09:00:00Z"
    And a confirmed booking of "joao" of department "Pediatrics" on vehicle "WW-TEST-3019" from "2026-12-15T18:00:00Z" to "2026-12-15T19:00:00Z"
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T14:00:00Z" for 60 minutes
    Then the response status is 201
    And the booking is on vehicle "WW-TEST-3019"
    And the two earlier bookings of vehicle "WW-TEST-3019" are unchanged

  @TEST_WW-108 @AC1 @SCN_AC1_11
  Scenario: A destination hub of the same organization is only stored
    Given an active vehicle "WW-TEST-3020" of type "ELECTRIC_BIKE" allocated to "Hospital da Ria" is "AVAILABLE" at hub "Outpatient Clinic" with battery 80
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T14:00:00Z" for 60 minutes with destination hub "Main Building"
    Then the response status is 201
    And the booking has destination hub "Main Building"
    And the booking is on vehicle "WW-TEST-3020"

  # --- BR19: the department is the employee's department at acceptance ---------------------------------------------------------

  @TEST_WW-108 @AC1 @SCN_AC1_12 @critical
  Scenario: The booking is charged to the department of the employee at acceptance and keeps it when the employee moves
    Given an active vehicle "WW-TEST-3021" of type "ELECTRIC_BIKE" allocated to "Hospital da Ria" is "AVAILABLE" at hub "Outpatient Clinic" with battery 80
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T14:00:00Z" for 60 minutes
    Then the response status is 201
    When employee "marta" is moved to department "Pediatrics"
    Then my bookings still show that booking
    And the booking belongs to department "Rehabilitation"
    And the quota usage of department "Rehabilitation" at "2026-12-15T14:30:00Z" is 1
    And the quota usage of department "Pediatrics" at "2026-12-15T14:30:00Z" is 0

  # --- Who may book, validation, decision order (contract proposal) -------------------------------------------------------------

  @TEST_WW-108 @AC1 @SCN_AC1_13 @contract_proposal @pending_po
  Scenario Outline: Only an employee with a department may create a booking
    # Official: UC2 actor is the "end user" (employee). Refusal statuses for other roles are the proposed contract, so @pending_po.
    Given an active vehicle "WW-TEST-3022" of type "ELECTRIC_BIKE" allocated to "Hospital da Ria" is "AVAILABLE" at hub "Outpatient Clinic" with battery 80
    And I am signed in as <caller>
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T14:00:00Z" for 60 minutes
    Then the response status is <status>
    And no booking was created

    Examples:
      | caller                                       | status |
      | nobody (no session)                          | 401    |
      | a client manager of "Hospital da Ria"        | 403    |
      | a fleet manager                              | 403    |
      | a technician                                 | 403    |
      | an employee without a department             | 403    |

  @TEST_WW-108 @AC1 @SCN_AC1_14 @contract_proposal @pending_po
  Scenario: A deactivated account cannot book, even when deactivation commits just before the request is decided
    # Proposed X1 (spec.md). D-10 (PR #80) says a deactivated account cannot keep future bookings; the refusal code is existing in MembershipRefusal.
    Given an active vehicle "WW-TEST-3023" of type "ELECTRIC_BIKE" allocated to "Hospital da Ria" is "AVAILABLE" at hub "Outpatient Clinic" with battery 80
    And the account of "marta" has been deactivated
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T14:00:00Z" for 60 minutes
    Then the booking is refused with code "ACCOUNT_DEACTIVATED"
    And no booking was created

  @TEST_WW-108 @AC1 @SCN_AC1_15 @contract_proposal
  Scenario Outline: A malformed or incomplete request is a validation refusal that names every invalid field and stores nothing
    Given an active vehicle "WW-TEST-3024" of type "ELECTRIC_BIKE" allocated to "Hospital da Ria" is "AVAILABLE" at hub "Outpatient Clinic" with battery 80
    When I send the booking request body '<body>'
    Then the booking is refused with code "VALIDATION_FAILED"
    And the error lists fields "<fields>"
    And no booking was created

    # Duration must be a positive integer number of minutes. Missing offset: an instant without offset is ambiguous (WW-45 sc.6).
    Examples:
      | body                                                                                                          | fields                |
      | {"type":"ELECTRIC_BIKE","start":"2026-12-15T14:00:00Z","durationMinutes":60}                                  | hubId                 |
      | {"hubId":"<Outpatient Clinic>","start":"2026-12-15T14:00:00Z","durationMinutes":60}                           | type                  |
      | {"hubId":"<Outpatient Clinic>","type":"ELECTRIC_BIKE","durationMinutes":60}                                   | start                 |
      | {"hubId":"<Outpatient Clinic>","type":"ELECTRIC_BIKE","start":"2026-12-15T14:00:00Z"}                         | durationMinutes       |
      | {"hubId":"<Outpatient Clinic>","type":"UNICYCLE","start":"2026-12-15T14:00:00Z","durationMinutes":60}         | type                  |
      | {"hubId":"<Outpatient Clinic>","type":"ELECTRIC_BIKE","start":"2026-12-15T14:00:00Z","durationMinutes":0}     | durationMinutes       |
      | {"hubId":"<Outpatient Clinic>","type":"ELECTRIC_BIKE","start":"2026-12-15T14:00:00Z","durationMinutes":-5}    | durationMinutes       |
      | {"hubId":"<Outpatient Clinic>","type":"ELECTRIC_BIKE","start":"2026-12-15T14:00:00Z","durationMinutes":1.5}   | durationMinutes       |
      | {"hubId":"<Outpatient Clinic>","type":"ELECTRIC_BIKE","start":"2026-12-15T14:00:00Z","durationMinutes":"60"}  | durationMinutes       |
      | {"hubId":"<Outpatient Clinic>","type":"ELECTRIC_BIKE","start":"2026-12-15T14:00:00Z","durationMinutes":2147483648} | durationMinutes  |
      | {"hubId":"<Outpatient Clinic>","type":"ELECTRIC_BIKE","start":"2026-12-15T14:00","durationMinutes":60}        | start                 |
      | {"hubId":"<Outpatient Clinic>","type":"ELECTRIC_BIKE","start":"tomorrow","durationMinutes":60}                | start                 |
      | {"type":"UNICYCLE","durationMinutes":0}                                                                       | hubId, type, start, durationMinutes |

  @TEST_WW-108 @AC1 @SCN_AC1_16 @contract_proposal
  Scenario: A body that is not JSON is refused as malformed and stores nothing
    When I send the booking request body 'not json'
    Then the response status is 400
    And the error code is "MALFORMED_REQUEST"
    And no booking was created

  @TEST_WW-108 @AC1 @SCN_AC1_17 @contract_proposal @pending_po
  Scenario: One minute is a valid duration
    # No official minimum duration exists (Table 3.1 gives only a maximum; XD-21 leaves ranges open). A 1-minute booking is accepted
    # under the official text; a PO-decided minimum would change this row.
    Given an active vehicle "WW-TEST-3025" of type "ELECTRIC_BIKE" allocated to "Hospital da Ria" is "AVAILABLE" at hub "Outpatient Clinic" with battery 80
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T14:00:00Z" for 1 minutes
    Then the response status is 201
    And the booking starts "2026-12-15T14:00:00Z" and ends "2026-12-15T14:01:00Z"

  # --- Idempotent retry (proposal RQ-08; the official documents define no booking idempotency) ----------------------------------

  @TEST_TBD-new-split-of-WW-45-1 @AC1 @SCN_AC1_18 @contract_proposal @pending_po
  Scenario: The same request with the same Idempotency-Key creates exactly one booking
    Given an active vehicle "WW-TEST-3026" of type "ELECTRIC_BIKE" allocated to "Hospital da Ria" is "AVAILABLE" at hub "Outpatient Clinic" with battery 80
    And an active vehicle "WW-TEST-3027" of type "ELECTRIC_BIKE" allocated to "Hospital da Ria" is "AVAILABLE" at hub "Outpatient Clinic" with battery 80
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T14:00:00Z" for 60 minutes with Idempotency-Key "K-3001"
    And I send the identical request again with Idempotency-Key "K-3001"
    Then the first response status is 201 and the second response status is 200
    And both responses carry the same booking id and the same vehicle
    And the committed bookings of "marta" number 1
    # Oracle independent of the contract wording: a second booking on the second vehicle would be a visible duplicate (count 2).

  @TEST_TBD-new-split-of-WW-45-1 @AC1 @SCN_AC1_19 @contract_proposal @pending_po
  Scenario: The same Idempotency-Key with a different request is refused and does not change the first booking
    Given an active vehicle "WW-TEST-3028" of type "ELECTRIC_BIKE" allocated to "Hospital da Ria" is "AVAILABLE" at hub "Outpatient Clinic" with battery 80
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T14:00:00Z" for 60 minutes with Idempotency-Key "K-3002"
    And I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T16:00:00Z" for 60 minutes with Idempotency-Key "K-3002"
    Then the second response status is 409
    And the second error code is "IDEMPOTENCY_KEY_REUSED"
    And my bookings contain exactly the first booking, unchanged

  @TEST_TBD-new-split-of-WW-45-1 @AC1 @SCN_AC1_20 @contract_proposal @pending_po
  Scenario: A refusal is never replayed: the same key is decided again once the cause is gone
    Given an active vehicle "WW-TEST-3029" of type "ELECTRIC_BIKE" allocated to "Hospital da Ria" is "AVAILABLE" at hub "Outpatient Clinic" with battery 80
    And a confirmed booking of "joao" of department "Pediatrics" on vehicle "WW-TEST-3029" from "2026-12-15T14:00:00Z" to "2026-12-15T15:00:00Z"
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T14:00:00Z" for 60 minutes with Idempotency-Key "K-3003"
    Then the booking is refused with a vehicle code
    When the booking of "joao" on vehicle "WW-TEST-3029" is cancelled
    And I send the identical request again with Idempotency-Key "K-3003"
    Then the response status is 201

  @TEST_TBD-new-split-of-WW-45-1 @AC1 @SCN_AC1_21
  Scenario: Without an Idempotency-Key a repeated request is simply a new request and is judged on its own merits
    # Official oracle: nothing in the Product Specification makes POST /bookings idempotent. With ONE vehicle the repeat is refused
    # because the first booking already holds it; with TWO vehicles the repeat is a second legitimate booking (same person, same time
    # is "no rule found", RQ-07). The test pins only the single-vehicle case, where every correct implementation agrees.
    Given an active vehicle "WW-TEST-3030" of type "ELECTRIC_BIKE" allocated to "Hospital da Ria" is "AVAILABLE" at hub "Outpatient Clinic" with battery 80
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T14:00:00Z" for 60 minutes
    And I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T14:00:00Z" for 60 minutes
    Then the first response status is 201
    And the second booking is refused with a vehicle code
    And the committed bookings of vehicle "WW-TEST-3030" number 1
