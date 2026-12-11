> Status: Draft — review consolidated 2026-12-07, team answers incorporated 2026-12-11; not approved. Pending: human approval of this spec and its plan (QA Manual §2.3), XD-18 (ADR 0008 amendment, WW-117 AC5 rewording and new AC6, Product Specification and QA Manual wording), XD-18 per-organization selection for FLEET_MANAGER/ADMIN (PO).

# Feature Specification: WW-117 — Technical metrics in the client backoffice

**Feature branch:** `WW-117-technical-metrics`
**Created:** 2026-12-07 | **Status:** Draft — review consolidated 2026-12-07; not approved
**Input:** [WW-117](https://work-wheels-tqs.atlassian.net/browse/WW-117) (read 2026-12-07, last updated 2026-11-29), [Product Specification](https://docs.google.com/document/d/18p4Uql2_2QI4oAJW3QtpVEb1s9XcJhCKSQe9QsCZ5wk/edit) FR-C5, FR-C4, FR-M2, FR-M3, UC10, US21, N6, §4.2 (Tables 4.2 and 4.3), §4.3 (Table 4.5), [QA Manual](https://docs.google.com/document/d/1HB4ii1TJ6MBImGku_dC5Zhr6fEaaROFM1a77ji38e34/edit) §4.3, ADR 0008, ADR 0014, ADR 0016, ADR 0017. Cross-cutting register items: **XD-14** (HTTP codes), **XD-15** (roles), **XD-16** (tenant isolation), **XD-18** (per-organization metrics vs ADR 0008), **XD-20** (dependencies).
**Decisions and history:** [review-questions.md](review-questions.md). **Evidence and proposals:** [research.md](research.md). **Traceability:** [traceability.md](traceability.md).

## Summary

Client managers, fleet managers and admins open one panel that shows, for a chosen period, three technical numbers: API p95 latency, error rate and telemetry lag p95, each with the number of samples behind it. A client manager sees the figures for their own organization; fleet managers and admins see the whole platform. The numbers come from Prometheus. When Prometheus is down, data was not collected for enough of the period, or there are too few samples, the panel says why the value is unavailable instead of showing 0 or "healthy". Admins use the same panel in platform health (WW-86).

**The per-organization part contradicts ADR 0008 and Jira AC5 as they stand** (XD-18). This spec keeps both as written, marks the requirements that depend on the change as *Pending*, and carries the proposed amendment texts in [research.md R14](research.md#r14-proposed-amendment-texts-xd-18-not-approved). If the amendment is rejected, the fallback is the platform-only panel (research R13 option D).

Provenance labels (register): **Official requirement** · **PO decision** · **Reviewer decision** (story author, 2026-12-07 review, not PO-approved) · **Engineering recommendation** · **Pending PO approval** · **Developer contract with <story/owner>**. No WW-107 PO decision (D-01..D-17, P-1..P-5; PR #80 not merged yet) concerns this story.

## User Scenarios & Testing *(mandatory)*

### User Story 1 — See the technical service level for a period (Priority: P1)

Rui (client manager, Hospital da Ria) picks a period and sees his organization's API p95 latency, error rate (with how many requests it is based on) and telemetry lag p95, each with its sample count, so he can check the technical side of the operator's SLA (Spec §2 scenario S3).

**Why this priority:** FR-C5 is a Must; it is the core of the story.

**Independent test:** with deterministic series for two organizations, the API returns, for Rui's organization only, the values and counts that the documented PromQL returns for the same window and organization; promtool proves the PromQL on the same series.

**Acceptance scenarios:**

1. *(Jira AC1)* **Given** recorded metrics for a selected period, **When** an authorised user opens the technical metrics panel for that period, **Then** it shows API p95 latency, the error rate together with the number of requests it is based on, and telemetry lag p95, each with its sample count.
2. *(Jira AC3)* **Given** recorded metrics for a selected period, **When** the panel shows its values, **Then** each value and sample count matches the corresponding Prometheus query for the same period (and, for a client manager, the same organization).
3. *(Proposed AC6, Pending PO approval, XD-18)* **Given** two organizations with different traffic, **When** Rui opens the panel, **Then** the figures cover only requests made by his organization's users and telemetry of vehicles allocated to it, and never another organization's.

### User Story 2 — Never mistake missing data for a healthy service (Priority: P1)

**Why this priority:** a wrong "0 ms / 0 % errors" is worse than no number (ADR 0008 consequences; QA §4.3 "missing or insufficient data is unknown, not healthy"; N6).

**Independent test:** source down, timing out, partly failing, covering less than 90 % of the period, or returning fewer than 100 samples: every affected value shows its own unavailable state; never 0 and never a healthy indicator.

**Acceptance scenarios:**

1. *(Jira AC2, source down)* **Given** the metrics source is down or does not answer, **When** the panel is opened, **Then** each value shows "unavailable" (`SOURCE_UNAVAILABLE`), never 0 or "healthy".
2. *(Jira AC2, too few samples)* **Given** the source answers but a metric has fewer than 100 samples for the period and scope, **When** the panel is opened, **Then** that value shows "unavailable" (`INSUFFICIENT_SAMPLES`), while metrics with enough samples still show their value.
3. *(RQ11, Reviewer decision)* **Given** the metric was collected for less than 90 % of the period, **When** the panel is opened, **Then** that value shows "unavailable" (`INSUFFICIENT_COVERAGE`).

### User Story 3 — Only the right roles see the panel, and each sees the right scope (Priority: P1)

**Why this priority:** role access is an explicit AC and a security boundary (ADR 0014, ADR 0016 default deny, XD-16).

**Acceptance scenarios:**

1. *(Jira AC4, allowed)* **Given** a signed-in client manager, operator (fleet manager) or admin, **When** they request the technical metrics panel, **Then** they see it: the client manager for their own organization, the fleet manager and admin for the whole platform.
2. *(Jira AC4, refused)* **Given** a signed-in employee, **When** they request the technical metrics panel, **Then** the request is refused (403) and the panel is not shown. Technicians are refused the same way (RQ7).
3. *(XD-14, XD-16)* **Given** a client manager, **When** they ask for another organization's metrics, **Then** the answer is `404 ORGANIZATION_NOT_FOUND`, identical to an unknown organization.
4. *(XD-16)* **Given** a client manager whose account does not resolve to exactly one organization, **When** they request the panel, **Then** the request is refused (403), never answered with platform values.

### User Story 4 — Metric labels carry no personal data, and only the allowed tenant data (Priority: P1)

**Official AC5 (kept as written):** "Metric labels contain no tenant or personal data." The per-organization design contradicts it. **Proposed AC5 (Pending PO approval, XD-18):** "Metric labels contain no personal data; the only tenant data is the organization's internal identifier, on the meters allowed by ADR 0008."

**Independent test:** after traffic and telemetry from two organizations and several users, scrape `/actuator/prometheus`: no label holds a name, department, user subject, e-mail, token, vehicle or booking identifier; the `organization` label appears only on the two allowed meters and only with organization UUIDs or `none`.

**Acceptance scenarios:**

1. *(Jira AC5 as written — contradicted, see XD-18)* **Given** the application has served requests and processed telemetry for two organizations, **When** its exported metrics are inspected, **Then** no metric label contains tenant or personal data.
2. *(Proposed AC5, Pending)* **Given** the same traffic, **When** the exported metrics are inspected, **Then** no label contains personal data, and the only tenant data is the `organization` label with internal identifiers on `workwheels.api.requests` and `telemetry.lag`.

### Edge cases

- Prometheus answers some queries and fails others: each metric is judged on its own.
- Zero requests in the period for the scope: error rate and latency are `INSUFFICIENT_SAMPLES`, not 0 %. A real 0 % with ≥ 100 requests is shown as 0 %.
- No telemetry applied while the MQTT consumer was subscribed (simulator stopped): `INSUFFICIENT_SAMPLES`. Consumer not subscribed for more than 10 % of the period: `INSUFFICIENT_COVERAGE`.
- Prometheus returns an empty, `NaN`, `±Inf`, negative or above-1 value although coverage and sample count both pass: `SOURCE_UNAVAILABLE`. With zero requests or too little coverage, the sample or coverage state wins.
- Prometheus is slow: the panel does not hang; after the 500 ms budget the affected values are `SOURCE_UNAVAILABLE`.
- 7-day preset: equals retention (7 days / 1 GB); often `INSUFFICIENT_COVERAGE`, especially in the first week after the release that adds the meters.
- Period before the release that added the meters: `INSUFFICIENT_COVERAGE` (the coverage marker did not exist), not "no activity".
- Backend restart inside the period: counters reset; `increase()` handles it.
- Vehicle reallocated during the period: lag recorded before the change stays with the old organization; after it, with the new one.
- Telemetry `observed_at` up to 5 minutes in the future is accepted; a negative lag is counted separately as invalid and never enters the p95.
- The panel's own requests are API requests and appear in the figures of the caller's scope.
- Business refusals (409/422) and other 4xx are not errors (RQ3).

## Requirements *(mandatory)*

### Functional requirements

- **FR-001** The system MUST show, for the selected period and scope, one API p95 latency over all `/api/v1/**` requests except `/api/v1/status`, with its sample count. *Official requirement: Jira AC1, FR-C5, Table 4.3. Reviewer decision RQ4 (one aggregated figure; per-route instrumentation kept for SLO evaluation by WW-84). The aggregated p95 does not prove any per-endpoint SLO.*
- **FR-002** The system MUST show the error rate as HTTP 5xx responses observed by the backend divided by all requests of the same population and scope, with that request count. Business refusals and other 4xx are not errors. *Official requirement: Jira AC1 and design note, Table 4.3, Spec §4.2 measurement note. Reviewer decision RQ3 (5xx only; k6 definition in `slo-and-load.md` unchanged).*
- **FR-003** The system MUST show telemetry lag p95, the time from `observed_at` to the committed latest-state update, for applied messages with a valid (non-negative) duration, with its sample count. *Official requirement: Jira AC1 and design note, SLO3, ADR 0008, QA §4.3.*
- **FR-004** The system MUST offer the periods last 15 minutes, last hour (default), last 24 hours and last 7 days, ending at the request time. *Official requirement: Jira "for a chosen period". Reviewer decision RQ5.*
- **FR-005** Each value MUST show `SOURCE_UNAVAILABLE` — never 0 and never "healthy" — when the source is down, times out, answers with an error, or returns an invalid result. *Official requirement: Jira AC2, ADR 0008, N6, QA §4.3.*
- **FR-006** Each value MUST show `INSUFFICIENT_SAMPLES` when its sample count for the period and scope is below 100 (configurable, subject to calibration). *Official requirement: Jira AC2. Reviewer decision RQ2 (value 100).*
- **FR-007** Each value MUST show `INSUFFICIENT_COVERAGE` when the metric was collected for less than 90 % of the period. *Reviewer decision RQ11; coverage measurement: Engineering recommendation (research R12).*
- **FR-008** Each displayed value and sample count MUST equal the documented PromQL result for the same period and scope. *Official requirement: Jira AC3, Table 4.5 "PromQL HTTP".*
- **FR-009** `CLIENT_MANAGER`, `FLEET_MANAGER` and `ADMIN` MUST see the panel; `EMPLOYEE` and `TECHNICIAN` MUST NOT (403). *Official requirement: Jira AC4 (employee), ADR 0014, ADR 0016 default deny. Reviewer decision RQ7 (technician refused). XD-18.*
- **FR-010** A client manager MUST see only their own organization's values; the organization MUST be determined by the backend from the authenticated membership, never from a request parameter. Another organization → `404 ORGANIZATION_NOT_FOUND`; no single organization → 403. *Reviewer decision RQ1 (per-organization) — **Pending** ADR 0008 amendment and AC5/AC6 (XD-18); isolation rule: Official requirement (BR17, ADR 0016, XD-14, XD-16).*
- **FR-011** Fleet managers and admins MUST see platform-wide values (every request and applied message, each counted once). Choosing one organization's figures as fleet manager or admin is **Pending PO approval** (XD-18). *Reviewer decision RQ1/RQ7; FR-M3 (Official requirement, Should).*
- **FR-012** Metric labels MUST contain no tenant or personal data. *Official requirement: Jira AC5, ADR 0008, Product Specification data section, QA §4.3.* **Contradicted by FR-010.** Proposed replacement (**Pending**, XD-18): labels contain no personal data; the only tenant data is the `organization` label (organization UUID or `none`) on `workwheels.api.requests` and `telemetry.lag`.
- **FR-013** The same panel and API contract MUST be reused unchanged by WW-86 platform health. *Official requirement: Jira description, FR-M3. Reviewer decision RQ10; XD-18 (closed: WW-117 owns collection, formulas, contract and the reusable panel; WW-86 places it).*
- **FR-014** WW-117 MUST provide the HTTP latency histogram (per route, no organization) and the telemetry lag timer, reusable by WW-84 and WW-28. *Reviewer decision RQ6.*
- **FR-015** For `FLEET_MANAGER` and `ADMIN`, the response MUST include `platformHealth` (`UP`, `DOWN` or `UNKNOWN`) computed server-side from the backend's own health indicator; `CLIENT_MANAGER` does not receive it. `DOWN` and `UNKNOWN` are never presented as healthy. WW-86's health page reads it. *Developer contract with WW-86 (same author; coordinator decision 2026-12-07): the browser cannot reach `/actuator/health`.*
- **FR-016** `telemetry.api` MUST expose one BR5 freshness policy for every module: the staleness limit (five publish intervals, BR5), the reading's observed and received times, and its age as the worse of the two clocks. A stale reading is unknown for operational decisions; its last value and age stay available for diagnosis. *Official requirement:* BR5, reading confirmed by the PO ([PR #105](https://github.com/Amorim3000/work-wheels/pull/105#issuecomment-7556476795), 2026-12-09). *Developer contract with the WW-34 developer* ([PR #105](https://github.com/Amorim3000/work-wheels/pull/105#discussion_r4874717316)): WW-34 switches to it once it exists. Telemetry lag (FR-014) and freshness stay different measures.

### Key entities

- **Measurement period:** preset (15 min, 1 h, 24 h, 7 d) resolved to `from`/`to`; every query of one request uses the same `from`/`to`.
- **Scope:** platform, or one organization (derived server-side).
- **Technical metric:** API p95 latency, error rate or telemetry lag p95, in one of four states: `AVAILABLE` (value, unit, sample count, coverage), `SOURCE_UNAVAILABLE`, `INSUFFICIENT_COVERAGE`, `INSUFFICIENT_SAMPLES`.
- **Technical metrics report:** period, scope and the three metrics, computed at request time; nothing is stored.

No table is created. The only PostgreSQL read is the caller's membership (organization module public API).

## Success Criteria *(mandatory)*

- **SC-001** For deterministic series, the three values and counts returned equal the promtool-verified PromQL results for the same period and scope (FR-001–FR-003, FR-008).
- **SC-002** In every down, timeout, invalid, low-coverage and low-sample case the affected value shows its unavailable state; never 0 or "healthy" (FR-005–FR-007).
- **SC-003** Each allowed role opens the panel with the right scope; employee and technician get 403; a client manager never receives another organization's figures (FR-009–FR-011).
- **SC-004** A label scan after two-organization traffic finds no personal data and no tenant data beyond what the approved AC5 allows (FR-012).
- **SC-005** Per-organization counts plus `none` equal the platform count for the same window (no double counting).
- **SC-006** WW-86 shows the panel without changing its contract (FR-013).
- **SC-007** Endpoint p95 below 800 ms; Prometheus budget 500 ms per request (RQ9, Reviewer decision, subject to measurement).

## Clarifications

### Session 2026-12-07 (review consolidation)

All are **Reviewer decisions** unless marked; none is PO-approved. Details: [review-questions.md](review-questions.md).

- RQ1 → per-organization for client managers; platform view for fleet managers and admins. **Pending** XD-18.
- RQ2 → minimum 100 samples per metric, configurable, to calibrate.
- RQ3 → 5xx observed by the backend only; k6 unchanged.
- RQ4 → one aggregated p95 per scope; per-route histogram kept.
- RQ5 → presets 15 min, 1 h (default), 24 h, 7 d.
- RQ6 → WW-117 adds the HTTP histogram buckets and the lag timer.
- RQ7 → CLIENT_MANAGER, FLEET_MANAGER, ADMIN; EMPLOYEE and TECHNICIAN denied.
- RQ8 → WireMock (test scope), real PromQL tests with promtool, integration tests, Playwright, axe, deployed check; no Prometheus in E2E.
- RQ9 → endpoint p95 < 800 ms; 500 ms Prometheus budget, subject to measurement.
- RQ10 → WW-86 reuses the panel and contract.
- RQ11 → coverage below 90 % is `INSUFFICIENT_COVERAGE`.

## Out of scope / owned by other stories

- Business KPIs (utilization, availability against SLA, uses per day, MTTR) — **WW-90**.
- Grafana dashboards, alert rules, k6 runs and SLO verification evidence — **WW-84** (consumes the meters added here).
- Telemetry history — **WW-27** (out of I4). The shared BR5 freshness *policy* is now provided here (FR-016); WW-27 keeps history and freshness views. SLO3 measurement run — **WW-28** (consumes `telemetry.lag`).
- Department usage vs quota — **WW-24**.
- Account administration and the rest of admin platform health — **WW-86**; it places this panel.
- Changing the k6 error definition — QA, not this story.

## Dependencies

**Provided by this story (producer):**
- Technical metrics API (including `platformHealth`, FR-015) and panel — [contracts/technical-metrics-api.md](contracts/technical-metrics-api.md). WW-117 places the panel in the client and fleet areas; WW-86 places it in the admin area.
- Meters `http.server.requests` SLO buckets, `workwheels.api.requests`, `telemetry.lag`, `telemetry.lag.invalid`, coverage marker — [contracts/metrics-source-port.md](contracts/metrics-source-port.md). Consumers: WW-84, WW-28.

**Consumed:**
- Prometheus scrape of `/actuator/prometheus` — on `main` from WW-77 (`app/monitoring/prometheus.yml:9-12`, `app/compose.deploy.yml:27-29`).
- Memberships — `iam` resolves the caller's authorized organization from local memberships and passes that context to reporting; reporting never uses `MembershipService` (WW-26 architecture test; Francisco Correia's engineering decision, 2026-12-11). WW-22's `MembershipPolicy` stays internal to `organization`.
- The backend's own health indicator, read in-process for `platformHealth` (FR-015).
- **Developer contract with the fleet module owner:** additive, nullable `organizationId` on `fleet.api.VehicleRef` so telemetry can attribute lag (research R3, R16).
- **Reporting module from WW-26** (PR #107, not merged): WW-117 adds its own application service and Prometheus adapter inside the existing `reporting` module (domain/application/adapter), extends `ReportingArchitectureTest` with its rules and shares no service with the fleet dashboard. *Developer contract with the WW-26 developer* ([PR #107](https://github.com/Amorim3000/work-wheels/pull/107#discussion_r4874724319)). If WW-117 is implemented before #107 merges, it is stacked on #107's branch, never copied.
- **Query convention for reporting views:** an organization filter is named `clientId` and a vehicle-type filter `type` in every reporting view (*Developer contract with the WW-26 developer*, [PR #107](https://github.com/Amorim3000/work-wheels/pull/107#discussion_r4874723924)). Here only the organization selection exists, and only if XD-18 is approved.
- **SLO5 shared engineering task:** the p95 of the fleet and ticket dashboard endpoints is measured under the agreed 25-user workload, reusing this story's SLO-bucketed histogram; no cache is added before that measurement. The PO asked Francisco to create the Jira task and link WW-26 and WW-117 ([PR #107](https://github.com/Amorim3000/work-wheels/pull/107#issuecomment-7595284022), 2026-12-10). It is not part of WW-117's acceptance.
- **Approvals:** ADR 0008 amendment (team/architecture), AC5 rewording and AC6 (PO), Product Specification wording (PO), QA Manual §4.3 wording (QA owner) — XD-18.

## Assumptions

- "Operator" in AC4 means `FLEET_MANAGER` (ADR 0014).
- One backend instance per environment, as in the Compose deployment (coverage formula relies on it, research R12).
- Prometheus is reachable from the backend inside the environment's Compose project; where it is not (local dev, E2E stack) every value is `SOURCE_UNAVAILABLE` by design.
