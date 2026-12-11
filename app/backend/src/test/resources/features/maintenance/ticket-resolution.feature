@REQ_WW-35
Feature: Start and resolve maintenance tickets (US15)
  As a field technician
  I want to mark my tickets in progress or resolved
  So that vehicle availability reflects repairs without additional paperwork

  # Contract: PUT /api/v1/technician/tickets/{id}/status and the history routes (specs/WW-35-resolve-tickets/spec.md). The
  # The Xray Tests of the criteria are AT-US15-AC1 to AC5 = WW-159 to WW-163 (the umbrella Test WW-50 stays linked to the
  # story); every scenario carries the @TEST_ key of the Test of its criterion (the Xray import refuses untagged scenarios). The @ACn tags
  # follow the five criteria of the Jira issue, not the AC numbers of US15 (its offline queue is superseded by D-11). A vehicle
  # returns to available only when no blocking ticket or active blocking fault remains (BR18, W35-D5, W35-D6). Fixed
  # identifiers are unique to this file. Synthetic data only.

  Background:
    Given I am signed in as a fleet manager

  @TEST_WW-159 @AC1
  Scenario: Starting an assigned ticket records the time and the technician
    Given a registered vehicle with identifier "WW-RES-0001", type "ELECTRIC_BIKE" and attributes "model=Test-E1"
    And a blocking "BRAKES" ticket on vehicle "WW-RES-0001" assigned to technician "carlos.mendes"
    When technician "carlos.mendes" starts work on the "BRAKES" ticket of vehicle "WW-RES-0001"
    Then the response status is 200
    And the ticket is now "IN_PROGRESS"
    And the change is recorded with technician "carlos.mendes" and a time

  @TEST_WW-160 @AC2
  Scenario: With two blockers, resolving one keeps the vehicle in maintenance and resolving both returns it to available
    Given a registered vehicle with identifier "WW-RES-0011", type "ELECTRIC_BIKE" and attributes "model=Test-E1"
    And a blocking "BRAKES" ticket on vehicle "WW-RES-0011" assigned to technician "carlos.mendes"
    And a blocking "MOTOR" ticket on vehicle "WW-RES-0011" assigned to technician "carlos.mendes"
    And technician "carlos.mendes" has started the "BRAKES" ticket of vehicle "WW-RES-0011"
    And technician "carlos.mendes" has started the "MOTOR" ticket of vehicle "WW-RES-0011"
    When technician "carlos.mendes" resolves the "BRAKES" ticket of vehicle "WW-RES-0011"
    Then the response status is 200
    And the ticket is now "RESOLVED"
    And the change is recorded with technician "carlos.mendes" and a time
    And the vehicle release is "KEPT_BY_TICKET"
    And the stored vehicle "WW-RES-0011" has state "MAINTENANCE"
    When technician "carlos.mendes" resolves the "MOTOR" ticket of vehicle "WW-RES-0011"
    Then the vehicle release is "RELEASED"
    And the stored vehicle "WW-RES-0011" has state "AVAILABLE"

  @TEST_WW-160 @AC2
  Scenario: An active blocking fault keeps the vehicle in maintenance after its last ticket is resolved
    Given a registered vehicle with identifier "WW-RES-0012", type "ELECTRIC_BIKE" and attributes "model=Test-E1"
    And a blocking "BRAKES" ticket on vehicle "WW-RES-0012" assigned to technician "carlos.mendes"
    And technician "carlos.mendes" has started the "BRAKES" ticket of vehicle "WW-RES-0012"
    And vehicle "WW-RES-0012" reported battery 70 percent at hub "HUB-AVEIRO" 5 seconds ago with fault codes "E30"
    When technician "carlos.mendes" resolves the "BRAKES" ticket of vehicle "WW-RES-0012"
    Then the response status is 200
    And the ticket is now "RESOLVED"
    And the vehicle release is "KEPT_BY_FAULT"
    And the stored vehicle "WW-RES-0012" has state "MAINTENANCE"

  @TEST_WW-160 @AC2
  Scenario: An inactive vehicle becomes available but stays inactive, and a retired vehicle stays retired
    Given a registered vehicle with identifier "WW-RES-0013", type "ELECTRIC_BIKE" and attributes "model=Test-E1"
    And a registered vehicle with identifier "WW-RES-0014", type "ELECTRIC_BIKE" and attributes "model=Test-E1"
    And vehicle "WW-RES-0013" is inactive
    And a blocking "BRAKES" ticket on vehicle "WW-RES-0013" assigned to technician "carlos.mendes"
    And a blocking "BRAKES" ticket on vehicle "WW-RES-0014" assigned to technician "carlos.mendes"
    And technician "carlos.mendes" has started the "BRAKES" ticket of vehicle "WW-RES-0013"
    And technician "carlos.mendes" has started the "BRAKES" ticket of vehicle "WW-RES-0014"
    And vehicle "WW-RES-0014" has been retired
    When technician "carlos.mendes" resolves the "BRAKES" ticket of vehicle "WW-RES-0013"
    Then the vehicle release is "RELEASED"
    And the stored vehicle "WW-RES-0013" has state "AVAILABLE"
    And the stored vehicle "WW-RES-0013" is still inactive
    When technician "carlos.mendes" resolves the "BRAKES" ticket of vehicle "WW-RES-0014"
    Then the vehicle release is "NOT_IN_MAINTENANCE"
    And the stored vehicle "WW-RES-0014" has state "RETIRED"

  @TEST_WW-161 @AC3
  Scenario: Resolving a ticket that was not started is refused and the history is left untouched
    Given a registered vehicle with identifier "WW-RES-0021", type "ELECTRIC_BIKE" and attributes "model=Test-E1"
    And a blocking "BRAKES" ticket on vehicle "WW-RES-0021" assigned to technician "carlos.mendes"
    When technician "carlos.mendes" resolves the "BRAKES" ticket of vehicle "WW-RES-0021"
    Then the response status is 409
    And the error code is "TICKET_TRANSITION_INVALID"
    And the history of the "BRAKES" ticket of vehicle "WW-RES-0021" is "OPENED, ASSIGNED"
    And the stored vehicle "WW-RES-0021" has state "MAINTENANCE"

  @TEST_WW-161 @AC3
  Scenario: Another technician cannot change the ticket and the history is left untouched
    Given a registered vehicle with identifier "WW-RES-0022", type "ELECTRIC_BIKE" and attributes "model=Test-E1"
    And a blocking "BRAKES" ticket on vehicle "WW-RES-0022" assigned to technician "carlos.mendes"
    When technician "bruno.sousa" starts work on the "BRAKES" ticket of vehicle "WW-RES-0022"
    Then the response status is 404
    And the error code is "TICKET_NOT_FOUND"
    And the history of the "BRAKES" ticket of vehicle "WW-RES-0022" is "OPENED, ASSIGNED"

  @TEST_WW-162 @AC4
  Scenario: A retried update does not duplicate the history
    Given a registered vehicle with identifier "WW-RES-0031", type "ELECTRIC_BIKE" and attributes "model=Test-E1"
    And a blocking "BRAKES" ticket on vehicle "WW-RES-0031" assigned to technician "carlos.mendes"
    When technician "carlos.mendes" starts work on the "BRAKES" ticket of vehicle "WW-RES-0031"
    And the same request is sent again
    Then the response status is 200
    And the ticket is now "IN_PROGRESS"
    And no new change is recorded by this answer
    And the history of the "BRAKES" ticket of vehicle "WW-RES-0031" is "OPENED, ASSIGNED, IN_PROGRESS"

  @TEST_WW-163 @AC5
  Scenario: The ticket history shows every change with its time and user
    Given a registered vehicle with identifier "WW-RES-0041", type "ELECTRIC_BIKE" and attributes "model=Test-E1"
    And a blocking "BRAKES" ticket on vehicle "WW-RES-0041" assigned to technician "carlos.mendes"
    And technician "carlos.mendes" has started the "BRAKES" ticket of vehicle "WW-RES-0041"
    When technician "carlos.mendes" resolves the "BRAKES" ticket of vehicle "WW-RES-0041"
    Then the history of the "BRAKES" ticket of vehicle "WW-RES-0041" is "OPENED, ASSIGNED, IN_PROGRESS, RESOLVED"
    And every change of the "BRAKES" ticket of vehicle "WW-RES-0041" shows a time and a user, the last by "carlos.mendes"
