# WW-290 (PO approval, 21 Dec 2026): the Gherkin of "Cancel reconciles a pending deposit safely". It uses the Stripe stub and the
# trip steps of WW-87. Its own file because the tag @REQ_WW-31 must not share a feature with the WW-87 scenarios.
@REQ_WW-31
Feature: Cancel a booking whose deposit hold is pending (WW-31)
  As an employee
  I want to cancel a booking whose start is waiting for the payment provider
  So that the deposit is released once and nothing is charged or activated

  Background:
    Given an employee with an open booking for a vehicle at the hub

  @AC1 @TEST_WW-290
  Scenario: Cancelling while the deposit is pending releases it once, even when the provider is down
    Given the provider holds the deposit but its answer is lost
    When I start my booked trip
    Then the trip answer is 409 with code "PAYMENT_PENDING"
    Given the provider is unavailable
    When I cancel my booking
    Then the cancel answer is 200
    And the cancel made no call to the provider
    And my booking is "CANCELLED" and its vehicle is "AVAILABLE"
    And the ledger of my booking has exactly 1 deposit release and no capture
    When I cancel my booking
    Then the cancel answer is 200
    And the ledger of my booking has exactly 1 deposit release and no capture
    Given the provider is available again
    When the pending releases are settled
    Then the provider holds exactly 0 deposits for my booking
