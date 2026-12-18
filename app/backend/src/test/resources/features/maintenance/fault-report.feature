# WW-32: an employee reports a vehicle fault.
# Since T009 (2026-12-18) a blocking fault also moves the vehicle's future bookings (AC2) and, when
# no equivalent vehicle exists, the booking's owner sees a warning in the app (AC4). The trip ending
# normally at a hub (AC3) is WW-88; this feature checks the part of AC3 that belongs here: the trip
# is not interrupted and the ticket exists.
# Xray (split on 2026-12-13): AC1 = WW-47 (the former umbrella Test), AC2 = WW-173, AC3 = WW-174,
# AC4 = WW-175, AC5 = WW-176, AC6 = WW-177.
@REQ_WW-32
Feature: Report a vehicle fault

  Background:
    Given I am signed in as a fleet manager

  @TEST_WW-47 @AC1
  Scenario: Reporting a fault opens a ticket and shows its reference and the vehicle
    Given a vehicle "WW-FLT-0001" in state "AVAILABLE"
    And the vehicle "WW-FLT-0001" is allocated to my organization
    And I am signed in as an employee
    When I report a "BRAKES" fault on vehicle "WW-FLT-0001" with the note "Front brake is loose"
    Then the response status is 201
    And I see a ticket reference and the vehicle identifier "WW-FLT-0001"
    And vehicle "WW-FLT-0001" has exactly one unresolved ticket, reported by me with category "BRAKES"

  @TEST_WW-173 @AC2
  Scenario Outline: A blocking fault takes the vehicle out of service, a cosmetic one only opens a ticket
    Given a vehicle "<vehicle>" in state "AVAILABLE"
    And the vehicle "<vehicle>" is allocated to my organization
    And I am signed in as an employee
    When I report a "<category>" fault on vehicle "<vehicle>"
    Then the response status is 201
    And the reported ticket is blocking "<blocking>"
    And the stored vehicle "<vehicle>" has state "<state>"

    Examples:
      | vehicle     | category      | blocking | state       |
      | WW-FLT-0011 | BRAKES        | true     | MAINTENANCE |
      | WW-FLT-0012 | BATTERY       | true     | MAINTENANCE |
      | WW-FLT-0013 | MOTOR         | true     | MAINTENANCE |
      | WW-FLT-0014 | SAFETY        | true     | MAINTENANCE |
      | WW-FLT-0015 | COSMETIC_BODY | false    | AVAILABLE   |

  @TEST_WW-173 @AC2
  Scenario: A blocking fault moves a future booking to an equivalent vehicle
    Given a client employee has a hub with an available "ELECTRIC_BIKE" vehicle
    And I create a second vehicle for this hub
    When I request a 60 minute booking at that hub
    And another employee of my organization reports a "BRAKES" fault on my booked vehicle
    Then my booking is now on another vehicle and shows no warning

  @TEST_WW-175 @AC4
  Scenario: Without an equivalent vehicle the booking stays and its owner is told in the app
    Given a client employee has a hub with an available "ELECTRIC_BIKE" vehicle
    When I request a 60 minute booking at that hub
    And another employee of my organization reports a "BRAKES" fault on my booked vehicle
    Then my booking keeps its vehicle and shows "VEHICLE_WITHDRAWN"

  @TEST_WW-174 @AC3
  Scenario: A blocking fault reported during a trip does not interrupt it
    Given a vehicle "WW-FLT-0021" in state "IN_USE"
    And the vehicle "WW-FLT-0021" is allocated to my organization
    And I am signed in as an employee
    When I report a "BRAKES" fault on vehicle "WW-FLT-0021"
    Then the response status is 201
    And the reported ticket is blocking "true"
    And the stored vehicle "WW-FLT-0021" has state "IN_USE"

  @TEST_WW-176 @AC5
  Scenario: Reporting the same unresolved fault again does not open a second ticket
    Given a vehicle "WW-FLT-0031" in state "AVAILABLE"
    And the vehicle "WW-FLT-0031" is allocated to my organization
    And I am signed in as an employee
    And I have reported a "MOTOR" fault on vehicle "WW-FLT-0031"
    When I report a "MOTOR" fault on vehicle "WW-FLT-0031"
    Then the response status is 200
    And I see the same ticket reference as my first report
    And vehicle "WW-FLT-0031" has exactly one unresolved ticket, reported by me with category "MOTOR"

  @TEST_WW-177 @AC6
  Scenario: A vehicle of another organization cannot be reported
    Given a vehicle "WW-FLT-0041" in state "AVAILABLE"
    And the vehicle "WW-FLT-0041" is allocated to another client organization
    And I am signed in as an employee
    When I report a "BRAKES" fault on vehicle "WW-FLT-0041"
    Then the response status is 404
    And the error code is "VEHICLE_NOT_FOUND"
    And no ticket exists for vehicle "WW-FLT-0041"
    And the stored vehicle "WW-FLT-0041" has state "AVAILABLE"
