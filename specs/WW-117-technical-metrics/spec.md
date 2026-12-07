> Status: Draft for review, not approved. Prepared 2026-12-07.

# Feature Specification: WW-117 — Technical metrics in the client backoffice

**Feature branch:** `WW-117-technical-metrics`
**Created:** 2026-12-07 | **Status:** Draft for review, not approved
**Input:** [WW-117](https://work-wheels-tqs.atlassian.net/browse/WW-117) (read 2026-12-07, last updated 2026-11-29), [Product Specification](https://docs.google.com/document/d/18p4Uql2_2QI4oAJW3QtpVEb1s9XcJhCKSQe9QsCZ5wk/edit) §4.2 (Table 4.2 SLO1/2/3/5, Table 4.3), §4.3 (Table 4.5 Metrics row), [QA Manual](https://docs.google.com/document/d/1HB4ii1TJ6MBImGku_dC5Zhr6fEaaROFM1a77ji38e34/edit) §4.3, ADR 0008, ADR 0013, ADR 0014, ADR 0016.
**Open decisions:** [review-questions.md](review-questions.md). **Traceability:** [traceability.md](traceability.md).

## Summary

Client managers, operators and admins open one panel that shows, for a chosen period, three technical numbers about the service: API p95 latency, error rate and telemetry lag p95, each with the number of samples behind it. The numbers come from Prometheus. When Prometheus is down or there are too few samples, the panel says "unavailable" instead of showing 0 or "healthy". Admins use the same panel as part of platform health (WW-86 AC6).

Decision tiers used below (shared brief): **(a)** approved on `main` (ADRs, product baseline, Product Specification); **(b)** decided by the PO in WW-107, recorded only in unmerged PR #80; **(c)** still open. None of the WW-107 decisions (D-01..D-17, P-1..P-5) concern this story.

## User Scenarios & Testing *(mandatory)*

### User Story 1 — See the technical service level for a period (Priority: P1)

Rui (client manager) picks a period and sees API p95 latency, error rate (with how many requests it is based on) and telemetry lag p95, each with its sample count, so he can check the technical side of the operator's SLA (Spec §2 scenario S3).

**Why this priority:** FR-C5 is a Must (guidelines §4.1); it is the core of the story.

**Independent test:** with a fake metrics source holding known series for a window, the panel and its API return the three values and sample counts that the documented Prometheus queries return for the same window.

**Acceptance scenarios:**

1. *(Jira AC1)* **Given** recorded metrics for a selected period, **When** an authorised user opens the technical metrics panel for that period, **Then** it shows API p95 latency, the error rate together with the number of requests it is based on, and telemetry lag p95, each with its sample count.
2. *(Jira AC3)* **Given** recorded metrics for a selected period, **When** the panel shows its values, **Then** each value and sample count matches the corresponding Prometheus query for the same period.

### User Story 2 — Never mistake missing data for a healthy service (Priority: P1)

When the metrics source cannot answer, or there are too few samples to mean anything, each affected value reads "unavailable".

**Why this priority:** a wrong "0 ms / 0 % errors" is worse than no number (ADR 0008 consequences; QA §4.3 "missing or insufficient data is unknown, not healthy"; N6).

**Independent test:** fake source down, timing out, or returning fewer samples than the minimum: every affected value is "unavailable"; never 0 and never a healthy indicator.

**Acceptance scenarios:**

1. *(Jira AC2, source down)* **Given** the metrics source is down or does not answer, **When** the panel is opened, **Then** each value shows "unavailable", never 0 or "healthy".
2. *(Jira AC2, too few samples)* **Given** the metrics source answers but a metric has fewer samples than [NEEDS CLARIFICATION: minimum sample count, see RQ2] for the period, **When** the panel is opened, **Then** that value shows "unavailable", never 0 or "healthy", while metrics with enough samples still show their value.

### User Story 3 — Only the right roles see the panel (Priority: P1)

**Why this priority:** role access is an explicit AC and a security boundary (ADR 0014, ADR 0016 default deny).

**Independent test:** call the panel API with each role's session; check allowed roles get the report and employees get 403.

**Acceptance scenarios:**

1. *(Jira AC4, allowed)* **Given** a signed-in client manager, operator (fleet manager) or admin, **When** they request the technical metrics panel, **Then** they see it.
2. *(Jira AC4, refused)* **Given** a signed-in employee, **When** they request the technical metrics panel, **Then** the request is refused (403) and the panel is not shown.

### User Story 4 — Metrics carry no tenant or personal data (Priority: P1)

**Independent test:** scrape `/actuator/prometheus` after traffic from two organizations and two users; no label value contains an organization, department, user, e-mail, vehicle identifier or any other tenant or personal value.

**Acceptance scenarios:**

1. *(Jira AC5)* **Given** the application has served requests and processed telemetry for two organizations, **When** its exported metrics are inspected, **Then** no metric label contains tenant or personal data.

### Edge cases

- Prometheus answers for some metrics and fails for others: each metric is judged on its own; one unavailable value does not hide the others.
- Zero requests in the period: error rate is "unavailable" (no denominator), not 0 %. A real 0 % with enough requests is shown as 0 %.
- No telemetry applied in the period (simulator stopped): telemetry lag is "unavailable", not 0 s.
- Prometheus answers with an empty result, `NaN` or an error status: "unavailable".
- Prometheus is slow: the panel must not hang; after a timeout the values are "unavailable". Budget: [NEEDS CLARIFICATION: does SLO5 (p95 < 800 ms for dashboard and KPI endpoints) apply to this endpoint? see RQ9].
- Period partly before Prometheus retention (7 days / 1 GB in `app/compose.monitoring.yml:11-12`) or before the backend existed: values cover only the data that exists; whether such a period is refused is part of RQ5.
- Period in the future, `from` after `to`, missing bounds: refused as invalid input. Exact bounds [NEEDS CLARIFICATION: period bounds, see RQ5].
- Backend restart inside the period: counters reset; the queries must handle resets (Prometheus `increase()` does).
- Telemetry `observed_at` up to 5 minutes in the future is accepted (`work-wheels.telemetry.max-future-skew`, telemetry contract), which can produce a negative lag; such durations are counted separately as invalid and are not part of the p95 (QA §4.3 "track invalid durations separately").
- The panel's own requests are API requests and appear in the latency and error figures.
- Business refusals (409/422 with codes such as `QUOTA_EXCEEDED`) are not errors (Jira design note); whether other 4xx are errors is open (RQ3).

## Requirements *(mandatory)*

### Functional requirements

- **FR-001** The system MUST show, for a selected period, the API p95 latency with its sample count. *Source: Jira AC1; FR-C5 (a); Table 4.3 "API latency" (a); SLO1/2/5 metric definitions (a).* Which requests make up "API latency" (all API routes as one figure, or per SLO route): [NEEDS CLARIFICATION: aggregate vs per-route, see RQ4].
- **FR-002** The system MUST show, for a selected period, the error rate together with the number of requests it is based on. Expected business refusals (`QUOTA_EXCEEDED` and the other stable refusal codes of ADR 0016) MUST NOT count as errors. *Source: Jira AC1 and design note; Table 4.3 "Error rate: technical error rate, denominator recorded" (a); Spec §4.2 measurement note "distinguishing expected refusal from technical failure" (a); QA §4.3.* Which other responses count as technical failures: [NEEDS CLARIFICATION: error-rate definition, see RQ3].
- **FR-003** The system MUST show, for a selected period, telemetry lag p95 with its sample count, where lag is the time from a message's `observed_at` to the committed latest-state update, not MQTT arrival. *Source: Jira AC1 and design note; SLO3 (a); Table 4.3 "Telemetry lag" (a); ADR 0008 "Telemetry lag is a Micrometer timer measured between `observed_at` and the state update" (a); QA §4.3.*
- **FR-004** The system MUST let the user select the period the values cover. *Source: Jira description ("for a chosen period"), AC1.* Allowed range, presets and maximum length: [NEEDS CLARIFICATION: period-selection bounds, see RQ5].
- **FR-005** Each value MUST show "unavailable" — never 0 and never "healthy" — when the metrics source is down, times out or returns no usable result. *Source: Jira AC2; ADR 0008 consequences (a); N6 (a); QA §4.3.*
- **FR-006** Each value MUST show "unavailable" when its sample count for the period is below [NEEDS CLARIFICATION: minimum sample count; not in the Spec or QA Manual, see RQ2]. *Source: Jira AC2.*
- **FR-007** Each displayed value and sample count MUST equal the result of the documented Prometheus query for the same period. *Source: Jira AC3; Table 4.5 Metrics row "PromQL HTTP" (a).*
- **FR-008** Client managers, operators (fleet managers) and admins MUST be able to see the panel; employees MUST NOT (403). *Source: Jira AC4; ADR 0014 roles (a); ADR 0016 default deny (a).* Technicians: [NEEDS CLARIFICATION: technician access not stated in the AC, see RQ7].
- **FR-009** Metric labels MUST contain no tenant or personal data; no tenant label is added. *Source: Jira AC5 and workflow note "Ask before adding tenant labels"; ADR 0008 consequences (a); Spec §4.3 "no personal or tenant business data in labels" (a).*
- **FR-010** What a client manager's values cover: [NEEDS CLARIFICATION: platform-wide values or values for the manager's own organization only? FR-009 forbids tenant labels, which makes per-organization values impossible from the current metrics, while UC10, US21 and N6 describe tenant-scoped technical metrics. See RQ1]. *Source: conflict between Jira AC5 / ADR 0008 and Spec UC10, US21, N6.*
- **FR-011** The same panel and its API MUST be usable unchanged by the admin platform-health view of WW-86 (AC6). *Source: Jira description ("Admins use the same panel to watch platform health"); FR-M3 (a, Should); WW-86 AC6 (to be confirmed at refinement, tier c).*

