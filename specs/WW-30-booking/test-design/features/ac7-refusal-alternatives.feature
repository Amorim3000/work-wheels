# Draft / Pending independent approval. Designed only; not executed, not approved.
@REQ_WW-30
Feature: A refused booking proposes the next free start or another hub (AC7, WW-114)

  # Independent test design, 2026-12-13. Status: designed, NOT executed, NOT approved. Draft / Pending independent approval.
  # Derived from: Jira WW-30 AC7, WW-114; Product Spec UC2 ("alternative start or hub proposed"), S2 ("refused with QUOTA_EXCEEDED and the
  # system proposes the next free slot"), BR22 (buffer included in the next free start), §5.2 (refusal codes).
  # The body shape of "alternatives" and the search algorithm belong to WW-29 (finding F-08). The oracles below depend on MEANING only:
  #   A1 (feasibility)  booking the proposed start/hub, same type and duration, is accepted if nothing else changed;
  #   A2 (minimality)   no earlier start at the same hub is feasible (on the minute grid used by the fixture);
  #   A3 (advice)       an alternative reserves nothing;
  #   A4 (tenancy)      only hubs of the caller's organization and only eligible vehicles are proposed.
  # Field names "nextFreeStart" / "otherHubs" follow the proposed contract and are @contract_proposal; the hub names are asserted by name.
  # Refusal code of a time-blocked vehicle: OVERLAP (Product Spec) or VEHICLE_UNAVAILABLE (WW-114): written "a vehicle code" (RQ-01).

  Background:
    Given the clock is fixed at "2026-12-14T09:00:00Z"
    And organization "Hospital da Ria" has the rules maximum duration 120, turnaround buffer 10, minimum battery 20 and booking horizon 30 days
    And department "Rehabilitation" of "Hospital da Ria" has a quota of 5
    And employee "marta" and employee "joao" belong to department "Rehabilitation"
    And hub "Outpatient Clinic" and hub "Main Building" belong to "Hospital da Ria"
    And I am signed in as employee "marta"

  @TEST_WW-114 @AC7 @SCN_AC7_01 @contract_proposal @pending_po
  Scenario: All e-bikes of the hub are booked until 15:00, one is free elsewhere: the refusal proposes 15:10 here and the other hub at 14:00
    # Data of WW-114.
    Given an active vehicle "WW-TEST-3601" of type "ELECTRIC_BIKE" allocated to "Hospital da Ria" is "AVAILABLE" at hub "Outpatient Clinic" with battery 80
    And an active vehicle "WW-TEST-3602" of type "ELECTRIC_BIKE" allocated to "Hospital da Ria" is "AVAILABLE" at hub "Outpatient Clinic" with battery 80
    And an active vehicle "WW-TEST-3603" of type "ELECTRIC_BIKE" allocated to "Hospital da Ria" is "AVAILABLE" at hub "Main Building" with battery 80
    And a confirmed booking of "joao" of department "Rehabilitation" on vehicle "WW-TEST-3601" from "2026-12-15T13:00:00Z" to "2026-12-15T15:00:00Z"
    And a confirmed booking of "joao" of department "Rehabilitation" on vehicle "WW-TEST-3602" from "2026-12-15T13:00:00Z" to "2026-12-15T15:00:00Z"
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T14:00:00Z" for 60 minutes
    Then the booking is refused with a vehicle code
    And the refusal proposes the next start "2026-12-15T15:10:00Z" at hub "Outpatient Clinic"
    And the refusal proposes hub "Main Building" at start "2026-12-15T14:00:00Z"
    And the committed state is identical to the state before the request
    # ALT: WW-114 expects VEHICLE_UNAVAILABLE for the code (F-01); the proposals are the same under both readings.

  @TEST_WW-114 @AC7 @SCN_AC7_02 @contract_proposal
  Scenario Outline: The proposed next start includes the organization's buffer
    Given organization "Hospital da Ria" has the rules maximum duration 120, turnaround buffer <buffer>, minimum battery 20 and booking horizon 30 days
    And an active vehicle "WW-TEST-3604" of type "ELECTRIC_BIKE" allocated to "Hospital da Ria" is "AVAILABLE" at hub "Outpatient Clinic" with battery 80
    And a confirmed booking of "joao" of department "Rehabilitation" on vehicle "WW-TEST-3604" from "2026-12-15T13:00:00Z" to "2026-12-15T15:00:00Z", accepted under the same buffer <buffer>
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T14:00:00Z" for 60 minutes
    Then the refusal proposes the next start "<next>" at hub "Outpatient Clinic"

    Examples:
      | buffer | next                 |
      | 10     | 2026-12-15T15:10:00Z |
      | 15     | 2026-12-15T15:15:00Z |
      | 5      | 2026-12-15T15:05:00Z |

  @TEST_WW-114 @AC7 @SCN_AC7_03 @contract_proposal
  Scenario: The proposed start is the earliest across the vehicles of the hub
    Given an active vehicle "WW-TEST-3605" of type "ELECTRIC_BIKE" allocated to "Hospital da Ria" is "AVAILABLE" at hub "Outpatient Clinic" with battery 80
    And an active vehicle "WW-TEST-3606" of type "ELECTRIC_BIKE" allocated to "Hospital da Ria" is "AVAILABLE" at hub "Outpatient Clinic" with battery 80
    And a confirmed booking of "joao" of department "Rehabilitation" on vehicle "WW-TEST-3605" from "2026-12-15T13:00:00Z" to "2026-12-15T15:00:00Z"
    And a confirmed booking of "joao" of department "Rehabilitation" on vehicle "WW-TEST-3606" from "2026-12-15T13:00:00Z" to "2026-12-15T14:30:00Z"
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T14:00:00Z" for 60 minutes
    Then the refusal proposes the next start "2026-12-15T14:40:00Z" at hub "Outpatient Clinic"

  @TEST_WW-114 @AC7 @SCN_AC7_04 @contract_proposal
  Scenario: Booking the proposed start is accepted and the minute before it is still refused (feasibility and minimality)
    Given an active vehicle "WW-TEST-3607" of type "ELECTRIC_BIKE" allocated to "Hospital da Ria" is "AVAILABLE" at hub "Outpatient Clinic" with battery 80
    And a confirmed booking of "joao" of department "Rehabilitation" on vehicle "WW-TEST-3607" from "2026-12-15T13:00:00Z" to "2026-12-15T15:00:00Z"
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T14:00:00Z" for 60 minutes
    Then the refusal proposes the next start "2026-12-15T15:10:00Z" at hub "Outpatient Clinic"
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T15:09:00Z" for 60 minutes
    Then the booking is refused with a vehicle code
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T15:10:00Z" for 60 minutes
    Then the response status is 201

  @TEST_WW-114 @AC7 @SCN_AC7_05 @contract_proposal @pending_afonso
  Scenario Outline: A quota refusal proposes the earliest start where BOTH quota and a vehicle are free, and no other hub
    # Quota 2. B1 10:00-11:00 on V1, B2 10:00-11:30 on V2. Request 10:30-11:30 (60 min) is refused for quota.
    # At 11:00 B1 is over (quota usage 1 + request = 2: accepted by quota). V1 is blocked by its buffer until 11:10.
    # The granularity of the search (minute) is a WW-29 matter: F-08. Expected values assume a one-minute grid.
    Given department "Rehabilitation" of "Hospital da Ria" has a quota of 2
    And an active vehicle "WW-TEST-3608" of type "ELECTRIC_BIKE" allocated to "Hospital da Ria" is "AVAILABLE" at hub "Outpatient Clinic" with battery 80
    And an active vehicle "WW-TEST-3609" of type "ELECTRIC_BIKE" allocated to "Hospital da Ria" is "AVAILABLE" at hub "Outpatient Clinic" with battery 80
    And <third vehicle>
    And a confirmed booking of "joao" of department "Rehabilitation" on vehicle "WW-TEST-3608" from "2026-12-15T10:00:00Z" to "2026-12-15T11:00:00Z"
    And a confirmed booking of "joao" of department "Rehabilitation" on vehicle "WW-TEST-3609" from "2026-12-15T10:00:00Z" to "2026-12-15T11:30:00Z"
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T10:30:00Z" for 60 minutes
    Then the booking is refused with code "QUOTA_EXCEEDED"
    And the refusal proposes the next start "<next>" at hub "Outpatient Clinic"
    And the refusal proposes no other hub

    Examples:
      | third vehicle                                                                                                                       | next                 |
      | an active vehicle "WW-TEST-3610" of type "ELECTRIC_BIKE" allocated to "Hospital da Ria" is "AVAILABLE" at hub "Outpatient Clinic" with battery 80 | 2026-12-15T11:00:00Z |
      | no third vehicle exists                                                                                                             | 2026-12-15T11:10:00Z |

  @TEST_WW-114 @AC7 @SCN_AC7_06 @contract_proposal
  Scenario: Nothing is found within the horizon: the refusal is unchanged and the alternatives are empty
    Given an active vehicle "WW-TEST-3611" of type "ELECTRIC_BIKE" that is inactive and in state "AVAILABLE" and allocated to "Hospital da Ria" at hub "Outpatient Clinic" with battery 80
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T14:00:00Z" for 60 minutes
    Then the booking is refused with code "VEHICLE_UNAVAILABLE"
    And the refusal proposes no next start and no other hub
    And the response status is 409

  @TEST_WW-114 @AC7 @SCN_AC7_07 @contract_proposal
  Scenario: An alternative reserves nothing: someone else can take the proposed slot and the proposal does not appear as a booking
    Given an active vehicle "WW-TEST-3612" of type "ELECTRIC_BIKE" allocated to "Hospital da Ria" is "AVAILABLE" at hub "Outpatient Clinic" with battery 80
    And a confirmed booking of "joao" of department "Rehabilitation" on vehicle "WW-TEST-3612" from "2026-12-15T13:00:00Z" to "2026-12-15T15:00:00Z"
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T14:00:00Z" for 60 minutes
    Then the refusal proposes the next start "2026-12-15T15:10:00Z" at hub "Outpatient Clinic"
    And my bookings are empty
    When employee "joao" books type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T15:10:00Z" for 60 minutes
    Then the response status is 201
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T15:10:00Z" for 60 minutes
    Then the booking is refused with a vehicle code

  @TEST_WW-114 @AC7 @SCN_AC7_08 @contract_proposal
  Scenario Outline: Other hubs are proposed only when they can really serve the request: same organization, eligible type, free, usable
    Given an active vehicle "WW-TEST-3613" of type "ELECTRIC_BIKE" allocated to "Hospital da Ria" is "AVAILABLE" at hub "Outpatient Clinic" with battery 80
    And a confirmed booking of "joao" of department "Rehabilitation" on vehicle "WW-TEST-3613" from "2026-12-15T13:00:00Z" to "2026-12-15T15:00:00Z"
    And a vehicle "WW-TEST-3614" of type "<type>" that is <active> and in state "<state>" and <allocation> at hub "Main Building" with battery 80
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T14:00:00Z" for 60 minutes
    Then the refusal proposes no other hub

    Examples:
      | type          | active   | state       | allocation                          |
      | CARGO_BIKE    | active   | AVAILABLE   | allocated to "Hospital da Ria"      |
      | ELECTRIC_BIKE | inactive | AVAILABLE   | allocated to "Hospital da Ria"      |
      | ELECTRIC_BIKE | active   | MAINTENANCE | allocated to "Hospital da Ria"      |
      | ELECTRIC_BIKE | active   | AVAILABLE   | allocated to "Câmara de Vale Verde" |

  @TEST_WW-114 @AC7 @SCN_AC7_09 @contract_proposal @isolation
  Scenario: A hub of another organization is never proposed, even when it has free vehicles
    Given organization "Câmara de Vale Verde" exists with hub "North Depot" holding an active free vehicle "WW-TEST-3615" of type "ELECTRIC_BIKE" allocated to "Câmara de Vale Verde" with battery 90
    And an active vehicle "WW-TEST-3616" of type "ELECTRIC_BIKE" allocated to "Hospital da Ria" is "AVAILABLE" at hub "Outpatient Clinic" with battery 80
    And a confirmed booking of "joao" of department "Rehabilitation" on vehicle "WW-TEST-3616" from "2026-12-15T13:00:00Z" to "2026-12-15T15:00:00Z"
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T14:00:00Z" for 60 minutes
    Then the refusal body contains neither "North Depot" nor "Câmara de Vale Verde" nor the id of that hub

  @TEST_WW-114 @AC7 @SCN_AC7_10 @contract_proposal @pending_po
  Scenario Outline: Refusals that cannot be cured by a different time or hub carry no alternative
    # Jira AC7 says "When a booking is refused, the user gets the reason and the next free time or another hub"; for these refusals no
    # time or hub helps. ALT: PO may want the sentence to apply literally with an empty proposal.
    Given an active vehicle "WW-TEST-3617" of type "ELECTRIC_BIKE" allocated to "Hospital da Ria" is "AVAILABLE" at hub "Outpatient Clinic" with battery 80
    When I send the booking request <request>
    Then the booking is refused with code "<code>"
    And the refusal proposes no next start and no other hub

    Examples:
      | request                                                              | code              |
      | for 121 minutes starting "2026-12-15T14:00:00Z" at "Outpatient Clinic" | MAX_DURATION      |
      | for 30 minutes starting "2027-02-01T14:00:00Z" at "Outpatient Clinic"  | VALIDATION_FAILED |

  @TEST_WW-114 @AC7 @SCN_AC7_11 @contract_proposal @pending_afonso
  Scenario: The booking and the availability search answer consistently for the same hub, type, start and duration
    # Metamorphic relation MR-11: WW-29 and WW-30 share the availability query (Jira). Needs WW-29.
    Given an active vehicle "WW-TEST-3618" of type "ELECTRIC_BIKE" allocated to "Hospital da Ria" is "AVAILABLE" at hub "Outpatient Clinic" with battery 80
    And a confirmed booking of "joao" of department "Rehabilitation" on vehicle "WW-TEST-3618" from "2026-12-15T13:00:00Z" to "2026-12-15T15:00:00Z"
    When I search availability at hub "Outpatient Clinic" for type "ELECTRIC_BIKE" starting "2026-12-15T14:00:00Z" for 60 minutes
    Then the search shows no vehicle
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T14:00:00Z" for 60 minutes
    Then the booking is refused with a vehicle code
    When I search availability at hub "Outpatient Clinic" for type "ELECTRIC_BIKE" starting "2026-12-15T15:10:00Z" for 60 minutes
    Then the search shows one vehicle
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T15:10:00Z" for 60 minutes
    Then the response status is 201

  @TEST_WW-114 @AC7 @SCN_AC7_12 @contract_proposal @pending_po
  Scenario: A failure of the alternatives search never changes the refusal
    # Proposed FR-009 (spec.md): "The refusal never fails because the search failed". The OFFICIAL requirement is that a refusal gives the
    # reason; failing to compute a proposal must not turn a business refusal into a server error.
    Given an active vehicle "WW-TEST-3619" of type "ELECTRIC_BIKE" allocated to "Hospital da Ria" is "AVAILABLE" at hub "Outpatient Clinic" with battery 80
    And a confirmed booking of "joao" of department "Rehabilitation" on vehicle "WW-TEST-3619" from "2026-12-15T13:00:00Z" to "2026-12-15T15:00:00Z"
    And the availability search used for proposals is made to fail
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T14:00:00Z" for 60 minutes
    Then the booking is refused with a vehicle code
    And the response status is 409
    And the refusal proposes no next start and no other hub
    And the committed state is identical to the state before the request

  @TEST_WW-114 @AC7 @SCN_AC7_13
  Scenario: The reason is readable and does not leak internals
    Given an active vehicle "WW-TEST-3620" of type "ELECTRIC_BIKE" allocated to "Hospital da Ria" is "AVAILABLE" at hub "Outpatient Clinic" with battery 80
    And a confirmed booking of "joao" of department "Rehabilitation" on vehicle "WW-TEST-3620" from "2026-12-15T13:00:00Z" to "2026-12-15T15:00:00Z"
    When I book type "ELECTRIC_BIKE" at hub "Outpatient Clinic" starting "2026-12-15T14:00:00Z" for 60 minutes
    Then the response content type is "application/problem+json"
    And the problem has a non-empty title and a non-empty detail
    And the problem contains no stack trace, SQL, constraint name, table name, identifier of another user or organization
