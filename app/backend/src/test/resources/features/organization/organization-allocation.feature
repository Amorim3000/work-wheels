# Executable subset of specs/WW-13-client-organizations/test-design/WW-13.feature. The literal Jira AC1 and the
# other @pending_po scenarios stay in the design: they are not executed, skipped or claimed here.
# Staged wording (XD-06) is pending PO approval. Concurrency is proved by VehicleAllocationConcurrencyIT.
@REQ_WW-13
Feature: Create client organizations and allocate vehicles

  Background:
    Given I am signed in as the operator

  @REQ_WW-13 @TEST_pending
  Scenario: The operator sets up a new client organization in stages
    Given the operator creates a new client organization "Nova"
    When I allocate 1 vehicles to "Nova"
    Then the allocation answers status 409, code "HUB_CAPACITY_BELOW_FLEET" and warning "(none)"
    Given I register a hub with 40 places for "Nova"
    And there are 3 more pool vehicles
    When I allocate 3 vehicles to "Nova"
    Then 3 vehicles are allocated without warnings
    And "Nova" now counts 3 allocated vehicles
    When I invite a Client Manager of "Nova"
    Then the invitation is accepted by the system

  @REQ_WW-13 @BR23 @TEST_pending
  Scenario Outline: Allocation against hubs of 80 places with 50 allocated vehicles
    Given the client organization "Acme" has 80 hub places and 50 allocated vehicles
    And there are 40 more pool vehicles
    When I allocate <k> vehicles to "Acme"
    Then the allocation answers status <status>, code "<code>" and warning "<warning>"
    And "Acme" now counts <after> allocated vehicles

    Examples:
      | k  | status | code                     | warning        | after |
      | 10 | 200    | (none)                   | (none)         | 60    |
      | 11 | 200    | (none)                   | HUB_MARGIN_LOW | 61    |
      | 30 | 200    | (none)                   | HUB_MARGIN_LOW | 80    |
      | 31 | 409    | HUB_CAPACITY_BELOW_FLEET | (none)         | 50    |

  @REQ_WW-13 @TEST_pending
  Scenario: A short pool allocates nothing and says how many are available
    Given the client organization "Acme" has 80 hub places and 0 allocated vehicles
    And there are 2 more pool vehicles
    When I allocate 3 vehicles to "Acme"
    Then the allocation answers status 409, code "INSUFFICIENT_VEHICLES" and warning "(none)"
    And the response reports 2 available vehicles
    And "Acme" now counts 0 allocated vehicles

  @REQ_WW-13 @TEST_pending
  Scenario: A Client Manager cannot allocate vehicles
    Given the client organization "Acme" has 80 hub places and 0 allocated vehicles
    And there are 2 more pool vehicles
    And I am signed in as the client manager of "Acme"
    When I allocate 1 vehicles to "Acme"
    Then the allocation answers status 403, code "ACCESS_DENIED" and warning "(none)"