### Key entities

- **Measurement period:** the start and end instants the user selected.
- **Technical metric:** one of API p95 latency, error rate, telemetry lag p95; either *available* (value, unit, sample count) or *unavailable* (reason: source unavailable or too few samples).
- **Technical metrics report:** the period plus the three technical metrics, computed at request time; nothing is stored.

No tenant-owned record is created or read.

## Success Criteria *(mandatory)*

- **SC-001** For a known fixture series, the three values and sample counts shown equal the documented Prometheus query results for the same period (FR-001–FR-003, FR-007).
- **SC-002** In every "source down", "timeout", "empty/NaN" and "below minimum samples" case, the affected value reads "unavailable"; in no case does it read 0 or "healthy" (FR-005, FR-006).
- **SC-003** Each allowed role can open the panel; an employee gets 403 on the API and sees no panel (FR-008).
- **SC-004** An inspection of every exported label value after two-organization traffic finds no tenant or personal data (FR-009).
- **SC-005** WW-86 can show the panel to admins without changing its contract (FR-011).

## Clarifications

No clarification has been approved for this story yet. The open points are in [review-questions.md](review-questions.md) (RQ1–RQ10). Tier (a) sources used as-is: ADR 0008 (Prometheus, `reporting` queries Prometheus over HTTP, lag timer, "unavailable" instead of zero, no tenant data in metrics), Table 4.3, Table 4.5, SLO1/2/3/5 definitions.

