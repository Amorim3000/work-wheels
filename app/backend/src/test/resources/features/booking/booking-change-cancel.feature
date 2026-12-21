# No @TEST_ tag: the Xray Tests of the WW-46 split do not exist yet (tasks T075, QA). Do not import
# before QA adds one real key per scenario: the import preflight refuses a scenario without one.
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

  @AC1
  Scenario: Cancelling before the start frees the vehicle and the quota
    When I cancel that booking
    Then the booking response is 200 and has status "CANCELLED"
    When I request another 30 minute booking at the same interval
    Then the booking response is 201 and has status "CONFIRMED"

  @AC2
  Scenario: A valid change is saved and a refused one keeps the original booking
    When I change that booking to 45 minutes
    Then the booking response is 200 and has status "CONFIRMED"
    And that booking lasts 45 minutes
    When I change that booking to 91 minutes
    Then the booking response is 422 with code "MAX_DURATION"
    And that booking lasts 45 minutes

  @AC3
  Scenario: A booking with a started trip cannot be changed or cancelled
    Given the trip of that booking has started
    When I cancel that booking
    Then the booking response is 409 with code "BOOKING_IN_PROGRESS"
    When I change that booking to 30 minutes
    Then the booking response is 409 with code "BOOKING_IN_PROGRESS"

  @AC4
  Scenario: Another employee's booking cannot be changed or cancelled
    Given I am another employee of the same organization
    When I cancel that booking
    Then the booking response is 404 with code "BOOKING_NOT_FOUND"
    When I change that booking to 30 minutes
    Then the booking response is 404 with code "BOOKING_NOT_FOUND"

  @AC5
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
