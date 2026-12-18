@REQ_WW-24
Feature: Department usage vs quota (US04)
  As a client manager
  I want to see each department's current quota usage and its historical usage for a period
  So that I know where capacity is short and how much each department actually used

  # Independent test design, 2026-12-11, written from the requirements only (spec.md worked examples E1-E8, FR-001..FR-015,
  # contracts/department-usage-api.md, data-model.md, test-strategy.md fixtures, the decision register review-decisions-i4.md:
  # XD-07, XD-08, XD-14, XD-16, XD-19, XD-22, PO-24-1..PO-24-4; product-baseline.md BR2, BR17, BR19, BR21, BR22, SLO5;
  # ADR 0012, 0013). No implementation exists. Not executed. Oracles are hand-counted from the fixture below.
  #
  # Tags. @REQ_WW-24; every scenario carries @TEST_pending and its Jira criterion id @AC1..@AC5.
  #   @pending_po  depends on XD-07, XD-19, XD-22/PO-24-1, PO-24-2, PO-24-3 or PO-24-4. Executable steps state only what the official
  #                rule fixes (BR2 counts bookings over their planned half-open interval; Jira AC1-AC5); the proposed values are in
  #                "# PROPOSAL:" comment lines.
  #   @phase2      needs completed trips with actual start and end (WW-87, WW-88).
  #   @needs_WW-nn cannot run before that story exists. Every scenario needs WW-22 (departments), WW-23 (quota) and WW-30 (bookings,
  #                the shared BR2 predicate through booking.api).
  #
  # Fixture (test-strategy.md). Clock fixed at 2026-12-07T10:00:00Z = 10:00 Europe/Lisbon (Lisbon is on UTC in December). Turnaround
  # buffer 10 min, no-show 15 min (defaults, product-baseline). Organization A ("Hospital Sao Joao", F = 20 allocated vehicles, so
  # every effective quota equals the configured quota), organization B (F = 10), organization C (F = 4). Synthetic data only.

  Background:
    Given the clock is fixed at "2026-12-07T10:00:00Z"
    And organization "A" has 20 allocated vehicles
    And I am signed in as a client manager of organization "A"

  # ---------------------------------------------------------------------------------------------------------------------------
  # AC1 — Each department shows its current quota usage next to its quota
  # ---------------------------------------------------------------------------------------------------------------------------

  @TEST_pending @AC1
  Scenario: Current quota usage counts the bookings simultaneous right now (spec E1)
    Given department "A-Radiology" of organization "A" has quota 3
    And department "A-Radiology" has these bookings:
      | booking | planned start | planned end | status                       |
      | b1      | 09:00         | 11:00       | trip in progress             |
      | b2      | 09:30         | 10:30       | Confirmed, trip not started  |
      | b3      | 10:00         | 12:00       | Confirmed                    |
      | b4      | 08:00         | 10:00       | Completed at 10:00           |
      | b5      | 11:00         | 13:00       | Confirmed                    |
    When I request department usage
    Then the response status is 200
    And department "A-Radiology" shows usage 3 and quota 3
    And department "A-Radiology" shows percentage 100.0

  @TEST_pending @AC1 @BR2 @BR21 @BR22
  Scenario Outline: Which single booking counts at 10:00 (half-open interval, buffer and release)
    Given department "<department>" of organization "A" has quota 5
    And department "<department>" has one booking planned from "<start>" to "<end>" with status "<status>"
    When I request department usage
    Then department "<department>" shows usage <usage> and quota 5

    Examples:
      | department | start | end   | status                                 | usage |
      | A-Edge-1   | 10:00 | 12:00 | Confirmed                              | 1     |
      | A-Edge-2   | 08:00 | 10:00 | Completed at 10:00                     | 0     |
      # b8: completed 09:55, still inside its 10-minute buffer: the buffer never counts (BR2, BR22)
      | A-Edge-3   | 09:00 | 09:55 | Completed at 09:55                     | 0     |
      # Inside the no-show window (released at 10:05): still counts (BR21, D-15)
      | A-Edge-4   | 09:50 | 10:20 | Confirmed, trip not started            | 1     |
      | A-Edge-5   | 09:30 | 10:30 | Cancelled                              | 0     |
      # Released at 09:55 as a no-show
      | A-Edge-6   | 09:40 | 10:40 | Released no-show                       | 0     |
      | A-Edge-7   | 10:01 | 11:00 | Confirmed                              | 0     |
      | A-Edge-8   | 09:00 | 11:00 | trip in progress                       | 1     |

  @TEST_pending @AC1 @BR19 @XD-08
  Scenario: A department transfer never moves bookings already accepted (spec E7, test-strategy A-Transfer)
    Given departments "A-Transfer" and "A-Pharmacy" of organization "A" each have quota 2
    And employee "E" of "A-Transfer" has booking "b9" planned from "09:00" to "11:00" with its trip in progress
    And employee "E" is then moved to department "A-Pharmacy"
    And employee "E" books "b10" planned from "09:50" to "10:20", Confirmed, trip not started
    When I request department usage
    Then department "A-Transfer" shows usage 1 and quota 2
    And department "A-Pharmacy" shows usage 1 and quota 2

  @TEST_pending @AC1 @FR-001
  Scenario: Every department of my organization appears exactly once, ordered by name
    Given organization "A" has departments "A-Radiology", "A-Garden", "A-Logistics" and "A-General"
    When I request department usage
    Then the current section lists exactly "A-Garden", "A-General", "A-Logistics", "A-Radiology" in this order
    And the historical section lists the same departments in the same order

  @TEST_pending @AC1 @FR-007
  Scenario Outline: The percentage has one decimal and is never capped
    Given department "<department>" of organization "A" has quota <quota> and <usage> bookings in progress from "09:30" to "10:30"
    When I request department usage
    Then department "<department>" shows usage <usage> and quota <quota>
    And department "<department>" shows percentage <percentage>

    Examples:
      | department | quota | usage | percentage |
      | A-Pct-1    | 3     | 1     | 33.3       |
      | A-Pct-2    | 3     | 2     | 66.7       |
      | A-Pct-3    | 6     | 1     | 16.7       |
      | A-Pct-4    | 5     | 0     | 0.0        |

  @TEST_pending @AC1 @BR2 @needs_WW-23
  Scenario: A quota lowered below current usage keeps the bookings and shows usage above the quota (spec E3)
    Given department "A-Logistics" of organization "A" has quota 5
    And department "A-Logistics" has 4 bookings planned from "09:30" to "10:30" with their trips in progress
    And the quota of department "A-Logistics" is lowered to 3
    When I request department usage
    Then department "A-Logistics" shows usage 4 and quota 3
    And department "A-Logistics" shows percentage 133.3
    And department "A-Logistics" still has 4 bookings in progress

  @TEST_pending @AC1 @BR26 @needs_WW-31
  Scenario: An accepted extension counts over the updated interval
    Given department "A-Ext" of organization "A" has quota 2
    And department "A-Ext" has a booking planned from "08:00" to "09:30" whose extension to "10:30" was accepted
    When I request department usage
    Then department "A-Ext" shows usage 1 and quota 2

  @TEST_pending @AC1 @pending_po @XD-22 @PO-24-1 @phase2
  Scenario: Early and late returns (spec E2, test-strategy A-Late)
    # Official rule BR2: a booking counts over its planned half-open interval; nothing defines early or late returns. Under that reading
    # b13 (planned 09:00-11:00, returned 09:45) still counts at 10:00, and b11 and b12 (planned ends 09:50 and 08:00) do not.
    Given department "A-Late" of organization "A" has quota 2
    And department "A-Late" has these bookings:
      | booking | planned start | planned end | trip                                    |
      | b11     | 08:00         | 09:50       | still out at 10:00 (grace period)       |
      | b12     | 07:00         | 08:00       | Overdue, still out                      |
      | b13     | 09:00         | 11:00       | completed at 09:45                      |
    When I request department usage
    Then department "A-Late" shows usage 1 and quota 2
    # PROPOSAL (XD-22, PO-24-1): an early return frees the quota at its actual end; lateness never extends the counted interval:
    # Then department "A-Late" shows usage 0 and quota 2

  @TEST_pending @AC1 @AC3 @pending_po @XD-07 @needs_WW-13
  Scenario: Configured quota above the allocated vehicles (spec E4, organization C)
    # Official rule BR2: "quota at most the organization's allocated vehicles"; nothing defines what is shown when the fleet shrinks
    # below a configured quota. The executable steps assert the configured quota and the usage, which hold under any reading.
    Given I am signed in as a client manager of organization "C"
    And organization "C" has one department "C-Laboratory" with configured quota 5
    And organization "C" had 6 allocated vehicles and 2 idle ones were deallocated, leaving 4
    And department "C-Laboratory" has 4 bookings planned from "09:30" to "10:30" with their trips in progress
    When I request department usage
    Then department "C-Laboratory" shows usage 4
    And department "C-Laboratory" shows configured quota 5
    # PROPOSAL (XD-07): effective quota = min(5, 4) = 4:
    # And department "C-Laboratory" shows effective quota 4, percentage 100.0 and state "FULL" (configured 5 shown)
    # When organization "C" is allocated 2 more vehicles (F = 6)
    # Then department "C-Laboratory" shows usage 4, effective quota 5, percentage 80.0, state "BELOW", without any action

  @TEST_pending @AC1 @needs_WW-30 @cross-check
  Scenario: The panel and booking enforcement agree on the same predicate (test-strategy cross-check)
    # Equivalent intervals; every other booking condition passes, so the only possible refusal is the quota.
    Given department "A-Check" of organization "A" has quota 2
    And two vehicles are booked for department "A-Check" from "10:00" to "11:00" through the booking API
    When the clock is "2026-12-07T10:15:00Z" and I request department usage
    Then department "A-Check" shows usage 2 and quota 2
    And a third booking for department "A-Check" from "10:00" to "11:00" is refused with 409 "QUOTA_EXCEEDED"
    When one of the two bookings is cancelled
    And I request department usage
    Then department "A-Check" shows usage 1 and quota 2
    And a third booking for department "A-Check" from "10:00" to "11:00" is accepted

  # ---------------------------------------------------------------------------------------------------------------------------
  # AC2 — Historical usage for a selected period, shown per department, separate from current usage, with the period stated
  # ---------------------------------------------------------------------------------------------------------------------------

  @TEST_pending @AC2 @phase2
  Scenario: A selected period returns a separate historical section with the period stated
    Given department "A-Radiology" of organization "A" had completed trips in November 2026
    When I request department usage from "2026-11-01" to "2026-12-01"
    Then the response status is 200
    And the historical section states the period from "2026-11-01" to "2026-12-01"
    And the historical section lists department "A-Radiology"
    And the current section is identical to the one returned without a period

  @TEST_pending @AC2 @FR-010
  Scenario: Changing the period never changes current quota usage
    Given department "A-Radiology" of organization "A" has quota 3 and 2 bookings in progress from "09:00" to "11:00"
    When I request department usage from "2026-11-01" to "2026-12-01"
    And I request department usage from "2026-10-01" to "2026-11-01"
    Then both responses show department "A-Radiology" with usage 2 and quota 3
    And both current sections have the same "asOf"

  @TEST_pending @AC2 @FR-010 @XD-14
  Scenario Outline: Invalid periods are refused with a validation error
    When I request department usage with query "<query>"
    Then the response status is 422
    And the error code is "VALIDATION_FAILED"
    And the error lists field "<field>"

    Examples:
      | query                              | field |
      | from=2026-11-01                    | to    |
      | to=2026-12-01                      | from  |
      | from=2026-11-31&to=2026-12-01      | from  |
      | from=2026-11-01&to=2026-11-01      | to    |
      | from=2026-12-01&to=2026-11-01      | to    |
      # from after today (2026-12-07): the period is entirely in the future
      | from=2026-12-08&to=2026-12-09      | from  |
      # longer than one year (one day more than the accepted maximum below)
      | from=2025-11-01&to=2026-11-02      | to    |

  @TEST_pending @AC2 @FR-010
  Scenario Outline: Boundary periods that are accepted
    When I request department usage with query "<query>"
    Then the response status is 200
    And the historical section states the period from "<from>" to "<to>"

    Examples:
      | query                         | from       | to         |
      # exactly one year
      | from=2025-11-01&to=2026-11-01 | 2025-11-01 | 2026-11-01 |
      # starts today, ends in the future (not entirely in the future)
      | from=2026-12-07&to=2026-12-08 | 2026-12-07 | 2026-12-08 |
      | from=2026-12-01&to=2027-01-01 | 2026-12-01 | 2027-01-01 |

  @TEST_pending @AC2 @pending_po @PO-24-2 @XD-19 @phase2
  Scenario: Vehicle-hours and completed trips for November, Radiology (spec E6)
    # Official (Jira AC2): historical usage is shown per department for the selected period. The measure (vehicle-hours plus completed
    # trips, actual times clipped to the period, a trip counted in the period of its actual end) is PO-24-2; excluding Recovered trips is
    # XD-19. No approved numeric oracle exists until the PO decides.
    Given department "A-Radiology" of organization "A" had these trips (Lisbon times, Lisbon = UTC in November):
      | actual start      | actual end        | final status            |
      | 2026-11-05 09:00  | 2026-11-05 11:00  | Completed               |
      | 2026-11-10 14:00  | 2026-11-10 15:30  | Completed               |
      | 2026-11-15 10:00  | 2026-11-15 10:30  | Completed               |
      | 2026-11-30 23:30  | 2026-12-01 00:30  | Completed               |
      | 2026-11-20 14:00  | 2026-11-20 20:00  | Recovered (booked 14:00-16:00) |
    And department "A-Radiology" had a cancelled booking and a no-show in November
    When I request department usage from "2026-11-01" to "2026-12-01"
    Then the historical section lists department "A-Radiology"
    # PROPOSAL (PO-24-2, XD-19):
    # Then department "A-Radiology" shows 16200 vehicle-seconds (4.5 vehicle-hours) and 3 completed trips
    # When I request department usage from "2026-12-01" to "2027-01-01"
    # Then department "A-Radiology" shows 1800 vehicle-seconds and 1 completed trip
    # When I request department usage from "2026-11-01" to "2027-01-01"
    # Then department "A-Radiology" shows 18000 vehicle-seconds and 4 completed trips (Nov + Dec, additivity)

  @TEST_pending @AC2 @pending_po @PO-24-2 @BR19 @phase2
  Scenario: Historical usage follows the department stored on the booking (spec E7)
    # BR19 attribution is official (FR-004); the figures themselves depend on PO-24-2.
    Given employee "E" of "A-Radiology" booked on 2026-11-10 a trip made on 2026-11-15 from 10:00 to 12:00
    And employee "E" was moved to "A-Pharmacy" on 2026-11-12
    And employee "E" booked and made a trip on 2026-11-20 from 10:00 to 11:00
    When I request department usage from "2026-11-01" to "2026-12-01"
    Then the historical section lists departments "A-Radiology" and "A-Pharmacy"
    # PROPOSAL (PO-24-2): Radiology 7200 vehicle-seconds and 1 completed trip; Pharmacy 3600 vehicle-seconds and 1 completed trip

  @TEST_pending @AC2 @pending_po @PO-24-2 @phase2
  Scenario: A trip is counted once, in the period where it actually ended
    # Official: none. Boundary on the half-open period [2026-11-01T00:00Z, 2026-12-01T00:00Z).
    Given department "A-Bound" of organization "A" had a completed trip from "2026-11-30T23:00:00Z" to "2026-12-01T00:00:00Z"
    And department "A-Bound" had a completed trip from "2026-11-30T22:00:00Z" to "2026-11-30T23:59:59Z"
    And department "A-Bound" had a trip still in progress since "2026-11-30T20:00:00Z"
    When I request department usage from "2026-11-01" to "2026-12-01"
    Then the historical section lists department "A-Bound"
    # PROPOSAL (PO-24-2, FR-008, FR-009): November: 3600 + 7199 = 10799 vehicle-seconds and 1 completed trip (the trip ending exactly
    # at 2026-12-01T00:00Z counts in December; the trip in progress counts nowhere).

  @TEST_pending @AC2 @pending_po @PO-24-3 @phase2
  Scenario: Daylight saving time: a 25-hour day (spec E8)
    # Official: none (zone and calendar are PO-24-3).
    Given department "A-Radiology" of organization "A" had a completed trip from "2026-10-24T23:30:00Z" to "2026-10-25T02:30:00Z"
    When I request department usage from "2026-10-25" to "2026-10-26"
    Then the historical section states the period from "2026-10-25" to "2026-10-26"
    # PROPOSAL (PO-24-3): zone "Europe/Lisbon", fromInstant "2026-10-24T23:00:00Z", toInstant "2026-10-26T00:00:00Z" (25 h);
    # the trip (00:30 WEST to 02:30 WET local) counts 10800 vehicle-seconds and 1 completed trip.
    # 23-hour day: from=2026-03-29&to=2026-03-30 -> ["2026-03-29T00:00:00Z", "2026-03-29T23:00:00Z").

  @TEST_pending @AC2 @pending_po @PO-24-3
  Scenario: Without a period, the last full calendar month is used
    # Official: Jira AC2 says "when I select that period"; no default is defined.
    When I request department usage
    Then the response status is 200
    # PROPOSAL (PO-24-3): the historical section states the period from "2026-11-01" to "2026-12-01", zone "Europe/Lisbon".

  # ---------------------------------------------------------------------------------------------------------------------------
  # AC3 — A department at its full quota is highlighted
  # ---------------------------------------------------------------------------------------------------------------------------

  @TEST_pending @AC3
  Scenario Outline: A department whose usage equals its quota is marked full, and only then
    Given department "<department>" of organization "A" has quota 3 and <usage> bookings in progress from "09:30" to "10:30"
    When I request department usage
    Then department "<department>" shows usage <usage> and quota 3
    And department "<department>" <is or is not> in state "FULL"

    Examples:
      | department | usage | is or is not |
      | A-Full-1   | 2     | is not       |
      | A-Full-2   | 3     | is           |

  @TEST_pending @AC3 @pending_po @PO-24-4
  Scenario Outline: States beyond Full (Below, Over, No capacity)
    # Official (Jira AC3): only the Full highlight. Labels and the Over and No capacity states are PO-24-4.
    Given department "<department>" of organization "A" has quota <quota> and <usage> bookings in progress from "09:30" to "10:30"
    When I request department usage
    Then department "<department>" shows usage <usage> and quota <quota>
    And department "<department>" is not in state "FULL"
    # PROPOSAL (PO-24-4, FR-005): Then department "<department>" is in state "<proposed state>", with text and an icon in the UI

    Examples:
      | department | quota | usage | proposed state |
      | A-State-1  | 3     | 2     | BELOW          |
      | A-State-2  | 3     | 4     | OVER           |
      | A-State-3  | 0     | 0     | NO_CAPACITY    |
      | A-State-4  | 0     | 2     | OVER           |

  # ---------------------------------------------------------------------------------------------------------------------------
  # AC4 — A department with no bookings shows 0 and its quota
  # ---------------------------------------------------------------------------------------------------------------------------

  @TEST_pending @AC4
  Scenario: A department with no booking rows at all shows 0 and its quota
    Given department "A-Garden" of organization "A" has quota 2 and has never had a booking
    When I request department usage
    Then department "A-Garden" shows usage 0 and quota 2
    And department "A-Garden" shows percentage 0.0

  @TEST_pending @AC4 @FR-007 @XD-07
  Scenario: A department with quota 0 and no bookings shows 0 and quota 0 without a percentage (spec E5)
    Given department "A-General" of organization "A" has quota 0 and has never had a booking
    When I request department usage
    Then department "A-General" shows usage 0 and quota 0
    And department "A-General" shows no percentage
    # PROPOSAL (PO-24-4): state "NO_CAPACITY", label "No capacity"

  @TEST_pending @AC4 @FR-014
  Scenario Outline: A source that cannot be read is shown as unavailable, never as 0
    Given department "A-Garden" of organization "A" has quota 2 and has never had a booking
    And the <source> cannot be read
    When I request department usage from "2026-11-01" to "2026-12-01"
    Then the response status is 200
    And the <failed section> section is marked unavailable and has no numbers
    And the <other section> section is available and lists department "A-Garden"

    Examples:
      | source                      | failed section | other section |
      | booking usage source        | current        | historical    |
      | completed trips source      | historical     | current       |

  @TEST_pending @AC4
  Scenario: An organization whose department list is empty gets an empty result, not an error
    Given I am signed in as a client manager of organization "D" that has no departments listed
    When I request department usage
    Then the response status is 200
    And the current section lists no department

  # ---------------------------------------------------------------------------------------------------------------------------
  # AC5 — Only my organization's departments, also through the API
  # ---------------------------------------------------------------------------------------------------------------------------

  @TEST_pending @AC5 @BR17 @XD-16
  Scenario: Only my organization's departments are returned, even when I name another organization
    Given department "A-Radiology" of organization "A" has quota 3
    And organization "B" has a department also named "Radiology" with quota 5 and usage 4
    When I request department usage with query parameter "organizationId" set to the id of organization "B"
    Then the response status is 200
    And every department in both sections belongs to organization "A"
    And no department id of organization "B" appears in the response
    And no section shows quota 5 with usage 4

  @TEST_pending @AC5 @BR17
  Scenario: Each client manager sees only their own organization
    Given department "A-Radiology" of organization "A" has quota 3
    And organization "B" has a department "Radiology" with quota 5 and usage 4
    When I am signed in as a client manager of organization "B" and request department usage
    Then the response contains department "Radiology" with usage 4 and quota 5
    And no department of organization "A" appears in the response

  @TEST_pending @AC5 @BR17 @phase2
  Scenario: Another organization's trips never appear in my historical usage
    Given organization "B" had a completed trip of department "Radiology" from "2026-11-05T09:00:00Z" to "2026-11-05T11:00:00Z"
    When I request department usage from "2026-11-01" to "2026-12-01"
    Then no department of organization "B" appears in the historical section

  @TEST_pending @AC5 @FR-012 @XD-14
  Scenario Outline: Only client managers may view department usage
    Given I am signed in as <role>
    When I request department usage
    Then the response status is <status>

    Examples:
      | role                                   | status |
      | a fleet manager                        | 403    |
      | technician "carlos.mendes"             | 403    |
      | an employee of organization "A"        | 403    |
      | an admin                               | 403    |
      | nobody (no session, no token)          | 401    |

  @TEST_pending @AC5 @FR-013
  Scenario: Viewing department usage changes no data
    Given the department, quota, booking and trip rows of organizations "A" and "B" are snapshotted
    When I request department usage
    And I request department usage from "2026-11-01" to "2026-12-01"
    Then the snapshotted rows are unchanged
