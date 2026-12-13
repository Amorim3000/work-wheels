# Independent test design for WW-29: agreement between the search result and the booking-time check (consistency, ADVISORY only).
# Status: designed, never executed. Draft / Pending independent approval.
# Oracle (independent of any implementation): Product Specification BR1/BR2/BR4/BR20/BR22/BR26 and S1/S2, ADR 0010, Jira WW-29 AC1 ("vehicles they could actually book").
# Statement: for ANY committed database state and request with NO concurrent change, the search lists at least one vehicle exactly when the booking is accepted; the vehicle the booking
# assigns is the first of the search's ordered list (BR20). Under concurrent change the search guarantees NOTHING (advice, not a reservation): only the safety invariant
# "never two bookings on overlapping buffered intervals of one vehicle" is asserted on committed data.
# The booking side is WW-30 (oracles WW-108..WW-115). Where WW-30's own boundary is the oracle this file reuses the same numbers.
@REQ_WW-29 @REQ_WW-30
Feature: Search and booking agree on what "available" means, and the search never promises (WW-29)

  Background:
    Given the clock is fixed at "2026-12-14T09:00:00Z"
    And the organization "Hospital da Ria" has the default rules of use
    And the department "Rehabilitation" may use "ELECTRIC_BIKE" and has an effective quota of 10
    And I am signed in as the employee "Marta" of the department "Rehabilitation"

  @REQ_WW-29 @REQ_WW-30 @critical @TEST_TBD-new-split-of-WW-44-AGREEMENT
  Scenario Outline: With no concurrent change, the booking is accepted if and only if the search lists a vehicle
    Given the hub "Outpatient Clinic" with one ELECTRIC_BIKE "EB-1" in the state "<state>", <activity>, battery <battery>, <reading>
    And "EB-1" has a CONFIRMED booking from "<b start>" to "<b end>"
    When I search the hub "Outpatient Clinic", type "ELECTRIC_BIKE", start "<start>", duration <minutes> minutes
    And I then request the booking with the same hub, type, start and duration
    Then the search lists <listed> vehicle
    And the booking is <booked>

    Examples:
      | state       | activity | battery | reading          | b start              | b end                | start                | minutes | listed | booked   |
      | AVAILABLE   | active   | 80      | fresh            | 2026-12-15T10:00:00Z | 2026-12-15T11:00:00Z | 2026-12-15T11:09:00Z | 30      | 0      | refused  |
      | AVAILABLE   | active   | 80      | fresh            | 2026-12-15T10:00:00Z | 2026-12-15T11:00:00Z | 2026-12-15T11:10:00Z | 30      | 1      | accepted |
      | AVAILABLE   | active   | 80      | fresh            | 2026-12-15T12:00:00Z | 2026-12-15T13:00:00Z | 2026-12-15T11:10:00Z | 40      | 1      | accepted |
      | AVAILABLE   | active   | 80      | fresh            | 2026-12-15T12:00:00Z | 2026-12-15T13:00:00Z | 2026-12-15T11:10:00Z | 41      | 0      | refused  |
      | AVAILABLE   | active   | 80      | fresh            | 2026-12-15T10:00:00Z | 2026-12-15T11:00:00Z | 2026-12-15T10:30:00Z | 30      | 0      | refused  |
      | MAINTENANCE | active   | 80      | fresh            | 2026-12-15T10:00:00Z | 2026-12-15T11:00:00Z | 2026-12-15T14:00:00Z | 60      | 0      | refused  |
      | AVAILABLE   | inactive | 80      | fresh            | 2026-12-15T10:00:00Z | 2026-12-15T11:00:00Z | 2026-12-15T14:00:00Z | 60      | 0      | refused  |
      | AVAILABLE   | active   | 19      | fresh            | 2026-12-15T10:00:00Z | 2026-12-15T11:00:00Z | now                  | 60      | 0      | refused  |
      | AVAILABLE   | active   | 20      | fresh            | 2026-12-15T10:00:00Z | 2026-12-15T11:00:00Z | now                  | 60      | 1      | accepted |
      | AVAILABLE   | active   | 19      | fresh            | 2026-12-15T10:00:00Z | 2026-12-15T11:00:00Z | 2026-12-15T14:00:00Z | 60      | 1      | accepted |
      | AVAILABLE   | active   | 70      | older than limit | 2026-12-15T10:00:00Z | 2026-12-15T11:00:00Z | now                  | 60      | 0      | refused  |

  @REQ_WW-29 @REQ_WW-30 @critical @pending_po @TEST_TBD-new-split-of-WW-44-AGREEMENT
  # The stale/unknown battery for a FUTURE start: the search lists with "battery unknown" (AC3); WW-30 must accept it, since BR4 forecasts nothing. If the PO rules otherwise (RQ-02/RQ-03) this row changes.
  Scenario: A vehicle listed as "battery unknown" for a future start is accepted by the booking
    Given the hub "Outpatient Clinic" with one ELECTRIC_BIKE "EB-1" AVAILABLE, active, with no telemetry ever received
    When I search the hub "Outpatient Clinic", type "ELECTRIC_BIKE", start "2026-12-15T14:00:00Z", duration 60 minutes
    And I then request the booking with the same hub, type, start and duration
    Then the search lists 1 vehicle flagged "battery unknown"
    And the booking is accepted

  @REQ_WW-29 @REQ_WW-30 @critical @pending_po @TEST_TBD-new-split-of-WW-44-AGREEMENT
  # Quota is in the search only if RQ-04 is approved; the booking enforces it regardless (BR2). If RQ-04 is rejected, this scenario documents the allowed disagreement direction: the search lists, the booking refuses.
  Scenario Outline: Department quota: search and booking agree (when quota is part of the search)
    Given the department "Rehabilitation" has an effective quota of 1 and a CONFIRMED booking from "2026-12-15T14:00:00Z" to "2026-12-15T15:00:00Z" on another vehicle
    And the hub "Outpatient Clinic" with one free ELECTRIC_BIKE "EB-1"
    When I search the hub "Outpatient Clinic", type "ELECTRIC_BIKE", start "<start>", duration 60 minutes
    And I then request the booking with the same hub, type, start and duration
    Then the search lists <listed> vehicle
    And the booking is <booked>

    Examples:
      | start                | listed | booked                           |
      | 2026-12-15T14:30:00Z | 0      | refused with code "QUOTA_EXCEEDED" |
      | 2026-12-15T15:00:00Z | 1      | accepted                         |
      | 2026-12-15T13:00:00Z | 1      | accepted                         |

  @REQ_WW-29 @REQ_WW-30 @TEST_TBD-new-split-of-WW-44-AGREEMENT
  Scenario: The vehicle the booking assigns is the first one the search lists
    Given the hub "Outpatient Clinic" holds the vehicles:
      | identifier | battery | reading age | previous booking blocked until |
      | EB-A       | 95      | 5 s         | 2026-12-15T13:50:00Z           |
      | EB-B       | 60      | 5 s         | 2026-12-15T12:00:00Z           |
      | EB-C       | 90      | 5 s         | 2026-12-15T12:00:00Z           |
    When I search the hub "Outpatient Clinic", type "ELECTRIC_BIKE", start "2026-12-15T14:00:00Z", duration 60 minutes
    And I then request the booking with the same hub, type, start and duration
    Then the booking is assigned to the first vehicle of the search list

  @REQ_WW-29 @REQ_WW-30 @TEST_TBD-new-split-of-WW-44-AGREEMENT
  Scenario: Search and booking agree on the empty case and on the next free start
    Given the hub "Outpatient Clinic" with one ELECTRIC_BIKE "EB-1" booked from "2026-12-15T14:00:00Z" to "2026-12-15T15:00:00Z"
    When I search the hub "Outpatient Clinic", type "ELECTRIC_BIKE", start "2026-12-15T14:00:00Z", duration 60 minutes
    And I then request the booking with the same hub, type, start and duration
    Then the search lists 0 vehicle
    And the booking is refused
    And the next free start proposed by the search equals the next free start proposed in the refusal of the booking

  @REQ_WW-29 @REQ_WW-30 @critical @TEST_TBD-new-split-of-WW-44-AGREEMENT
  Scenario: Booking at the proposed next free start is accepted
    Given the hub "Outpatient Clinic" with one ELECTRIC_BIKE "EB-1" booked from "2026-12-15T14:00:00Z" to "2026-12-15T15:00:00Z"
    When I search the hub "Outpatient Clinic", type "ELECTRIC_BIKE", start "2026-12-15T14:00:00Z", duration 60 minutes
    And I request the booking for the proposed next free start with the same duration
    Then the booking is accepted

  @REQ_WW-29 @REQ_WW-30 @concurrency @critical @TEST_TBD-new-split-of-WW-44-ADVISORY
  # The search is advice: after a listing the booking may be refused. The only guaranteed property is the booking invariant on committed data.
  Scenario: A vehicle that was listed can be taken by someone else before the booking; no double booking results
    Given the hub "Outpatient Clinic" with one ELECTRIC_BIKE "EB-1", free for "2026-12-15T14:00:00Z" for 60 minutes
    When Marta searches and the search lists "EB-1"
    And the employee "Bruno" books the same hub, type, start and duration and is accepted
    And Marta then requests the booking with the same hub, type, start and duration
    Then Marta's booking is refused as unavailable, or is assigned another vehicle
    And on committed data no two CONFIRMED or STARTED bookings of one vehicle overlap once each is extended by its turnaround

  @REQ_WW-29 @REQ_WW-30 @concurrency @TEST_TBD-new-split-of-WW-44-ADVISORY
  Scenario: A search that is evaluated while a booking is being written neither blocks nor sees half a booking
    Given a booking transaction for "EB-1" is open and not committed
    When Marta searches for the same period
    Then the search returns without waiting for the booking transaction
    And the search lists "EB-1" (the uncommitted booking is not visible)
    When the booking transaction commits and Marta searches again
    Then the search does not list "EB-1"

  @REQ_WW-29 @REQ_WW-30 @TEST_TBD-new-split-of-WW-44-AGREEMENT
  Scenario: The search never reaches a different conclusion than the booking because of a rules change that applies to both
    Given the organization changes the maximum duration from 120 to 60 minutes
    When I search for 90 minutes and then request a booking for 90 minutes
    Then both are refused on the duration
    And the field error names "durationMinutes" in the search
