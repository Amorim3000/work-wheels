# Xray (WW-294, T075): one Test of the WW-46 split per scenario. The other Tests of the split (WW-282,
# WW-284, WW-288 to WW-290, WW-293) are covered by JUnit tests only; see specs/WW-31-modify-cancel/traceability.md.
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
