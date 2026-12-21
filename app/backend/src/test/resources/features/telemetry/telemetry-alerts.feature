@REQ_WW-28
Feature: Operator alerts from telemetry (US08 AC6)
  As a fleet manager
  I want to see which vehicles are offline, lose battery abnormally or move without a trip
  So that I can check on them before they cause a problem

  # Test WW-171 (AT-US08-AC6). Thresholds are configurable defaults, approved by the PO on 2026-12-20 (W28-D3,
  # #180): offline after the BR5 limit (5 publish intervals, 50 s at 10 s), a drop of 15 points or more in under
  # 10 minutes, any position change,
  # and nothing while the vehicle is in a trip. Alerts are in-app only, on the fleet dashboard. Synthetic data only.

  Background:
    Given I am signed in as a fleet manager

  @TEST_WW-171
  Scenario: An abnormal battery drop with no trip raises one alert, also when the reading is redelivered
    Given an active vehicle "bike" that is AVAILABLE
    And "bike" reports 80 percent battery at its parking spot
    When "bike" reports 60 percent battery 30 seconds later
    And the same reading of "bike" is delivered again
    Then the vehicle alerts show "BATTERY_DROP" once for "bike"

  @TEST_WW-171
  Scenario: A drop of 14 points, or any change during a trip, raises nothing
    Given an active vehicle "parked" that is AVAILABLE
    And an active vehicle "ridden" that is IN_USE
    And "parked" reports 80 percent battery at its parking spot
    And "ridden" reports 80 percent battery at its parking spot
    When "parked" reports 66 percent battery 30 seconds later
    And "ridden" reports 40 percent battery 30 seconds later
    And "ridden" reports a position about 200 m north 10 seconds later
    Then the vehicle alerts show nothing raised for "parked"
    And the vehicle alerts show nothing raised for "ridden"

  @TEST_WW-171
  Scenario: Movement without a trip raises an alert that the fleet manager dismisses
    Given an active vehicle "reserved" that is RESERVED
    And "reserved" reports 80 percent battery at its parking spot
    When "reserved" reports a position about 120 m north 10 seconds later
    Then the vehicle alerts show "MOVEMENT_WITHOUT_TRIP" once for "reserved"
    When I dismiss the "MOVEMENT_WITHOUT_TRIP" alert of "reserved"
    Then the vehicle alerts show nothing for "reserved"

  @TEST_WW-171
  Scenario: A silent vehicle shows as offline until a fresh reading arrives
    Given an active vehicle "quiet" that is AVAILABLE
    And "quiet" last reported 2 minutes ago
    Then the vehicle alerts show "OFFLINE" once for "quiet"
    When "quiet" reports again now
    Then the vehicle alerts show nothing for "quiet"

  @TEST_WW-171
  Scenario: Only a fleet manager sees the vehicle alerts
    Given I am signed in as a client manager of an unrelated organization
    When I ask for the vehicle alerts
    Then the vehicle alerts are refused with 403
