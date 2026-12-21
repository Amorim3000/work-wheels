# Xray (WW-294, T075): one Test of the WW-46 split per scenario. The other Tests of the split (WW-282, WW-289 and
# WW-293) are covered by JUnit tests only; see specs/WW-31-modify-cancel/traceability.md.
@REQ_WW-31
Feature: Modify or cancel a booking (WW-31)
  As an employee
  I want to change or cancel my booking
  So that the vehicle and the quota are available when my plans change

  Background:
    Given a client employee has a hub with an available "ELECTRIC_BIKE" vehicle
    And I set the department quota to 1
    When I request a 60 minute booking at that hub
    Then the booking response is 201 and has status "CONFIRMED"

  @AC1 @TEST_WW-285
  Scenario: Cancelling before the start frees the vehicle and the quota
    When I cancel that booking
    Then the booking response is 200 and has status "CANCELLED"
    When I request another 30 minute booking at the same interval
    Then the booking response is 201 and has status "CONFIRMED"

  @AC2 @TEST_WW-281
  Scenario: A valid change is saved
    When I change that booking to 45 minutes
    Then the booking response is 200 and has status "CONFIRMED"
    And that booking lasts 45 minutes

  @AC2 @TEST_WW-283
  Scenario: A change over the maximum duration keeps the original booking
    When I change that booking to 45 minutes
    Then the booking response is 200 and has status "CONFIRMED"
    When I change that booking to 91 minutes
    Then the booking response is 422 with code "MAX_DURATION"
    And that booking lasts 45 minutes

  # WW-292 (PO approval, 21 Dec): the quota refusal of a change. The booking is shortened first so that another booking
  # on a different vehicle can sit right after it; lengthening it back into that slot would exceed the quota of 1.
  @AC2 @TEST_WW-292
  Scenario: A change into an interval the department quota has filled keeps the original booking
    When I change that booking to 30 minutes
    Then the booking response is 200 and has status "CONFIRMED"
    When I request another booking 0 minutes after the first booking ends on a different vehicle
    Then the booking response is 201 and has status "CONFIRMED"
    When I change that booking to 45 minutes
    Then the booking response is 409 with code "QUOTA_EXCEEDED"
    And that booking lasts 30 minutes

  # WW-288 and WW-284 were split by QA and the PO (21 Dec): WW-303 to WW-305 and WW-306, WW-307.
  # The booking is 120 minutes ahead, so a move to 4 or 5 minutes from now is a real change of start.
  @AC2 @TEST_WW-303
  Scenario Outline: A moved start must be 5 minutes to 30 days ahead
    When I move that booking to start <minutes> minutes from now
    Then the booking response is <status> <outcome>
    And that booking starts <startsIn> minutes from now

    Examples:
      | minutes | status | outcome                         | startsIn |
      | 4       | 422    | with code "VALIDATION_FAILED"   | 120      |
      | 5       | 200    | and has status "CONFIRMED"      | 5        |
      | 43200   | 200    | and has status "CONFIRMED"      | 43200    |
      | 43201   | 422    | with code "VALIDATION_FAILED"   | 120      |

  @AC2 @TEST_WW-304
  Scenario Outline: A malformed change names its field and changes nothing
    When I send that booking the change <body>
    Then the booking response is 422 with code "VALIDATION_FAILED"
    And the validation response lists field "<field>"
    And that booking lasts 60 minutes
    And that booking starts 120 minutes from now

    Examples:
      | body                                | field           |
      | {}                                  | durationMinutes |
      | {"durationMinutes":0}               | durationMinutes |
      | {"durationMinutes":-15}             | durationMinutes |
      | {"durationMinutes":30.5}            | durationMinutes |
      | {"start":"not-a-date"}              | start           |
      | {"start":"2020-01-01T10:00:00Z"}    | start           |

  @AC2 @TEST_WW-305
  Scenario Outline: With the start unchanged, the duration can change inside the 5-minute lead
    Given 118 minutes have passed
    When I change that booking to <minutes> minutes
    Then the booking response is 200 and has status "CONFIRMED"
    And that booking lasts <minutes> minutes
    And that booking starts 2 minutes from now

    Examples:
      | minutes |
      | 30      |
      | 90      |

  # The booking at +120 ends at +180; with the 10 minute turnaround the next start may be +190 (BR20).
  @AC2 @TEST_WW-306
  Scenario: A change that starts inside the turnaround of another booking is refused with OVERLAP
    When I request another booking 60 minutes after the first booking ends
    Then the booking response is 201 and has status "CONFIRMED"
    When I move that booking to start 189 minutes from now
    Then the booking response is 409 with code "OVERLAP"
    And that booking starts 210 minutes from now

  @AC2 @TEST_WW-307
  Scenario: A change that starts exactly at the end plus the turnaround is accepted
    When I request another booking 60 minutes after the first booking ends
    Then the booking response is 201 and has status "CONFIRMED"
    When I move that booking to start 190 minutes from now
    Then the booking response is 200 and has status "CONFIRMED"
    And that booking starts 190 minutes from now

  @AC3 @TEST_WW-287
  Scenario: A booking with a started trip cannot be changed or cancelled
    Given the trip of that booking has started
    When I cancel that booking
    Then the booking response is 409 with code "BOOKING_IN_PROGRESS"
    When I change that booking to 30 minutes
    Then the booking response is 409 with code "BOOKING_IN_PROGRESS"

  @AC4 @TEST_WW-291
  Scenario: Another employee's booking cannot be changed or cancelled
    Given I am another employee of the same organization
    When I cancel that booking
    Then the booking response is 404 with code "BOOKING_NOT_FOUND"
    When I change that booking to 30 minutes
    Then the booking response is 404 with code "BOOKING_NOT_FOUND"

  @AC5 @TEST_WW-286
  Scenario: Cancelling twice releases nothing twice
    When I cancel that booking
    Then the booking response is 200 and has status "CANCELLED"
    When I cancel that booking
    Then the booking response is 200 and has status "CANCELLED"
    When I request another 30 minute booking at the same interval
    Then the booking response is 201 and has status "CONFIRMED"
    And I create a second vehicle for this hub
    When I request another 30 minute booking at the same interval
    Then the booking response is 409 with code "QUOTA_EXCEEDED"