## Out of scope / owned by other stories

- Business KPIs: utilization, availability against SLA, uses per day, mean time to repair — **WW-90**.
- Grafana dashboards, alert rules, k6 runs and SLO verification evidence — **WW-84** (only its Prometheus scrape is a dependency).
- Telemetry detail, history and staleness display — **WW-27** (out of I4). Telemetry lag here is an aggregate processing delay, not per-vehicle freshness.
- Department usage vs quota — **WW-24**.
- Account administration and the rest of admin platform health (health status) — **WW-86**; it consumes this panel.
- Adding tenant labels to metrics or new infrastructure (for example a Prometheus service in the E2E stack) — not without asking first (Jira workflow note).

## Dependencies

**Provided by this story (WW-117 is producer):**
- Technical metrics API and panel contract — [contracts/technical-metrics-api.md](contracts/technical-metrics-api.md). Consumer: WW-86 AC6.
- `reporting` port to the metrics source (PromQL over HTTP) — [contracts/metrics-source-port.md](contracts/metrics-source-port.md). Internal to `reporting`; no other module consumes it.
- Proposed (pending RQ6): the telemetry lag timer and the HTTP histogram buckets that make p95 computable.

**Consumed:**
- Prometheus scraping `/actuator/prometheus` — already on `main` from WW-77 (`app/monitoring/prometheus.yml:9-12`, `app/compose.deploy.yml:27-29`); Jira lists it as the Prometheus part of **WW-84**.
- Identity, roles and sessions — WW-85 / existing `iam` (`SecurityConfiguration`, `Role`).
- Existing Micrometer `http.server.requests` timer (Spring Boot) and `telemetry.messages` counter (`TelemetryMetrics.java:10-25`).

## Assumptions

- "Operator" in AC4 means the `FLEET_MANAGER` role (ADR 0014 names the role "operator"; Inês is the fleet manager).
- The application runs as one backend instance per environment, as in the Compose deployment; queries sum across instances anyway.
- Prometheus is reachable from the backend inside the environment's Compose project; where it is not configured (local dev, current E2E stack), every value is "unavailable" by design.
