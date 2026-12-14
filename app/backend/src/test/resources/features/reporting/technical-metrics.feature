@REQ_WW-117
Feature: Technical metrics
  As a client manager, fleet manager or admin
  I want the technical numbers of a period with the evidence behind them
  So that missing data is never mistaken for a healthy service

  # The metrics source is a stand-in for the Prometheus HTTP API; the PromQL itself is proved by
  # promtool (app/monitoring/technical-metrics.test.yml). Per-organization figures wait for XD-18.

  Background:
    Given the metrics source answers every reading with 1000 samples and full coverage

  @TEST_WW-121 @AC1
  Scenario: A fleet manager sees the three values with their sample counts (AC1)
    Given I am signed in as a fleet manager
    When I ask for the technical metrics of "PT1H"
    Then the response status is 200
    And the metrics cover the whole platform
    And every technical metric is "AVAILABLE" with 1000 samples

  @TEST_WW-184 @AC2
  Scenario: The metrics source is down (AC2)
    Given I am signed in as a fleet manager
    And the metrics source is down
    When I ask for the technical metrics of "PT1H"
    Then the response status is 200
    And every technical metric is "SOURCE_UNAVAILABLE" without a value

  @TEST_WW-184 @AC2
  Scenario: Fewer than 100 samples hide only the metrics they belong to (AC2)
    Given I am signed in as a fleet manager
    And the metrics source counts only 99 telemetry messages
    When I ask for the technical metrics of "PT1H"
    Then the technical metric "telemetryLagP95" is "INSUFFICIENT_SAMPLES" without a value
    And the technical metric "apiLatencyP95" is "AVAILABLE"

  @TEST_WW-186 @AC4
  Scenario Outline: Employees and technicians are refused (AC4)
    Given I am signed in as <caller>
    When I ask for the technical metrics of "PT1H"
    Then the response status is 403
    And the metrics source was not asked

    Examples:
      | caller      |
      | an employee |
      | an operator technician |

  @TEST_WW-186 @AC4 @pending_po
  Scenario: A client manager sees no platform numbers while XD-18 is open (AC4)
    Given I am signed in as a client manager of an unrelated organization
    When I ask for the technical metrics of "PT1H"
    Then the response status is 200
    And every technical metric is "SCOPE_NOT_COLLECTED" without a value
    And the metrics source was not asked
