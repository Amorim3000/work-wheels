# QA design approval reported by the PO. Designed only; not executed or imported to Xray.
@REQ_WW-30
Feature: Inactive, maintenance, other-organization and low-battery (now) vehicles are never assigned; beyond 30 days is refused (AC6, WW-113)

  # Independent test design, 2026-12-13. Status: design approval reported by the PO; NOT executed or imported to Xray.
  # Derived from: Jira WW-30 AC6, WW-113; Product Spec BR4 (Table 3.2: "available, allocated to the user's organization, requested vehicle type for
  # the department, battery at least the minimum; checked at the start of use and at booking ONLY for now; 19 refused, 20 accepted;
  # forecasting is not MVP"), BR26 and Table 3.1 (horizon 30 days), BR17, BR5 (older than the limit = unknown), S4 (a cosmetic fault opens
  # a ticket without blocking), D-05 (current hub), ADR 0010 ("battery check at booking for future bookings rejected").
  # The generated PICT cases for the full matrix are in pict/; the scenarios below are the explicit boundary and control cases that PICT
  # does not replace. Each refusal has a CONTROL: the same request with the one fault removed is accepted.
  #
  # Refusal code for "no vehicle can serve the request for a reason other than time": VEHICLE_UNAVAILABLE (Jira WW-113, Product Spec UC2).
  # Horizon refusal: VALIDATION_FAILED on field "start" is WW-113's example; the official list of four codes has no horizon code, and
  # WW-113 says to adjust to the approved contract: @pending_po for the code only, the refusal itself is official (BR26).

  Background:
    Given the clock is fixed at "2026-12-14T09:00:00Z"
    And organization "Hospital da Ria" has the rules maximum duration 120, turnaround buffer 10, minimum battery 20 and booking horizon 30 days
    And department "Rehabilitation" of "Hospital da Ria" has a quota of 5
    And department "Rehabilitation" may not use vehicle type "CARGO_BIKE"
    And employee "marta" belongs to department "Rehabilitation"
    And hub "Outpatient Clinic" and hub "Main Building" belong to "Hospital da Ria"
    And organization "Câmara de Vale Verde" exists with hub "North Depot"
    And I am signed in as employee "marta"

  # --- Each condition that makes the ONLY vehicle at the hub unusable: refused; the control with the fault removed: accepted --------

  @TEST_WW-113 @AC6 @SCN_AC6_01 @critical
  Scenario Outline: The only vehicle at the hub is unusable for one reason: the request is refused and nothing is stored
    Given a vehicle "WW-TEST-3501" of type "<type>" that is <active> and in state "<state>" and <allocation> at hub "Outpatient Clinic" with battery 80
    When I book type "<type>" at hub "Outpatient Clinic" starting "2026-12-15T09:00:00Z" for 60 minutes
    Then the booking is refused with code "VEHICLE_UNAVAILABLE"
    And the committed state is identical to the state before the request

    Examples:
      | case                              | type          | active   | state       | allocation                                   |
            | inactive                          | ELECTRIC_BIKE | inactive | AVAILABLE   | allocated to "Hospital da Ria"               |
      | in maintenance                    | ELECTRIC_BIKE | active   | MAINTENANCE | allocated to "Hospital da Ria"               |
      | retired                           | ELECTRIC_BIKE | inactive | RETIRED     | allocated to "Hospital da Ria"               |
      | allocated to another organization | ELECTRIC_BIKE | active   | AVAILABLE   | allocated to "Câmara de Vale Verde"          |
      | not allocated to anyone           | ELECTRIC_BIKE | active   | AVAILABLE   | not allocated                                |

  @TEST_WW-113 @AC6 @SCN_AC6_02 @critical
  Scenario: Control: the same vehicle with the fault removed is assigned
    Given a vehicle "WW-TEST-3502" of type "ELECTRIC_BIKE" that is active and in state "AVAILABLE" and allocated to "Hospital da Ria" at hub "Outpatient Clinic" with battery 80
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T09:00:00Z" for 60 minutes
    Then the response status is 201
    And the booking is on vehicle "WW-TEST-3502"

  @TEST_WW-113 @AC6 @SCN_AC6_03 @critical
  Scenario Outline: An unusable vehicle is skipped, never assigned, when a usable one exists, even when the unusable one ranks higher
    # The unusable vehicle has the highest battery and no previous booking, so it would win BR20 if it were not filtered.
    Given a vehicle "WW-TEST-3503" of type "ELECTRIC_BIKE" that is <active> and in state "<state>" and <allocation> at hub "Outpatient Clinic" with battery 100
    And a vehicle "WW-TEST-3504" of type "ELECTRIC_BIKE" that is active and in state "AVAILABLE" and allocated to "Hospital da Ria" at hub "Outpatient Clinic" with battery 40
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T09:00:00Z" for 60 minutes
    Then the response status is 201
    And the booking is on vehicle "WW-TEST-3504"

    Examples:
      | active   | state       | allocation                          |
      | inactive | AVAILABLE   | allocated to "Hospital da Ria"      |
      | active   | MAINTENANCE | allocated to "Hospital da Ria"      |
      | inactive | RETIRED     | allocated to "Hospital da Ria"      |
      | active   | AVAILABLE   | allocated to "Câmara de Vale Verde" |
      | active   | AVAILABLE   | not allocated                       |

  @TEST_WW-113 @AC6 @SCN_AC6_04
  Scenario: A cosmetic (non-blocking) ticket does not make the vehicle unavailable; a blocking one does
    Given a vehicle "WW-TEST-3505" of type "ELECTRIC_BIKE" that is active and in state "AVAILABLE" and allocated to "Hospital da Ria" at hub "Outpatient Clinic" with battery 80
    And a non-blocking maintenance ticket is open on vehicle "WW-TEST-3505"
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T09:00:00Z" for 60 minutes
    Then the response status is 201
    Given a blocking maintenance ticket is opened on vehicle "WW-TEST-3505"
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-16T09:00:00Z" for 60 minutes
    Then the booking is refused with code "VEHICLE_UNAVAILABLE"

  @TEST_WW-113 @AC6 @SCN_AC6_05 @pending_po
  Scenario Outline: A vehicle with no current hub is not a candidate (in use or in transit)
    # D-05 (PR #80, recorded, unmerged) and RQ-06: no prediction of returns. ALT: the PO may allow a future booking on a vehicle that is
    # in use now and will be back before the start; today's official text says only "available".
    Given a vehicle "WW-TEST-3506" of type "ELECTRIC_BIKE" that is active and in state "<state>" and allocated to "Hospital da Ria" with no current hub, battery 80
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-16T09:00:00Z" for 60 minutes
    Then the booking is refused with code "VEHICLE_UNAVAILABLE"

    Examples:
      | state  |
      | IN_USE |

  @TEST_WW-113 @AC6 @SCN_AC6_06
  Scenario: A vehicle at another hub of the organization is not a candidate
    Given a vehicle "WW-TEST-3507" of type "ELECTRIC_BIKE" that is active and in state "AVAILABLE" and allocated to "Hospital da Ria" at hub "Main Building" with battery 80
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T09:00:00Z" for 60 minutes
    Then the booking is refused with code "VEHICLE_UNAVAILABLE"

  # --- Battery: checked only for "now"; 19 refused, 20 accepted (BR4) ---------------------------------------------------------

  @TEST_WW-113 @AC6 @SCN_AC6_07 @critical
  Scenario Outline: For an immediate booking the battery must be at least the minimum: 19 refused, 20 accepted
    Given a vehicle "WW-TEST-3508" of type "ELECTRIC_BIKE" that is active and in state "AVAILABLE" and allocated to "Hospital da Ria" at hub "Outpatient Clinic" with battery <battery>
    And the latest battery reading of vehicle "WW-TEST-3508" was observed at "2026-12-14T08:59:00Z"
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting now for 30 minutes
    Then <outcome>

    Examples:
      | battery | outcome                                                                                                              |
      | 0       | the booking is refused with code "VEHICLE_UNAVAILABLE" and the committed state is identical to the state before the request |
      | 19      | the booking is refused with code "VEHICLE_UNAVAILABLE" and the committed state is identical to the state before the request |
      | 20      | the response status is 201                                                                                           |
      | 21      | the response status is 201                                                                                           |
      | 100     | the response status is 201                                                                                           |

  @TEST_WW-113 @AC6 @SCN_AC6_08 @critical
  Scenario Outline: The minimum battery is the organization's rule, not a constant 20
    Given organization "Hospital da Ria" has the rules maximum duration 120, turnaround buffer 10, minimum battery <minimum> and booking horizon 30 days
    And a vehicle "WW-TEST-3509" of type "ELECTRIC_BIKE" that is active and in state "AVAILABLE" and allocated to "Hospital da Ria" at hub "Outpatient Clinic" with battery <battery>
    And the latest battery reading of vehicle "WW-TEST-3509" was observed at "2026-12-14T08:59:00Z"
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting now for 30 minutes
    Then <outcome>

    Examples:
      | minimum | battery | outcome                                           |
      | 30      | 29      | the booking is refused with code "VEHICLE_UNAVAILABLE" |
      | 30      | 30      | the response status is 201                        |
      | 10      | 19      | the response status is 201                        |

  @TEST_WW-113 @AC6 @SCN_AC6_09 @critical
  Scenario Outline: A low battery never refuses a FUTURE booking (BR4, ADR 0010: no forecast)
    Given a vehicle "WW-TEST-3510" of type "ELECTRIC_BIKE" that is active and in state "AVAILABLE" and allocated to "Hospital da Ria" at hub "Outpatient Clinic" with battery <battery>
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "<start>" for 30 minutes
    Then the response status is 201

    Examples:
      | battery | start                |
      | 19      | 2026-12-14T09:01:00Z |
      | 5       | 2026-12-15T09:00:00Z |
      | 0       | 2027-01-13T09:00:00Z |

  @TEST_WW-113 @AC6 @SCN_AC6_10 @critical
  Scenario: A vehicle below the minimum is skipped for "now" when another one is above it
    Given a vehicle "WW-TEST-3511" of type "ELECTRIC_BIKE" that is active and in state "AVAILABLE" and allocated to "Hospital da Ria" at hub "Outpatient Clinic" with battery 19
    And a vehicle "WW-TEST-3512" of type "ELECTRIC_BIKE" that is active and in state "AVAILABLE" and allocated to "Hospital da Ria" at hub "Outpatient Clinic" with battery 20
    And the latest battery reading of vehicle "WW-TEST-3511" was observed at "2026-12-14T08:59:00Z"
    And the latest battery reading of vehicle "WW-TEST-3512" was observed at "2026-12-14T08:59:00Z"
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting now for 30 minutes
    Then the response status is 201
    And the booking is on vehicle "WW-TEST-3512"

  @TEST_WW-113 @AC6 @SCN_AC6_11 @pending_po
  Scenario Outline: For "now", a missing or stale battery reading is treated as insufficient (conflict F-05)
    # CONFLICT: Product Spec Appendix B lists "when stale or unknown telemetry must prevent reservation or start" as an OPEN point;
    # D-02 (PR #80) decides the check at trip start (WW-87); Jira's decision update says WW-30 adds no stale requirement;
    # WW-45 scenario 2 and spec.md FR-007/RQ-16 extend D-02 to "now". Three readings, one oracle written (the spec.md one):
    # READING S (spec.md): unknown/stale => VEHICLE_UNAVAILABLE for "now".   READING J (Jira): not checked at booking => 201.
    # Do not approve until the PO chooses.
    Given a vehicle "WW-TEST-3513" of type "ELECTRIC_BIKE" that is active and in state "AVAILABLE" and allocated to "Hospital da Ria" at hub "Outpatient Clinic" with <reading>
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting now for 30 minutes
    Then the booking is refused with code "VEHICLE_UNAVAILABLE"

    Examples:
      | reading                                                                  |
      | no battery reading at all                                                |
      | battery 80 observed at "2026-12-14T07:00:00Z" (older than the stale limit) |

  # --- Horizon: start at most 30 days ahead (BR26) ------------------------------------------------------------------------

  @TEST_TBD-new-split-of-WW-113-1 @AC6 @SCN_AC6_12 @critical
  Scenario Outline: The start may be at most 30 days ahead: exactly 30 days is accepted, one second more is refused
    # Clock 2026-12-14T09:00:00Z + 30 days of 24 h = 2027-01-13T09:00:00Z (both readings agree in winter: no DST change in between).
    Given a vehicle "WW-TEST-3514" of type "ELECTRIC_BIKE" that is active and in state "AVAILABLE" and allocated to "Hospital da Ria" at hub "Outpatient Clinic" with battery 80
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "<start>" for 30 minutes
    Then <outcome>

    Examples:
      | start                | outcome                                                                                                  |
      | 2027-01-12T09:00:00Z | the response status is 201                                                                               |
      | 2027-01-13T08:59:59Z | the response status is 201                                                                               |
      | 2027-01-13T09:00:00Z | the response status is 201                                                                               |
      | 2027-01-13T09:00:01Z | the booking is refused with code "VALIDATION_FAILED" listing field "start" and nothing is stored         |
      | 2027-01-14T09:00:00Z | the booking is refused with code "VALIDATION_FAILED" listing field "start" and nothing is stored         |
      | 2027-01-13T10:00:00+01:00 | the response status is 201                                                                          |
      | 2027-01-13T10:00:01+01:00 | the booking is refused with code "VALIDATION_FAILED" listing field "start" and nothing is stored    |

  @TEST_TBD-new-split-of-WW-113-1 @AC6 @SCN_AC6_13 @pending_po
  Scenario: The horizon code is the one of the approved contract
    # WW-113: "The code for the horizon refusal must match the generated OpenAPI; adjust the example if the approved contract names it
    # differently". F-02: the official list of four refusal codes has none for the horizon. ALT: a dedicated code (for example
    # BOOKING_HORIZON) or MAX_DURATION-like naming. The refusal itself and the "nothing stored" part are not pending.
    Given a vehicle "WW-TEST-3515" of type "ELECTRIC_BIKE" that is active and in state "AVAILABLE" and allocated to "Hospital da Ria" at hub "Outpatient Clinic" with battery 80
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2027-01-14T09:00:00Z" for 30 minutes
    Then the response status is 422
    And the error code is "VALIDATION_FAILED"

  @TEST_TBD-new-split-of-WW-113-1 @AC6 @SCN_AC6_14 @pending_po
  Scenario: The 30 days are 720 elapsed hours across a daylight-saving change; the band between the two readings is not asserted
    # No official source says in which time zone "30 days" is counted (the organization has no time zone in the Product Spec).
    # Clock 2027-03-10T12:00:00Z. 720 elapsed hours = 2027-04-09T12:00:00Z. 30 calendar days in Europe/Lisbon (+1 h from 28 Mar) =
    # 2027-04-09T11:00:00Z. The two instants differ by one hour; start values in between are NOT asserted (finding F-12).
    Given the clock is fixed at "2027-03-10T12:00:00Z"
    And a vehicle "WW-TEST-3516" of type "ELECTRIC_BIKE" that is active and in state "AVAILABLE" and allocated to "Hospital da Ria" at hub "Outpatient Clinic" with battery 80
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2027-04-09T10:59:59Z" for 30 minutes
    Then the response status is 201
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2027-04-09T12:00:01Z" for 30 minutes
    Then the booking is refused with code "VALIDATION_FAILED"

  @TEST_TBD-new-split-of-WW-113-1 @AC6 @SCN_AC6_15 @pending_po
  Scenario Outline: Past starts are refused and immediate or minimum-lead starts follow the clock reference
    # Official: "now or a date and time up to 30 days ahead" (UC2) implies no past start; no source gives a tolerance for a form submitted
    # a few seconds after the chosen minute (F-06). Expected values hold for a zero tolerance; ALT: a grace of n seconds.
    Given a vehicle "WW-TEST-3517" of type "ELECTRIC_BIKE" that is active and in state "AVAILABLE" and allocated to "Hospital da Ria" at hub "Outpatient Clinic" with battery 80
    And the latest battery reading of vehicle "WW-TEST-3517" was observed at "2026-12-14T08:59:00Z"
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "<start>" for 30 minutes
    Then <outcome>

    Examples:
      | start                | outcome                                                                          |
      | 2026-12-14T08:59:59Z | the booking is refused with code "VALIDATION_FAILED" listing field "start"      |
      | 2026-12-13T09:00:00Z | the booking is refused with code "VALIDATION_FAILED" listing field "start"      |
      | 2026-12-14T09:00:00Z | the response status is 201                                                       |
      | 2026-12-14T09:00:01Z | the booking is refused with code "VALIDATION_FAILED" listing field "start"    |

  @TEST_WW-113 @AC6 @SCN_AC6_19
  Scenario: A request using now remains immediate
    Given the request reference instant is fixed at "2026-12-14T09:00:00Z"
    And an eligible vehicle has a fresh battery at the configured minimum
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "now" for 30 minutes
    Then the response status is 201

  @TEST_WW-113 @AC6 @SCN_AC6_20
  Scenario: An explicit start equal to the request reference is immediate
    Given the request reference instant is fixed at "2026-12-14T09:00:00Z"
    And an eligible vehicle has a fresh battery below the configured minimum
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-14T09:00:00Z" for 30 minutes
    Then the booking is refused with code "VEHICLE_UNAVAILABLE"

  @TEST_WW-113 @AC6 @SCN_AC6_21
  Scenario Outline: Future starts need at least five minutes of lead
    Given the request reference instant is fixed at "2026-12-14T09:00:00Z"
    And an eligible vehicle has no battery reading
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "<start>" for 30 minutes
    Then <outcome>
    Examples:
      | start                | outcome                                                                      |
      | 2026-12-14T09:00:01Z | the booking is refused with code "VALIDATION_FAILED" listing field "start" |
      | 2026-12-14T09:04:59Z | the booking is refused with code "VALIDATION_FAILED" listing field "start" |
      | 2026-12-14T09:05:00Z | the response status is 201                                                    |
      | 2026-12-14T09:05:01Z | the response status is 201                                                    |

  @TEST_TBD-new-split-of-WW-45-3 @AC6 @SCN_AC6_16 @critical
  Scenario Outline: An offset keeps the real instant; a request without an offset is refused
    Given a vehicle "WW-TEST-3518" of type "ELECTRIC_BIKE" that is active and in state "AVAILABLE" and allocated to "Hospital da Ria" at hub "Outpatient Clinic" with battery 80
    And the server JVM and the database session run in the time zone "<zone>"
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "<start>" for 60 minutes
    Then <outcome>

    # WW-45 scenario 6 (no atomic Test exists): the stored start must be the instant, whatever the zone of the JVM and of the session.
    Examples:
      | zone                | start                       | outcome                                                                                         |
      | UTC                 | 2026-12-15T14:00:00+01:00   | the booking is created, stored start is "2026-12-15T13:00:00Z", end "2026-12-15T14:00:00Z"       |
      | America/Sao_Paulo   | 2026-12-15T14:00:00+01:00   | the booking is created, stored start is "2026-12-15T13:00:00Z", end "2026-12-15T14:00:00Z"       |
      | Asia/Kolkata        | 2026-12-15T14:00:00-05:00   | the booking is created, stored start is "2026-12-15T19:00:00Z", end "2026-12-15T20:00:00Z"       |
      | Pacific/Auckland    | 2026-12-15T14:00:00+05:45   | the booking is created, stored start is "2026-12-15T08:15:00Z", end "2026-12-15T09:15:00Z"       |
      | UTC                 | 2026-12-15T14:00:00         | the booking is refused with code "VALIDATION_FAILED" listing field "start"                       |
      | Europe/Lisbon       | 2026-12-15T14:00:00Z        | the booking is created, stored start is "2026-12-15T14:00:00Z", end "2026-12-15T15:00:00Z"       |

  @TEST_WW-113 @AC6 @SCN_AC6_17 @pending_po
  Scenario: With several faults at once the refusal is one of the codes that apply (precedence is not official)
    Given a vehicle "WW-TEST-3519" of type "ELECTRIC_BIKE" that is inactive and in state "AVAILABLE" and allocated to "Hospital da Ria" at hub "Outpatient Clinic" with battery 80
    And department "Rehabilitation" of "Hospital da Ria" has a quota of 0
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T09:00:00Z" for 60 minutes
    Then the error code is one of "QUOTA_EXCEEDED, VEHICLE_UNAVAILABLE"
    And the committed state is identical to the state before the request
    # ALT: pin QUOTA_EXCEEDED if the PO adopts the order of spec.md FR-014 (quota before vehicles).

  @TEST_WW-113 @AC6 @SCN_AC6_18 @pict
  Scenario: The generated PICT cases are run as parameterised API tests against the expected-outcome rule
    Given the model "pict/wm30-refusal-matrix.pict" and its generated pairwise cases and the 3-way submodels
    When each generated case is built as a fixture and requested
    Then the outcome equals the value given by "pict/expected-outcome-rule.md" for that case (exact code for one fault, one of the codes for several, 201 and the allowed vehicle for none)
    And every refusal leaves the committed state identical to the state before the request
    And the covered feasible pairs divided by the feasible pairs is reported and equals 100 %
