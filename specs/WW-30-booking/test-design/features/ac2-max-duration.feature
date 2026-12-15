# QA design approval reported by the PO. Designed only; not executed or imported to Xray.
@REQ_WW-30
Feature: Maximum duration is accepted, one minute longer is refused (AC2, WW-109)

  # Independent test design, 2026-12-13. Status: design approval reported by the PO; NOT executed or imported to Xray.
  # Derived from: Jira WW-30 AC2, WW-109; Product Spec BR3 and Table 3.1 ("equal accepted, +1 min refused", per organization);
  # BR8 (immediate use is bounded by the same maximum). Tags and fixture F30: see ac1-create-booking.feature.
  # The HTTP status of MAX_DURATION is not official (XD-14 wording vs the proposed 422): scenarios assert the code and a 4xx class;
  # one @pending_po scenario pins the status.

  Background:
    Given the clock is fixed at "2026-12-14T09:00:00Z"
    And organization "Hospital da Ria" has the rules maximum duration 120, turnaround buffer 10, minimum battery 20 and booking horizon 30 days
    And department "Rehabilitation" of "Hospital da Ria" has a quota of 5
    And employee "marta" belongs to department "Rehabilitation"
    And hub "Outpatient Clinic" belongs to "Hospital da Ria"
    And an active vehicle "WW-TEST-3101" of type "ELECTRIC_BIKE" allocated to "Hospital da Ria" is "AVAILABLE" at hub "Outpatient Clinic" with battery 80
    And an active vehicle "WW-TEST-3102" of type "ELECTRIC_BIKE" allocated to "Hospital da Ria" is "AVAILABLE" at hub "Outpatient Clinic" with battery 80
    And I am signed in as employee "marta"

  @TEST_WW-109 @AC2 @SCN_AC2_01 @critical
  Scenario Outline: The maximum duration is accepted, one minute longer is refused and nothing is stored
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T14:00:00Z" for <minutes> minutes
    Then <outcome>

    Examples:
      | minutes | outcome                                                                                                                                  |
      | 1       | the response status is 201                                                                                                               |
      | 60      | the response status is 201                                                                                                               |
      | 119     | the response status is 201                                                                                                               |
      | 120     | the response status is 201                                                                                                               |
      | 121     | the booking is refused with code "MAX_DURATION" and the committed state is identical to the state before the request                     |
      | 122     | the booking is refused with code "MAX_DURATION" and the committed state is identical to the state before the request                     |
      | 1440    | the booking is refused with code "MAX_DURATION" and the committed state is identical to the state before the request                     |

  @TEST_WW-109 @AC2 @SCN_AC2_02 @critical
  Scenario: A booking of exactly 120 minutes ends exactly 120 minutes after its start
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T14:00:00Z" for 120 minutes
    Then the response status is 201
    And the booking starts "2026-12-15T14:00:00Z" and ends "2026-12-15T16:00:00Z"

  @TEST_WW-109 @AC2 @SCN_AC2_03 @critical
  Scenario Outline: The maximum is a per-organization rule, not a constant
    Given organization "Câmara de Vale Verde" has the rules maximum duration <max>, turnaround buffer 10, minimum battery 20 and booking horizon 30 days
    And department "Operations" of "Câmara de Vale Verde" has a quota of 5
    And employee "rui.vv" belongs to department "Operations"
    And hub "North Depot" belongs to "Câmara de Vale Verde"
    And an active vehicle "WW-TEST-3103" of type "ELECTRIC_BIKE" allocated to "Câmara de Vale Verde" is "AVAILABLE" at hub "North Depot" with battery 80
    And I am signed in as employee "rui.vv"
    When I book type "ELECTRIC_BIKE" at hub "North Depot" starting "2026-12-15T14:00:00Z" for <minutes> minutes
    Then <outcome>

    # Values 60, 90 and 180 differ from the default so that a hard-coded 120 fails some row. Ranges allowed by the PO are open (XD-21):
    # these three are used only if technical validation accepts them.
    Examples:
      | max | minutes | outcome                                                  |
      | 60  | 60      | the response status is 201                               |
      | 60  | 61      | the booking is refused with code "MAX_DURATION"          |
      | 90  | 90      | the response status is 201                               |
      | 90  | 91      | the booking is refused with code "MAX_DURATION"          |
      | 180 | 180     | the response status is 201                               |
      | 180 | 181     | the booking is refused with code "MAX_DURATION"          |

  @TEST_WW-109 @AC2 @SCN_AC2_04
  Scenario: Another organization's maximum never applies to me
    Given organization "Câmara de Vale Verde" has the rules maximum duration 60, turnaround buffer 10, minimum battery 20 and booking horizon 30 days
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T14:00:00Z" for 120 minutes
    Then the response status is 201

  @TEST_WW-109 @AC2 @SCN_AC2_05
  Scenario: An immediate booking obeys the same maximum (BR8)
    Given the latest battery reading of vehicle "WW-TEST-3101" was observed at "2026-12-14T08:59:00Z"
    And the latest battery reading of vehicle "WW-TEST-3102" was observed at "2026-12-14T08:59:00Z"
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting now for 120 minutes
    Then the response status is 201
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting now for 121 minutes
    Then the booking is refused with code "MAX_DURATION"

  @TEST_WW-109 @AC2 @SCN_AC2_06 @needs_fixture
  Scenario: Lowering the maximum keeps the earlier booking and blocks only longer new ones
    Given the organization "Hospital da Ria" maximum duration was 120 when "marta" booked 120 minutes from "2026-12-15T14:00:00Z" successfully
    When the maximum duration of "Hospital da Ria" is changed to 90
    Then my bookings still contain that booking of 120 minutes
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-16T14:00:00Z" for 91 minutes
    Then the booking is refused with code "MAX_DURATION"
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-16T14:00:00Z" for 90 minutes
    Then the response status is 201

  @TEST_TBD-new-split-of-WW-45-3 @AC2 @SCN_AC2_07 @critical
  Scenario Outline: The duration is elapsed minutes, also across a daylight-saving change
    # Europe/Lisbon changes on 2027-03-28 at 01:00 UTC (clocks 01:00 -> 02:00) and on 2027-10-31 at 01:00 UTC (02:00 -> 01:00).
    # The Product Spec gives the maximum in minutes of a booking, not wall-clock hours; the stored interval is instants.
    # Trap for an implementation using local date-times: 2027-03-28T00:30Z + 120 min is 03:30 local (180 wall-clock minutes);
    # the oracle below uses instants only.
    Given the clock is fixed at "<clock>"
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "<start>" for <minutes> minutes
    Then <outcome>

    Examples:
      | clock                | start                | minutes | outcome                                                                                       |
      | 2027-03-25T09:00:00Z | 2027-03-28T00:30:00Z | 120     | the booking is created and ends "2027-03-28T02:30:00Z"                                        |
      | 2027-03-25T09:00:00Z | 2027-03-28T00:30:00Z | 121     | the booking is refused with code "MAX_DURATION"                                               |
      | 2027-10-28T09:00:00Z | 2027-10-31T00:30:00Z | 120     | the booking is created and ends "2027-10-31T02:30:00Z"                                        |
      | 2027-10-28T09:00:00Z | 2027-10-31T00:30:00Z | 121     | the booking is refused with code "MAX_DURATION"                                               |

  @TEST_WW-109 @AC2 @SCN_AC2_08 @pending_po
  Scenario: A refusal for the maximum is a client error with the code MAX_DURATION and a stable status
    # RQ-02 / XD-14: XD-14 says "422 only VALIDATION_FAILED, 409 state-dependent refusals"; the proposed contract says 422 for MAX_DURATION.
    # ALT: status 409. The oracle cannot be approved until the register states one.
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T14:00:00Z" for 121 minutes
    Then the response status is 422
    And the error code is "MAX_DURATION"
    And the response content type is "application/problem+json"
    And the problem detail is not empty and mentions neither a stack trace nor a table name

  @TEST_WW-109 @AC2 @SCN_AC2_09 @pending_po
  Scenario: With several faults at once the refusal is one of the codes that apply and nothing is stored
    # Precedence between MAX_DURATION and a quota refusal is not defined by any official source (spec.md FR-014 proposes MAX_DURATION first).
    # ALT: pin MAX_DURATION once the PO fixes the order.
    Given department "Rehabilitation" of "Hospital da Ria" has a quota of 1
    And a confirmed booking of "joao" of department "Rehabilitation" on vehicle "WW-TEST-3101" from "2026-12-15T14:00:00Z" to "2026-12-15T15:00:00Z"
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T14:30:00Z" for 121 minutes
    Then the error code is one of "MAX_DURATION, QUOTA_EXCEEDED"
    And the committed state is identical to the state before the request

  @TEST_WW-109 @AC2 @SCN_AC2_10 @pending_po
  Scenario: A refusal for the maximum proposes no alternative start or hub
    # Moving the start or the hub cannot make a too-long booking valid; AC7 speaks of "next free time or another hub" for refusals
    # caused by availability. ALT: the PO may want a hint "reduce to N minutes" (not an alternative start).
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T14:00:00Z" for 121 minutes
    Then the refusal carries no alternative start and no alternative hub
