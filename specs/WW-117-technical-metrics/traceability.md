> Status: Draft — review consolidated 2026-12-07; not approved. Pending: XD-18.

# Traceability: WW-117 — Technical metrics

**These are test designs, not executed tests.** No Xray Test has been split for WW-117. The umbrella Test [WW-121](https://work-wheels-tqs.atlassian.net/browse/WW-121) ("AT-US25 — Technical metrics shown per window; unavailable source never shown as healthy") is not executed and carries `split-per-ac`. Per-criterion Tests below are proposed titles for QA; keys pending.

| Jira AC | Requirements | Spec FR | Proposed Gherkin scenario | Umbrella Test | Proposed per-criterion Test | Tags |
| --- | --- | --- | --- | --- | --- | --- |
| AC1 For the selected period: API p95 latency, error rate with request count, telemetry lag p95, each with sample count | FR-C5; SLO1/2/3/5 definitions; Table 4.3; ADR 0008 | FR-001–FR-004 | *Technical metrics for a period*: Given recorded metrics for the last hour, When a client manager requests the technical metrics for that hour, Then the response shows API p95 latency, error rate with its request count and telemetry lag p95, each with its sample count | WW-121 (scenario 1) | "Technical metrics panel shows the three values with sample counts for the selected period" | `@REQ_WW-117 @TEST_<pending>` |
| AC2 Source down or too few samples → "unavailable", never 0 or "healthy" (+ RQ11 coverage) | FR-C5; N6; ADR 0008; QA §4.3 | FR-005–FR-007 | *Source down*: all `SOURCE_UNAVAILABLE`. *Too few samples*: Given telemetry lag has 99 samples, Then it is `INSUFFICIENT_SAMPLES` and the others are shown. *Low coverage*: Given data collected for 89 % of the period, Then `INSUFFICIENT_COVERAGE` | WW-121 (scenario 2) | "Unavailable source shows 'unavailable', never 0"; "Metric below 100 samples shows 'unavailable'"; "Metric collected for under 90 % of the period shows 'unavailable'" | `@REQ_WW-117 @TEST_<pending>` |
| AC3 Values match the Prometheus queries for the same period | Table 4.5; ADR 0008 | FR-008 | *Values equal PromQL*: Given deterministic series with known p95, rate and counts, When the panel is requested for that period (and organization), Then each value and count equals the expected query result | WW-121 (scenario 1, partly) | "Panel values equal the documented PromQL results for the same period and scope" | `@REQ_WW-117 @TEST_<pending>` |
| AC4 Client managers, operators and admins see the panel; employees don't | FR-C5; FR-M2; FR-M3; ADR 0014; ADR 0016 | FR-009, FR-011, FR-013 | *Allowed roles* (Outline: client manager → organization scope; fleet manager, admin → platform). *Refused* (Outline: employee, technician → 403) | WW-121 (scenario 3 covers only the employee) | "Client manager, operator and admin can open the panel with their scope"; "Employee and technician are refused the panel" | `@REQ_WW-117 @TEST_<pending>` |
| AC5 Metric labels contain no tenant or personal data — **contradicted by FR-010; rewording Pending (XD-18)** | ADR 0008; Product Specification data section; QA §4.3 | FR-012 | As written: no tenant or personal data in labels. Proposed: no personal data; only the `organization` identifier on the two allowed meters | WW-121 (scenario 4) — needs update after XD-18 | "Exported metric labels contain no personal data and only the allowed tenant identifier" | `@REQ_WW-117 @TEST_<pending>` |
| FR-015 Platform health for fleet manager and admin (Developer contract with WW-86, same author; extra, no Jira AC) | FR-M3; ADR 0008 | FR-015 | *Platform health by role* (Outline): Given the backend health indicator reports `UP`, `DOWN`, `OUT_OF_SERVICE` or no answer in time, When a fleet manager or admin requests the technical metrics, Then `platformHealth` is `UP`, `DOWN`, `DOWN` or `UNKNOWN`; When a client manager requests them, Then the response has no `platformHealth`; Given Prometheus is down, Then `platformHealth` is unchanged | none | "Fleet manager and admin see platform health; client manager does not; DOWN and UNKNOWN never shown as healthy" | `@REQ_WW-117 @TEST_<pending>` |
| Proposed AC6 Client manager sees only their organization — **Pending PO approval (XD-18)** | UC10; US21; N6; BR17; ADR 0016 | FR-010, FR-011 | *Isolation*: Given organizations A and B with different traffic, When client manager of A opens the panel, Then only A's figures are shown; When they ask for B, Then 404 like an unknown organization | none yet | "Client manager sees technical metrics only for their organization" | `@REQ_WW-117 @TEST_<pending>` |

## Where the umbrella Test differs from the story

- WW-121 scenario 3 covers only the employee 403, not operator, admin or technician.
- WW-121 has no case for partial unavailability, coverage, period presets, organization isolation or `platformHealth` (FR-015).
- WW-121 scenario 4 checks "no tenant data in labels"; it must change if the AC5 rewording is approved.
- WW-97 (WW-90's umbrella) still mentions "technical metrics unknown when data missing"; after the 29 Nov split that belongs to WW-121.

## Existing evidence

None. WW-117 is To Do; no code, test run or Xray execution exists for it.
