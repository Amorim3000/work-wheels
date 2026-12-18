> Status: Draft — review consolidated 2026-12-07; not approved. Pending: XD-18.

# Tasks: WW-117 — Technical metrics in the client backoffice

**Input:** [spec.md](spec.md), [plan.md](plan.md), [data-model.md](data-model.md), [contracts/](contracts/), [test-strategy.md](test-strategy.md).
**Format:** `[ID] [P?] [Story] Description`. US1 = values for a period (AC1, AC3, proposed AC6), US2 = unavailable states (AC2, RQ11), US3 = roles and scope (AC4), US4 = labels (AC5).
**Implementation status (2026-12-12):** checked tasks are implemented on this branch, before the approvals of Phase 0 (authorized by the implementation owner; see [handoff.md](handoff.md)). Checked does not mean reviewed or approved.
**Gate:** no implementation before the team accepts the 2026-12-07 Reviewer decisions. Tasks marked **[XD-18]** are blocked until the ADR 0008 amendment and AC5/AC6 are approved. Rule logic is test-first (QA Manual, selective TDD).
**Estimate (proposed, not agreed):** 8 points with the organization scope, 5 if XD-18 is rejected (was "3, not yet agreed" in Jira). Breakdown: [research.md R15](research.md#r15-re-estimate-proposed-not-agreed).

## Phase 0: Approvals (not code)

- [ ] T001 Present XD-18 with the texts in research.md R14: ADR 0008 amendment (team/architecture), AC5 rewording and new AC6 (PO), Product Specification wording (PO), QA Manual §4.3 wording (QA owner). Record each outcome in review-questions.md.
- [ ] T002 PO decides whether fleet managers and admins may select one organization (XD-18).
- [ ] T003 Agree the developer contract with the fleet module owner: nullable `organizationId` on `fleet.api.VehicleRef`.
- [ ] T004 QA splits WW-121 into per-criterion Tests from [traceability.md](traceability.md) (including the isolation scenario once AC6 is approved) and records the keys.
- [ ] T005 Team agrees the estimate.

## Phase 1: Setup

- [x] T006 Reuse WW-26's `reporting` module (PR #107): add `TechnicalMetricsService` and `adapter/prometheus` inside it; stack on #107's branch if it is not merged yet, never copy its code.
- [x] T007 [P] Extend WW-26's `ReportingArchitectureTest` with the WW-117 rules (domain free of Spring; technical metrics use only the `iam` authorized context, `fleet.api`/`telemetry.api` reads and Prometheus, never `MembershipService`; no dependency between the dashboard services).
- [x] T008 [P] Add WireMock (test scope) to `app/backend/pom.xml`.
- [x] T009 [P] Add a `make` target and a CI step running `promtool test rules` (image `prom/prometheus:v3.16.0`) on `app/monitoring/alerts.test.yml` and `app/monitoring/technical-metrics.test.yml`.

## Phase 2: Meters

- [x] T010 [P] Failing unit tests for the lag timer: `APPLIED` records post-upsert clock − `observed_at`; other outcomes record nothing; negative duration increments `telemetry.lag.invalid` only; the clock is read after `upsertIfNewer` returns.
- [x] T011 Implement `telemetry.lag` and `telemetry.lag.invalid` in `TelemetryMetrics`; record from `TelemetryService`.
- [x] T012 [P] Enable SLO buckets for `http.server.requests` in `application.yml`; integration test asserts `http_server_requests_seconds_bucket` with the agreed `le` values is exported and carries no organization tag.
- [x] T013 [P] Coverage marker gauge; integration test asserts it is exported from startup.
- [x] T014 Failing tests then the API request timer (platform part): every `/api/v1/**` request except `/api/v1/status`, including 401/403; `server_error` true for 5xx and unhandled exceptions; no `organization` tag (T016 adds it after XD-18).
- [x] T015 Extend the MQTT integration test: `telemetry_lag_seconds_count` grows by the number of applied messages.
- [ ] T016 **[XD-18]** Organization attribution on requests (request attribute from scope resolution) and on telemetry (`VehicleRef.organizationId`, after T003). Tests: client manager and employee of org A → `A`; fleet manager, technician, admin, unauthenticated → `none`; vehicle reallocated A → B: earlier samples stay on A, later on B; unallocated vehicle → `none`. — *2026-12-12: Partly: request attribution done behind `organization-metrics` (off by default); telemetry attribution waits for T003.*
- [ ] T017 **[XD-18]** Invariant test: per-organization counts plus `none` equal the platform count for the same window. — *2026-12-12: Not done.*

**Checkpoint:** every series in contracts/metrics-source-port.md exists on a real scrape; exact names confirmed and the contract updated if they differ.

## Phase 3: US2 — Never show missing data as healthy

- [x] T018 [P] [US2] Failing unit tests for `AvailabilityPolicy`: four states and their order; counts 99/100; coverage 0.89/0.90; fractional counts; empty, NaN, ±Inf, negative, ratio > 1; real zero.
- [x] T019 [US2] Implement the domain types and `AvailabilityPolicy`.
- [x] T020 [US2] WireMock adapter tests: connection refused, slow beyond 500 ms, HTTP 500, `status:"error"`, unparsable body, empty value vector, NaN, one query failing while others answer; empty count → 0 (organization without requests), empty API coverage → 0 (period before the release), empty telemetry coverage → 0 (MQTT disabled).
- [x] T021 [US2] Implement `PrometheusMetricsSource` and `ReportingConfiguration`; golden-string unit test: rendered queries equal those in `technical-metrics.test.yml`.
- [x] T022 [P] [US2] promtool `technical-metrics.test.yml`: p95, error rate, counts, coverage on deterministic series — two organizations plus `none`, a counter reset, real zero errors, a scrape gap of more than 10 %, a period before the marker existed, MQTT unsubscribed for part of the window.

## Phase 4: US1 — Values for a period and scope

- [x] T023 [P] [US1] Failing unit tests: preset parsing, default `PT1H`, `from`/`to` from an injected `Clock`, same `from`/`to` for every query.
- [x] T023a [US3] Test first, then the authorized-context resolver in `iam`: from the caller's local memberships (`FLEET_MANAGER` or `ADMIN` → platform; exactly one `CLIENT_MANAGER` organization → that organization; none or several → 403), stored as a request attribute that reporting reads. Unit tests per role plus one integration test through the real filter chain.
- [x] T024 [US1] Implement `TechnicalMetricsService` (scope resolution, parallel reads under one deadline) and `TechnicalMetricsController`.
- [x] T025 [US1] Cucumber feature `features/reporting/technical-metrics.feature` (AC1, AC2, AC3, RQ11, FR-015 `platformHealth` by role; AC6 once approved), `@REQ_WW-117`.
- [x] T026 [P] [US1] Frontend Vitest tests then `TechnicalMetricsPanel.tsx`: presets, scope label, three values, counts marked approximate, coverage, four states in plain words, ratio → percentage, help text; API call in `api.ts`.
- [x] T027 [US1] Place the panel in `ClientArea` and `FleetArea`. WW-86 alone places it in `AdminArea` and owns that E2E check.
- [x] T027a [US3] Tests first, then `platformHealth` (FR-015): present for FLEET_MANAGER and ADMIN, absent for CLIENT_MANAGER; mapping `UP` → `UP`, `DOWN`/`OUT_OF_SERVICE` → `DOWN`, other status, exception or timeout → `UNKNOWN`; unchanged when Prometheus is down. Developer contract with WW-86.
- [x] T028 [US1] Set `WORK_WHEELS_REPORTING_PROMETHEUS_BASE_URL=http://prometheus:9090` for the backend in `app/compose.monitoring.yml` (configuration only).

## Phase 5: US3 — Roles and scope

- [x] T029 [US3] Security integration tests: 200 for client manager, fleet manager, admin; 403 for employee and technician; 401 without session.
- [ ] T030 [US3] **[XD-18]** Isolation tests with two organizations: client manager A gets scope A and only A's numbers; `organizationId=B` → 404 identical to unknown; client manager with zero or two organizations → 403; fleet manager and admin get platform; `organizationId` from fleet manager/admin → 422 until T002 decides. — *2026-12-12: Done behind the flag (`TechnicalMetricsOrganizationScopeIT`); stays unchecked until XD-18 is decided.*
- [x] T031 [US3] Route rule in `iam/SecurityConfiguration.java`.
- [x] T032 [US3] Playwright `technical-metrics.spec.ts`: client manager and fleet manager see the panel in their areas (the admin area is WW-86's E2E) (values `SOURCE_UNAVAILABLE` in E2E), employee and technician see no link and are refused, axe has no violations.

## Phase 6: US4 — Labels

- [ ] T033 [US4] Label scan integration test after traffic from two organizations and several users: no names, departments, subjects, e-mails, tokens, vehicle or booking identifiers in any label; `organization` only on the two allowed meters with UUID or `none` (the second assertion only after XD-18; until then the test asserts no `organization` label at all). — *2026-12-12: Label scan done in `TechnicalMetricsApiIT` and `TechnicalMetricsOrganizationScopeIT`; not on a deployed scrape.*
- [ ] T034 [US4] Cardinality check on a deployed stack: `prometheus_tsdb_head_series` and TSDB size before and after the release, recorded in the handoff. — *2026-12-12: Not done: needs a deployed stack.*

## Phase 7: Polish

- [ ] T035 Docs at their owners, in the implementation PR: `telemetry-contract.md` (lag metric), `prometheus.yml:8` comment (after XD-18), ADR 0008 implementation note. `slo-and-load.md` is not changed (RQ3). — *2026-12-12: Telemetry contract updated; ADR 0008 and `prometheus.yml:8` wait for XD-18.*
- [x] T035a [P] FR-016: `telemetry.api` freshness policy (limit, observed and received timestamps, age = the worse of the two clocks) with boundary unit tests at exactly the limit and one second past it; tell the WW-34 developer so `TechnicianTicketService`/`ReadingAge` switch to it.
- [x] T035b Create the SLO5 shared engineering task in Jira (official format), linked to WW-26 and WW-117 (PO request, PR #107).
- [ ] T036 Run `make test`, `make integration`, `make frontend-build`, `make verify`, `make e2e`, the promtool target; fill the handoff; run the deployed AC3 comparison from [quickstart.md](quickstart.md). — *2026-12-12: See [handoff.md](handoff.md); the deployed AC3 comparison is pending.*

## Dependencies

T001–T005 before anything **[XD-18]**. T010 → T011; T012, T013, T014 → T022. T003 → T016 → T017. T018 → T019 → T021 → T024. T020 → T021. T023 → T024 → T025, T026 → T027; T024 → T027a. T029 → T031 → T032. T030 after T016 and T024. T033 after T011, T014 (and T016). T035, T036 last.
Parallel after the gate: T007, T008, T009, T010, T012, T013, T018, T022, T023, T026.
