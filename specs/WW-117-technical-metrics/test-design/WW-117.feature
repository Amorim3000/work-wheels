@REQ_WW-117
Feature: Technical metrics in the client backoffice (US25)
  As a client manager, fleet manager or admin
  I want to see API p95 latency, error rate and telemetry lag p95 for a period, each with its sample count
  So that I can check the technical side of the service, and never mistake missing data for a healthy service

  # Independent test design, 2026-12-11. Derived from specs/WW-117-technical-metrics/spec.md, contracts/technical-metrics-api.md,
  # contracts/metrics-source-port.md, data-model.md, the register review-decisions-i4.md (XD-14, XD-16, XD-18), ADR 0008 and
  # the product baseline (SLO3, SLO5, BR5). Not derived from any implementation. Nothing here has run.
  #
  # Tags: @REQ_WW-117 on the feature; on each scenario exactly one @TEST_pending and the stable AC id (@AC1..@AC5, @AC6 for
  # the proposed criterion) or @FR-015 (platformHealth, developer contract with WW-86, no Jira AC). @pending_po: XD-18 is not
  # decided; the oracle follows the official rule (ADR 0008 and AC5 as written: no tenant data in metrics), and the proposal
  # with its oracle is in a comment. When copied under app/, add @wip until implemented.
  #
  # The metrics source is a WireMock stub of the Prometheus HTTP API (GET /api/v1/query), never a real Prometheus (RQ8).
  # The stub answers by metric reading, matched on the metric name and range in the PromQL text of contracts/metrics-source-port.md:
  #   apiP95        histogram_quantile over workwheels_api_requests_seconds_bucket          (seconds)
  #   apiCount      sum(increase(workwheels_api_requests_seconds_count ...)) or vector(0)
  #   errorRatio    the 5xx / all ratio over workwheels_api_requests_seconds_count
  #   lagP95        histogram_quantile over telemetry_lag_seconds_bucket                    (seconds)
  #   lagCount      sum(increase(telemetry_lag_seconds_count ...)) or vector(0)
  #   apiCoverage   clamp_max(... workwheels_technical_metrics_instrumentation ...)
  #   mqttCoverage  clamp_max(... telemetry_mqtt_subscribed ...)
  # A value "empty" means a vector with no sample; "NaN", "+Inf", "-Inf" are Prometheus string values.
  # Telemetry coverage is min(apiCoverage, mqttCoverage), taken in the backend. Thresholds: 100 samples, 0.90 coverage,
  # 500 ms source budget (configurable; reviewer decisions RQ2, RQ11, RQ9).
  # The clock is fixed at 2026-12-07T10:00:00Z (epoch 1796637600) unless a scenario says otherwise.

  Background:
    Given the clock is "2026-12-07T10:00:00Z"
    And the metrics source stub is the configured Prometheus base URL

  # ---------------------------------------------------------------------------------------------------------------
  # AC1 — for the selected period: API p95 latency, error rate with its request count, telemetry lag p95, each with samples
  # ---------------------------------------------------------------------------------------------------------------

  @TEST_pending @AC1
  Scenario: The panel shows the three values with their sample counts for the selected period
    Given the metrics source answers:
      | reading      | result |
      | apiP95       | 0.182  |
      | apiCount     | 2150.6 |
      | errorRatio   | 0.0014 |
      | lagP95       | 1.8    |
      | lagCount     | 4321.2 |
      | apiCoverage  | 0.98   |
      | mqttCoverage | 0.97   |
    And I am signed in as a fleet manager
    When I request the technical metrics for period "PT1H"
    Then the response status is 200
    And the response has from "2026-12-07T09:00:00Z", to "2026-12-07T10:00:00Z", period "PT1H" and scope type "PLATFORM"
    And the metrics are:
      | metric          | status    | value  | unit  | sampleCount | sampleCountEstimated | coverage |
      | apiLatencyP95   | AVAILABLE | 182.0  | ms    | 2150        | true                 | 0.98     |
      | errorRate       | AVAILABLE | 0.0014 | ratio | 2150        | true                 | 0.98     |
      | telemetryLagP95 | AVAILABLE | 1800.0 | ms    | 4321        | true                 | 0.97     |

  @TEST_pending @AC1
  Scenario Outline: Each preset resolves to a window ending at the request time, and every query uses that window
    Given the metrics source answers every reading with enough samples and coverage
    And I am signed in as a fleet manager
    When I request the technical metrics for period "<period>"
    Then the response has from "<from>", to "2026-12-07T10:00:00Z" and period "<resolved>"
    And every query received by the metrics source has time "1796637600" and range "[<range>s]"

    Examples:
      | period | resolved | from                 | range  |
      | PT15M  | PT15M    | 2026-12-07T09:45:00Z | 900    |
      | PT1H   | PT1H     | 2026-12-07T09:00:00Z | 3600   |
      | PT24H  | PT24H    | 2026-12-06T10:00:00Z | 86400  |
      | P7D    | P7D      | 2026-11-30T10:00:00Z | 604800 |

  @TEST_pending @AC1
  Scenario: Without a period the default is the last hour
    Given the metrics source answers every reading with enough samples and coverage
    And I am signed in as a fleet manager
    When I request the technical metrics without a period
    Then the response has from "2026-12-07T09:00:00Z", to "2026-12-07T10:00:00Z" and period "PT1H"

  @TEST_pending @AC1
  Scenario: The window end is the request time truncated to whole seconds
    Given the clock is "2026-12-07T10:00:00.750Z"
    And the metrics source answers every reading with enough samples and coverage
    And I am signed in as a fleet manager
    When I request the technical metrics for period "PT1H"
    Then the response has from "2026-12-07T09:00:00Z" and to "2026-12-07T10:00:00Z"

  @TEST_pending @AC1
  Scenario Outline: A period that is not a preset is a validation failure and queries nothing
    Given I am signed in as a fleet manager
    When I request the technical metrics for period "<period>"
    Then the response status is 422
    And the error code is "VALIDATION_FAILED"
    And the error lists field "period"
    And the metrics source received no query

    Examples:
      | period    |
      | PT2H      |
      | P30D      |
      | yesterday |

  @TEST_pending @AC1
  Scenario: A real 0 % error rate over enough requests is shown as 0, not as unavailable
    # The server_error="true" series may never have existed; the query's "or vector(0)" makes it 0 (metrics-source-port.md).
    Given the metrics source answers every reading with enough samples and coverage
    And the metrics source answers "apiCount" with "150" and "errorRatio" with "0"
    And I am signed in as a fleet manager
    When I request the technical metrics for period "PT1H"
    Then the metric "errorRate" has status "AVAILABLE", value 0 and sampleCount 150

  @TEST_pending @AC1
  Scenario: An error rate where every request failed is 1
    Given the metrics source answers every reading with enough samples and coverage
    And the metrics source answers "apiCount" with "200" and "errorRatio" with "1"
    And I am signed in as a fleet manager
    When I request the technical metrics for period "PT1H"
    Then the metric "errorRate" has status "AVAILABLE", value 1.0 and sampleCount 200

  # ---------------------------------------------------------------------------------------------------------------
  # AC2 — source down or too few samples: "unavailable", never 0 or healthy (+ RQ11 coverage)
  # ---------------------------------------------------------------------------------------------------------------

  @TEST_pending @AC2
  Scenario Outline: When the metrics source fails, every value is unavailable and the response is still 200
    Given the metrics source <failure> for every query
    And I am signed in as a fleet manager
    When I request the technical metrics for period "PT1H"
    Then the response status is 200
    And every metric has status "SOURCE_UNAVAILABLE", value null, sampleCount null and coverage null
    And no metric has value 0

    Examples:
      | failure                                        |
      | refuses the connection                         |
      | answers HTTP 500                               |
      | answers HTTP 503                               |
      | answers 200 with {"status":"error"}            |
      | answers 200 with an unparsable body            |
      | answers after 600 ms                           |

  @TEST_pending @AC2
  Scenario: Without a configured metrics source every value is unavailable
    Given no Prometheus base URL is configured
    And I am signed in as a fleet manager
    When I request the technical metrics for period "PT1H"
    Then the response status is 200
    And every metric has status "SOURCE_UNAVAILABLE"

  @TEST_pending @AC2
  Scenario: An answer just inside the 500 ms budget is used
    Given the metrics source answers every reading with enough samples and coverage after 400 ms
    And I am signed in as a fleet manager
    When I request the technical metrics for period "PT1H"
    Then every metric has status "AVAILABLE"

  @TEST_pending @AC2
  Scenario: When only the telemetry queries fail, only telemetry lag is unavailable
    Given the metrics source answers every reading with enough samples and coverage
    And the metrics source answers HTTP 500 for the "lagP95" and "lagCount" queries
    And I am signed in as a fleet manager
    When I request the technical metrics for period "PT1H"
    Then the metric "telemetryLagP95" has status "SOURCE_UNAVAILABLE"
    And the metrics "apiLatencyP95" and "errorRate" have status "AVAILABLE"

  @TEST_pending @AC2
  Scenario Outline: A metric below 100 samples is unavailable while the others keep their values
    Given the metrics source answers every reading with enough samples and coverage
    And the metrics source answers "lagCount" with "<count>"
    And I am signed in as a fleet manager
    When I request the technical metrics for period "PT1H"
    Then the metric "telemetryLagP95" has status "<status>" and sampleCount <shown>
    And the metrics "apiLatencyP95" and "errorRate" have status "AVAILABLE"

    Examples:
      | count | status               | shown |
      | 0     | INSUFFICIENT_SAMPLES | 0     |
      | 99    | INSUFFICIENT_SAMPLES | 99    |
      | 99.6  | INSUFFICIENT_SAMPLES | 99    |
      | 100   | AVAILABLE            | 100   |
      | 100.4 | AVAILABLE            | 100   |

  @TEST_pending @AC2
  Scenario: With zero requests in the period, latency and error rate are unavailable, never 0 %
    Given the metrics source answers every reading with enough samples and coverage
    And the metrics source answers "apiCount" with "0", "apiP95" with "empty" and "errorRatio" with "empty"
    And I am signed in as a fleet manager
    When I request the technical metrics for period "PT1H"
    Then the metrics "apiLatencyP95" and "errorRate" have status "INSUFFICIENT_SAMPLES", value null and sampleCount 0

  @TEST_pending @AC2
  Scenario Outline: A metric collected for less than 90 % of the period is unavailable
    Given the metrics source answers every reading with enough samples and coverage
    And the metrics source answers "apiCoverage" with "<api>" and "mqttCoverage" with "<mqtt>"
    And I am signed in as a fleet manager
    When I request the technical metrics for period "PT1H"
    Then the metrics have:
      | metric          | status      | coverage      |
      | apiLatencyP95   | <apiStatus> | <apiShown>    |
      | errorRate       | <apiStatus> | <apiShown>    |
      | telemetryLagP95 | <lagStatus> | <lagCoverage> |

    # An empty coverage result reads as 0 (metrics-source-port.md): marker never existed, period before the release.
    Examples:
      | api   | mqtt  | apiStatus             | apiShown | lagStatus             | lagCoverage |
      | 0.89  | 1     | INSUFFICIENT_COVERAGE | 0.89     | INSUFFICIENT_COVERAGE | 0.89        |
      | 0.90  | 1     | AVAILABLE             | 0.90     | AVAILABLE             | 0.90        |
      | 0.98  | 0.85  | AVAILABLE             | 0.98     | INSUFFICIENT_COVERAGE | 0.85        |
      | 0.98  | 0.90  | AVAILABLE             | 0.98     | AVAILABLE             | 0.90        |
      | 1     | empty | AVAILABLE             | 1        | INSUFFICIENT_COVERAGE | 0           |
      | empty | 1     | INSUFFICIENT_COVERAGE | 0        | INSUFFICIENT_COVERAGE | 0           |

  @TEST_pending @AC2
  Scenario Outline: An invalid value with enough samples and coverage is unavailable, never shown
    Given the metrics source answers every reading with enough samples and coverage
    And the metrics source answers "<reading>" with "<result>"
    And I am signed in as a fleet manager
    When I request the technical metrics for period "PT1H"
    Then the metric "<metric>" has status "SOURCE_UNAVAILABLE" and value null

    Examples:
      | reading    | result | metric          |
      | apiP95     | empty  | apiLatencyP95   |
      | apiP95     | NaN    | apiLatencyP95   |
      | apiP95     | +Inf   | apiLatencyP95   |
      | lagP95     | -Inf   | telemetryLagP95 |
      | lagP95     | -0.1   | telemetryLagP95 |
      | errorRatio | 1.2    | errorRate       |
      | errorRatio | NaN    | errorRate       |

  @TEST_pending @AC2
  Scenario Outline: The order of states: unreachable, then coverage, then samples, then invalid value
    Given the metrics source answers every reading with enough samples and coverage
    And the metrics source answers "lagP95" with "<value>", "lagCount" with "<count>" and "mqttCoverage" with "<coverage>"
    And I am signed in as a fleet manager
    When I request the technical metrics for period "PT1H"
    Then the metric "telemetryLagP95" has status "<status>"

    Examples:
      | value | count | coverage | status                |
      | NaN   | 50    | 0.5      | INSUFFICIENT_COVERAGE |
      | NaN   | 50    | 1        | INSUFFICIENT_SAMPLES  |
      | empty | 0     | 1        | INSUFFICIENT_SAMPLES  |
      | NaN   | 500   | 1        | SOURCE_UNAVAILABLE    |
      | 2.5   | 500   | 1        | AVAILABLE             |

  # ---------------------------------------------------------------------------------------------------------------
  # AC3 — values match the Prometheus queries for the same period
  # ---------------------------------------------------------------------------------------------------------------

  @TEST_pending @AC3
  Scenario: Every query sent is one of the documented expressions, for the same window
    # The exact strings are proved by the golden-string unit test that shares its inputs with the promtool file
    # (app/monitoring/technical-metrics.test.yml); this scenario checks the HTTP side for the platform scope.
    Given the metrics source answers every reading with enough samples and coverage
    And I am signed in as a fleet manager
    When I request the technical metrics for period "PT1H"
    Then the metrics source received exactly one query for each reading "apiP95, apiCount, errorRatio, lagP95, lagCount, apiCoverage, mqttCoverage"
    And each query equals the documented expression of contracts/metrics-source-port.md for platform scope, R = 3600 and S = 15
    And no query contains a label matcher other than job="backend" and, for errorRatio, server_error="true"

  @TEST_pending @AC3
  Scenario: The values shown are the query results, converted only as documented
    # Conversion: seconds to milliseconds for p95 values; floor of the counts; ratio unchanged; coverage unchanged.
    # Decimal values are compared with a relative tolerance of 1e-9 (binary floating point), integers exactly.
    Given the metrics source answers:
      | reading      | result   |
      | apiP95       | 0.30001  |
      | apiCount     | 12345.99 |
      | errorRatio   | 0.25     |
      | lagP95       | 4.999    |
      | lagCount     | 100.0    |
      | apiCoverage  | 1        |
      | mqttCoverage | 0.95     |
    And I am signed in as an admin
    When I request the technical metrics for period "PT24H"
    Then the metrics are:
      | metric          | status    | value   | sampleCount | coverage |
      | apiLatencyP95   | AVAILABLE | 300.01  | 12345       | 1        |
      | errorRate       | AVAILABLE | 0.25    | 12345       | 1        |
      | telemetryLagP95 | AVAILABLE | 4999.0  | 100         | 0.95     |

  @TEST_pending @AC3 @pending_po
  Scenario: A client manager's queries (XD-18)
    # Official rule (ADR 0008, AC5 as written): metrics carry no tenant data, so no query can select one organization.
    # Proposal (Pending PO approval, XD-18; FR-010) — oracle if accepted:
    #   Then every apiP95, apiCount, errorRatio, lagP95 and lagCount query contains organization="{Org A id}"
    #   And no query contains the id of "Org B"
    #   And the response scope is type "ORGANIZATION" with organizationId "{Org A id}"
    Given the metrics source answers every reading with enough samples and coverage
    And I am signed in as the client manager of "Org A"
    When I request the technical metrics for period "PT1H"
    Then the response status is 200
    And no query received by the metrics source contains an "organization" label matcher

  # ---------------------------------------------------------------------------------------------------------------
  # AC4 — client managers, operators and admins see the panel; employees (and technicians) do not
  # ---------------------------------------------------------------------------------------------------------------

  @TEST_pending @AC4
  Scenario Outline: Client managers, fleet managers and admins see the panel
    Given the metrics source answers every reading with enough samples and coverage
    And I am signed in as <caller>
    When I request the technical metrics for period "PT1H"
    Then the response status is 200
    And the response has the metrics "apiLatencyP95", "errorRate" and "telemetryLagP95"

    Examples:
      | caller                                   |
      | the client manager of "Org A"            |
      | a fleet manager                          |
      | an admin                                 |
      | the FLEET_MANAGER + ADMIN identity       |
      | a CLIENT_MANAGER + EMPLOYEE of "Org A"   |

  @TEST_pending @AC4
  Scenario Outline: Fleet managers and admins see the whole platform
    Given the metrics source answers every reading with enough samples and coverage
    And I am signed in as <caller>
    When I request the technical metrics for period "PT1H"
    Then the response scope is type "PLATFORM"

    Examples:
      | caller                             |
      | a fleet manager                    |
      | an admin                           |
      | the FLEET_MANAGER + ADMIN identity |

  @TEST_pending @AC4
  Scenario Outline: Employees and technicians are refused and nothing is queried
    Given I am signed in as <caller>
    When I request the technical metrics for period "PT1H"
    Then the response status is 403
    And the error code is "ACCESS_DENIED"
    And the metrics source received no query

    Examples:
      | caller                    |
      | an employee of "Org A"    |
      | a technician              |

  @TEST_pending @AC4
  Scenario: Without credentials the request is unauthenticated
    When I request the technical metrics for period "PT1H" without credentials
    Then the response status is 401
    And the error code is "UNAUTHENTICATED"

  @TEST_pending @AC4
  Scenario: A clientId that is not a UUID is a validation failure
    Given I am signed in as a fleet manager
    When I request the technical metrics for period "PT1H" and clientId "org-a"
    Then the response status is 422
    And the error code is "VALIDATION_FAILED"
    And the error lists field "clientId"

  @TEST_pending @AC4 @pending_po
  Scenario Outline: A fleet manager or admin asks for one organization's figures (XD-18)
    # Interim contract until XD-18 is decided: 422 VALIDATION_FAILED. Official rule: no tenant data, so no selection.
    # Proposal (register story-level item: fleet manager yes, ADMIN no) — oracle if accepted:
    #   fleet manager: 200 with scope ORGANIZATION "{Org A id}"; unknown UUID → 404 ORGANIZATION_NOT_FOUND
    #   admin: unchanged (422) or 403 — to be fixed by the decision
    Given I am signed in as <caller>
    When I request the technical metrics for period "PT1H" and clientId "{Org A id}"
    Then the response status is 422
    And the error code is "VALIDATION_FAILED"
    And the metrics source received no query

    Examples:
      | caller          |
      | a fleet manager |
      | an admin        |

  @TEST_pending @AC4 @pending_po
  Scenario: A client manager whose account resolves to no organization (XD-18, FR-010)
    # Fixture only: a CLIENT_MANAGER membership row with organization_id NULL (the schema allows it).
    # Official rule: none specific; default deny (ADR 0016) applies. Proposal FR-010 — the same oracle: 403, no platform values.
    Given I am signed in as a client manager whose membership has no organization
    When I request the technical metrics for period "PT1H"
    Then the response status is 403
    And the error code is "ACCESS_DENIED"
    And the metrics source received no query

  # ---------------------------------------------------------------------------------------------------------------
  # AC5 — metric labels contain no tenant or personal data (official) / no personal data (proposed, XD-18)
  # ---------------------------------------------------------------------------------------------------------------

  @TEST_pending @AC5
  Scenario: After traffic from two organizations, no exported label holds personal data
    # True under the official AC5 and under the proposal. Values come from the fixture, so the scan is exact.
    Given "Org A" and "Org B" each have a client manager and an employee with known subject, name and e-mail
    And each organization has a vehicle with a known identifier that sends applied telemetry
    And each of those users has made requests to "/api/v1/me", "/api/v1/memberships/{subject}" and "/api/v1/vehicles"
    When the exported metrics are read from "/actuator/prometheus"
    Then no label value equals or contains any of the fixture's subjects, names, e-mails, department names, vehicle identifiers, vehicle ids, booking ids or bearer tokens
    And every "uri" label of "http_server_requests_seconds" is a route template, never a concrete path
    And "http_server_requests_seconds_bucket" has no "organization" label

  @TEST_pending @AC5 @pending_po
  Scenario: After traffic from two organizations, no exported label holds tenant data (AC5 as written, XD-18)
    # Official rule: Jira AC5 and ADR 0008 — "Metric labels contain no tenant or personal data".
    # Proposal (Pending PO approval, XD-18; proposed AC5) — oracle if accepted:
    #   Then the only label holding tenant data is "organization", and only on "workwheels_api_requests_seconds_*" and
    #   "telemetry_lag_seconds_*"
    #   And its values are only the ids of "Org A" and "Org B" and the literal "none" — never an organization name
    Given the traffic of the previous scenario
    When the exported metrics are read from "/actuator/prometheus"
    Then no label value equals or contains the id or the name of "Org A" or "Org B"

  @TEST_pending @AC5
  Scenario: The new meters are exported with the agreed buckets
    # Contract with WW-84 and WW-28 (RQ6): SLO thresholds are bucket edges, so "below the SLO" is read exactly.
    Given the application has served at least one "/api/v1/me" request and applied one telemetry message
    When the exported metrics are read from "/actuator/prometheus"
    # "le" values are compared numerically (Micrometer prints 1.0 as "1.0").
    Then "http_server_requests_seconds_bucket" has the "le" values "0.05, 0.1, 0.2, 0.3, 0.5, 0.8, 1.0, 2.0, 5.0, 10.0, +Inf"
    And "telemetry_lag_seconds_bucket" has the "le" values "0.25, 0.5, 1.0, 2.0, 3.0, 5.0, 10.0, 30.0, 60.0, +Inf"
    And "workwheels_technical_metrics_instrumentation" is exported with value 1

  # ---------------------------------------------------------------------------------------------------------------
  # Proposed AC6 — a client manager sees only his organization (Pending PO approval, XD-18)
  # ---------------------------------------------------------------------------------------------------------------

  @TEST_pending @AC6 @pending_po
  Scenario: A client manager's figures are not broken down by organization under the official rule
    # Official rule: AC6 does not exist; ADR 0008 forbids tenant data in metrics, so a client manager can only see figures
    # that are the same for every organization (research R13 option D).
    # Proposal AC6 (Pending PO approval, XD-18) — oracle if accepted:
    #   Given the metrics source answers apiCount 1200 for organization "{Org A id}" and 9800 for "{Org B id}"
    #   Then the response scope is type "ORGANIZATION" with organizationId "{Org A id}"
    #   And the metric "apiLatencyP95" has sampleCount 1200
    #   And no query received by the metrics source contains the id of "Org B"
    Given the metrics source answers every reading with enough samples and coverage
    And I am signed in as the client manager of "Org A"
    When I request the technical metrics for period "PT1H"
    And the client manager of "Org B" requests the technical metrics for period "PT1H"
    Then both responses have the same metric values and sample counts

  @TEST_pending @AC6 @pending_po
  Scenario: A client manager asks for another organization's figures (XD-18, XD-14)
    # Official rule: no organization selection exists; the interim contract answers a clientId other than the caller's own
    # organization with 404 ORGANIZATION_NOT_FOUND, identical to an unknown organization (XD-14) — this holds under both.
    # Proposal AC6 — the same oracle, plus: a clientId equal to the caller's organization is served like no clientId.
    Given I am signed in as the client manager of "Org A"
    When I request the technical metrics for period "PT1H" and clientId "{Org B id}"
    And I request the technical metrics for period "PT1H" and clientId "{random UUID}"
    Then both responses have status 404 and error code "ORGANIZATION_NOT_FOUND"
    And both bodies are equal except for "instance"
    And the metrics source received no query

  # ---------------------------------------------------------------------------------------------------------------
  # FR-015 — platformHealth for fleet managers and admins (developer contract with WW-86; no Jira AC)
  # ---------------------------------------------------------------------------------------------------------------

  @TEST_pending @FR-015
  Scenario Outline: platformHealth reflects the backend's own health indicator
    Given the backend's aggregated health indicator <health>
    And the metrics source answers every reading with enough samples and coverage
    And I am signed in as <caller>
    When I request the technical metrics for period "PT1H"
    Then the response has platformHealth "<platformHealth>"

    Examples:
      | health                               | caller          | platformHealth |
      | reports UP                           | a fleet manager | UP             |
      | reports DOWN                         | a fleet manager | DOWN           |
      | reports OUT_OF_SERVICE               | an admin        | DOWN           |
      | reports UNKNOWN                      | an admin        | UNKNOWN        |
      | throws an error                      | a fleet manager | UNKNOWN        |
      | does not answer within the budget    | an admin        | UNKNOWN        |

  @TEST_pending @FR-015
  Scenario: A client manager does not receive platformHealth
    Given the backend's aggregated health indicator reports UP
    And I am signed in as the client manager of "Org A"
    When I request the technical metrics for period "PT1H"
    Then the response has no field "platformHealth"

  @TEST_pending @FR-015
  Scenario: A metrics-source outage does not change platformHealth
    Given the backend's aggregated health indicator reports UP
    And the metrics source refuses the connection for every query
    And I am signed in as a fleet manager
    When I request the technical metrics for period "PT1H"
    Then the response has platformHealth "UP"
    And every metric has status "SOURCE_UNAVAILABLE"
