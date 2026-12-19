# Key: WW-94 is the umbrella Xray Test of WW-87 until QA splits it per criterion (specs/WW-87-start-use/xray-mapping.md).
@REQ_WW-87
Feature: Start a trip with a deposit hold (WW-87)
  As an employee at a hub
  I want my trip to start only when the refundable deposit is held
  So that nothing is charged twice and no vehicle leaves unpaid

  Background:
    Given an employee with an open booking for a vehicle at the hub

  @TEST_WW-249 @AC1
  Scenario: A booked trip starts after the deposit is held
    When I start my booked trip
    Then the trip answer is 201 with trip status "IN_PROGRESS"
    And my booking is "STARTED" and its vehicle is "IN_USE" away from any hub
    And the provider holds exactly 1 deposit for my booking

  @TEST_WW-250 @AC2
  Scenario Outline: The vehicle needs the organization's minimum battery
    Given the booked vehicle has <battery> percent battery
    When I start my booked trip
    Then the trip answer is <status> with code "<code>"
    And the provider holds exactly <deposits> deposit for my booking

    Examples:
      | battery | status | code                | deposits |
      | 19      | 409    | VEHICLE_UNAVAILABLE | 0        |
      | 20      | 201    |                     | 1        |

  @TEST_WW-250 @AC2
  Scenario: An unusable vehicle is replaced by an equivalent one at the same hub
    Given the booked vehicle has 19 percent battery
    And another equivalent vehicle with 80 percent battery is at the hub
    When I start my booked trip
    Then the trip answer is 201 with trip status "IN_PROGRESS"
    And the trip uses the other vehicle and the booked vehicle is "AVAILABLE"

  @TEST_WW-251 @AC3
  Scenario: A vehicle is used at once without an earlier booking
    Given another employee of the organization without a booking
    And another equivalent vehicle with 80 percent battery is at the hub
    When I use a vehicle now for 30 minutes
    Then the trip answer is 201 with trip status "IN_PROGRESS"
    And the planned end is 30 minutes after the start

  @TEST_WW-251 @AC3
  Scenario: An immediate use cannot exceed the maximum duration
    Given another employee of the organization without a booking
    When I use a vehicle now for 121 minutes
    Then the trip answer is 422 with code "MAX_DURATION"

  @TEST_WW-252 @AC4
  Scenario: Repeating a start returns the same trip and one deposit
    When I start my booked trip
    And I start my booked trip again
    Then the trip answer is 200 with trip status "IN_PROGRESS"
    And both answers are the same trip
    And the provider holds exactly 1 deposit for my booking

  @TEST_WW-253 @AC5
  Scenario: Another employee's booking cannot be started
    Given another employee of the organization without a booking
    When I start that booked trip
    Then the trip answer is 404 with code "BOOKING_NOT_FOUND"
    And the booking has no trip and no ledger entry

  @TEST_WW-254 @AC6
  Scenario: A booking not started by the no-show deadline is released
    Given the booking started 15 minutes ago
    When the booking clock runs
    Then my booking is "RELEASED" and its vehicle is "AVAILABLE"
    When I start my booked trip
    Then the trip answer is 409 with code "BOOKING_RELEASED"

  @TEST_WW-255 @AC7
  Scenario: The vehicle is reserved when the booking window opens
    When the booking clock runs
    Then my booking is "CONFIRMED" and its vehicle is "RESERVED"

  @TEST_WW-256 @AC8
  Scenario: A refused deposit starts nothing and can be retried
    Given the provider declines the deposit
    When I start my booked trip
    Then the trip answer is 409 with code "PAYMENT_REFUSED"
    And my booking is "CONFIRMED" and its vehicle is "RESERVED"
    Given the provider accepts the deposit
    When I start my booked trip
    Then the trip answer is 201 with trip status "IN_PROGRESS"

  @TEST_WW-257 @AC8
  Scenario: A start whose payment answer was lost is resumed with one deposit
    Given the provider holds the deposit but its answer is lost
    When I start my booked trip
    Then the trip answer is 409 with code "PAYMENT_PENDING"
    When I start my booked trip again
    Then the trip answer is 201 with trip status "IN_PROGRESS"
    And the provider holds exactly 1 deposit for my booking

  @TEST_WW-258 @AC8
  Scenario: A booking that ends with an unknown payment releases the deposit
    Given the provider holds the deposit but its answer is lost
    And I start my booked trip
    And the booking started 16 minutes ago
    When the booking clock runs
    And the billing job runs
    Then my booking is "RELEASED" and its vehicle is "AVAILABLE"
    And the provider holds exactly 0 deposits for my booking
