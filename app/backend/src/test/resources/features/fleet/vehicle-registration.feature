@REQ_WW-25
Feature: Register and edit fleet vehicles (US05)
  As a fleet operations manager
  I want to register vehicles with a type and attributes
  So that the fleet inventory reflects the available assets

  # Contract (see doc/content/requirements/vehicle-contract.md): REST resource /api/v1/vehicles.
  # The vehicle type values and the required attribute "model" are PROPOSED, not confirmed by the
  # Product Owner; ELECTRIC_BIKE and CARGO_BIKE come from the README. Synthetic data only.
  # RESERVED and organization allocation are put in place by writing the row through the repository
  # (test fixture), because booking (US10) and allocation (US01) do not exist yet.

  Background:
    Given I am signed in as a fleet manager

  @TEST_WW-60 @AC1
  Scenario: A new vehicle with a unique identifier is created as available
    When I register a vehicle with identifier "WW-TEST-0001", type "ELECTRIC_BIKE" and attributes "model=Test-E1"
    Then the response status is 201
    And the vehicle "WW-TEST-0001" has state "AVAILABLE"

  @TEST_WW-61 @AC2
  Scenario: A duplicate identifier is rejected and the original is unchanged
    Given a registered vehicle with identifier "WW-TEST-0002", type "ELECTRIC_BIKE" and attributes "model=Original"
    When I register a vehicle with identifier "WW-TEST-0002", type "CARGO_BIKE" and attributes "model=Intruder"
    Then the response status is 409
    And the error code is "VEHICLE_IDENTIFIER_TAKEN"
    And the vehicle "WW-TEST-0002" still has type "ELECTRIC_BIKE" and attributes "model=Original"

  @TEST_WW-62 @AC3
  Scenario: Editing type and attributes updates the inventory
    Given a registered vehicle with identifier "WW-TEST-0003", type "ELECTRIC_BIKE" and attributes "model=Before"
    When I change vehicle "WW-TEST-0003" to type "CARGO_BIKE" and attributes "model=After"
    Then the response status is 200
    And the vehicle "WW-TEST-0003" has type "CARGO_BIKE" and attributes "model=After"

  @TEST_WW-63 @AC4
  Scenario: A registered vehicle is listed exactly once
    Given a registered vehicle with identifier "WW-TEST-0004", type "ELECTRIC_BIKE" and attributes "model=Once"
    When I list the vehicles
    Then the inventory contains "WW-TEST-0004" exactly 1 time with state "AVAILABLE"

  @TEST_WW-64 @AC5
  Scenario Outline: Invalid registrations fail with field-level errors and change nothing
    When I register a vehicle with identifier "<identifier>", type "<type>" and attributes "model=Invalid"
    Then the response status is 422
    And the error code is "VALIDATION_FAILED"
    And the error lists field "<field>"
    And the inventory does not contain "<identifier>"

    Examples:
      | identifier   | type          | field      |
      | WW-TEST-0005 | HOVERBOARD    | type       |
      |              | ELECTRIC_BIKE | identifier |

  @TEST_WW-65 @AC6
  Scenario: Editing metadata of a reserved vehicle keeps its reservation and state
    # The type is kept: changing the type of a non-AVAILABLE vehicle is rejected (VEHICLE_TYPE_LOCKED, proposed rule).
    Given a vehicle "WW-TEST-0006" in state "RESERVED"
    When I change vehicle "WW-TEST-0006" to type "ELECTRIC_BIKE" and attributes "model=Edited"
    Then the response status is 200
    And the vehicle "WW-TEST-0006" has state "RESERVED"
    And the vehicle "WW-TEST-0006" has type "ELECTRIC_BIKE" and attributes "model=Edited"

  @TEST_WW-66 @AC7
  Scenario: A client manager of another organization cannot read the inventory
    # rui.tavares (Hospital da Ria) is the unrelated manager; the vehicle belongs to a second, synthetic organization.
    Given a registered vehicle with identifier "WW-TEST-0007", type "ELECTRIC_BIKE" and attributes "model=Private"
    And the vehicle "WW-TEST-0007" is allocated to another client organization
    And I am signed in as a client manager of an unrelated organization
    When I list the vehicles
    Then the response status is 200
    And the response does not mention "WW-TEST-0007"
    # Positive controls: the vehicle exists and is visible to its owner and to the fleet manager.
    And the client manager of that organization sees "WW-TEST-0007" in the inventory
    And the fleet manager sees "WW-TEST-0007" in the inventory

  # ---- Scenarios below align the implementation with ADR 0013 and the PROPOSED hypotheses H6 and H13 of
  # ---- doc/content/requirements/vehicle-contract.md. They have NO @TEST_ tag on purpose: no Xray test exists for
  # ---- them and keys are not invented. They need Product Owner / QA confirmation before they become acceptance criteria.

  @AC1 @ADR-0013
  Scenario: A new vehicle is inactive while its state is available
    When I register a vehicle with identifier "WW-TEST-0008", type "ELECTRIC_BIKE" and attributes "model=Test-E1"
    Then the response status is 201
    And the vehicle "WW-TEST-0008" has state "AVAILABLE"
    And the vehicle "WW-TEST-0008" is inactive

  @AC2 @H6-proposed
  Scenario: An identifier that differs only by case is a duplicate
    Given a registered vehicle with identifier "WW-TEST-0009", type "ELECTRIC_BIKE" and attributes "model=Original"
    When I register a vehicle with identifier "ww-test-0009", type "CARGO_BIKE" and attributes "model=Intruder"
    Then the response status is 409
    And the error code is "VEHICLE_IDENTIFIER_TAKEN"
    And the vehicle "WW-TEST-0009" still has type "ELECTRIC_BIKE" and attributes "model=Original"

  @AC3 @H13-proposed
  Scenario: An edit without a version is rejected and changes nothing
    Given a registered vehicle with identifier "WW-TEST-0010", type "ELECTRIC_BIKE" and attributes "model=Before"
    When I change vehicle "WW-TEST-0010" to type "ELECTRIC_BIKE" and attributes "model=After" without a version
    Then the response status is 422
    And the error code is "VALIDATION_FAILED"
    And the error lists field "version"
    And the vehicle "WW-TEST-0010" still has type "ELECTRIC_BIKE" and attributes "model=Before"

  @AC3 @H13-proposed
  Scenario: An edit with a stale version is rejected and the other edit is kept
    Given a registered vehicle with identifier "WW-TEST-0011", type "ELECTRIC_BIKE" and attributes "model=Before"
    And I change vehicle "WW-TEST-0011" to type "ELECTRIC_BIKE" and attributes "model=Theirs"
    When I change vehicle "WW-TEST-0011" to type "ELECTRIC_BIKE" and attributes "model=Mine" with version 0
    Then the response status is 409
    And the error code is "VEHICLE_VERSION_CONFLICT"
    And the vehicle "WW-TEST-0011" still has type "ELECTRIC_BIKE" and attributes "model=Theirs"
