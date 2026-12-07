> Status: Draft for review, not approved. Prepared 2026-12-07.

# Traceability: WW-117 — Technical metrics

**These are test designs, not executed tests.** No Xray Test has been split for WW-117. The umbrella Test [WW-121](https://work-wheels-tqs.atlassian.net/browse/WW-121) ("AT-US25 — Technical metrics shown per window; unavailable source never shown as healthy") is not executed and carries `split-per-ac`. The per-criterion Tests below are proposed titles for QA to create. Their keys are pending.

| Jira AC | Requirements | Spec FR | Proposed Gherkin scenario | Umbrella Test | Proposed per-criterion Test (to be created by QA) | Tags |
| --- | --- | --- | --- | --- | --- | --- |
| AC1 For the selected period: API p95 latency, error rate with request count, telemetry lag p95, each with sample count | FR-C5; SLO1/2/3/5 definitions; Table 4.3; ADR 0008 | FR-001–FR-004 | *Technical metrics for a period*: Given recorded metrics for the last hour, When a client manager requests the technical metrics for that hour, Then the response shows API p95 latency, error rate with its request count and telemetry lag p95, each with its sample count | WW-121 (scenario 1) | "Technical metrics panel shows the three values with sample counts for the selected period" | `@REQ_WW-117 @TEST_<pending>` |
| AC2 Source down or too few samples → "unavailable", never 0 or "healthy" | FR-C5; N6; ADR 0008; QA §4.3 | FR-005, FR-006 | *Source down*: Given the metrics source does not answer, When the panel is requested, Then every value is "unavailable" with reason "source unavailable". *Too few samples*: Given telemetry lag has fewer samples than the minimum, When the panel is requested, Then telemetry lag is "unavailable" with reason "too few samples" and the other values are shown | WW-121 (scenario 2) | "Unavailable metrics source shows 'unavailable', never 0"; "Metric below the minimum sample count shows 'unavailable'" | `@REQ_WW-117 @TEST_<pending>` |
| AC3 Values match the Prometheus queries for the same period | Table 4.5 Metrics row; ADR 0008 | FR-007 | *Values equal PromQL*: Given a fixture series whose p95, rate and counts are known, When the panel is requested for the fixture period, Then each value and sample count equals the expected query result | WW-121 (scenario 1, partly) | "Panel values equal the documented PromQL results for the same period" | `@REQ_WW-117 @TEST_<pending>` |
| AC4 Client managers, operators and admins see the panel; employees don't | FR-C5; FR-M3; ADR 0014; ADR 0016 | FR-008, FR-011 | *Allowed roles* (Scenario Outline: client manager, fleet manager, admin → 200). *Employee refused*: Given a signed-in employee, When they request the panel, Then the answer is 403 | WW-121 (scenario 3 covers only the employee) | "Client manager, operator and admin can open the technical metrics panel"; "Employee is refused the technical metrics panel" | `@REQ_WW-117 @TEST_<pending>` |
| AC5 Metric labels contain no tenant or personal data | ADR 0008; Spec §4.3 | FR-009, FR-010 | *No tenant labels*: Given requests and telemetry from two organizations, When the exported metrics are scraped, Then no label value contains an organization, department, user, e-mail or vehicle identifier | WW-121 (scenario 4) | "Exported metric labels contain no tenant or personal data" | `@REQ_WW-117 @TEST_<pending>` |

## Where the umbrella Test differs from the story

- WW-121 scenario 3 covers only the employee 403. AC4's allowed roles (operator, admin) are not covered.
- WW-121 has no case for one metric unavailable while the others are shown, and none for period validation.
- WW-121 scenario 1 says "when the client manager opens the panel". Whether the client manager sees platform-wide or tenant values is open (RQ1).
- WW-97 (WW-90's umbrella) still mentions "technical metrics unknown when data missing"; after the 29 Nov split that belongs to WW-121.

## Existing evidence

None. WW-117 is To Do; no code, test run or Xray execution exists for it.
