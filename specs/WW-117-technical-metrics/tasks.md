> Status: Draft for review, not approved. Prepared 2026-12-07.

# Tasks: WW-117 — Technical metrics in the client backoffice

**Input:** [spec.md](spec.md), [plan.md](plan.md), [data-model.md](data-model.md), [contracts/](contracts/), [test-strategy.md](test-strategy.md).
**Format:** `[ID] [P?] [Story] Description`. `[P]` = can run in parallel (different files). US1 = values for a period (AC1, AC3), US2 = unavailable (AC2), US3 = roles (AC4), US4 = no tenant labels (AC5).
**Gate:** every implementation task is **blocked until the spec is approved**. Tasks that also wait for a specific decision name it. Tests come first where the QA Manual asks for TDD (rule logic).

## Phase 0: Approval (not code)

- [ ] T001 PO/QA/team answer RQ1–RQ6 in [review-questions.md](review-questions.md); record the answers in the spec's Clarifications section with their tier; remove the matching `[NEEDS CLARIFICATION]` markers.
- [ ] T002 QA splits WW-121 into per-criterion Tests from [traceability.md](traceability.md) and records the keys.

## Phase 1: Setup (blocked until spec approved)

- [ ] T003 Create package `app/backend/src/main/java/pt/ua/workwheels/reporting/{domain,application,adapter/prometheus,adapter/web,config}`.
- [ ] T004 [P] Add ArchUnit rules for `reporting` (domain free of Spring; no access to other modules' internals) in `app/backend/src/test/java/.../ArchitectureTest.java`.
- [ ] T005 [P] Add the test dependency chosen under RQ8 (WireMock, or none with `MockRestServiceServer`) in `app/backend/pom.xml`. Blocked by RQ8.

## Phase 2: Foundational metrics (blocked until spec approved and RQ6)

- [ ] T006 [P] Write failing unit tests for the lag timer in `TelemetryServiceTest`/`TelemetryMetricsTest`: APPLIED records post-upsert clock − `observed_at`; other outcomes record nothing; negative duration increments `telemetry.lag.invalid`.
- [ ] T007 Implement `telemetry.lag` timer (histogram) and `telemetry.lag.invalid` counter in `telemetry/application/TelemetryMetrics.java`; record from `telemetry/application/TelemetryService.java` after `upsertIfNewer` returns APPLIED.
- [ ] T008 [P] Enable `management.metrics.distribution.percentiles-histogram.http.server.requests` in `app/backend/src/main/resources/application.yml`; integration test asserts `http_server_requests_seconds_bucket` is exported.
- [ ] T009 Extend the MQTT integration test to assert `telemetry_lag_seconds_count` grows with applied messages.

**Checkpoint:** p95 latency and lag are computable from Prometheus.

## Phase 3: US2 — Never show missing data as healthy (P1) (blocked until spec approved and RQ2)

- [ ] T010 [P] [US2] Write failing unit tests for `AvailabilityPolicy` with the boundary table in test-strategy.md (`m − 1`, `m`, fractional, empty, NaN, unreachable, real zero).
- [ ] T011 [US2] Implement `MeasurementPeriod`, `MetricKind`, `TechnicalMetric`, `SourceReading`, `TechnicalMetricsSource`, `AvailabilityPolicy` in `reporting/domain/`.
- [ ] T012 [US2] Write adapter integration tests against the fake Prometheus: down, slow beyond timeout, HTTP 500, `status:"error"`, empty vector, NaN, one query failing while others answer.
- [ ] T013 [US2] Implement `reporting/adapter/prometheus/PrometheusMetricsSource.java` (RestClient, timeout, `Unreachable` on any failure) and `reporting/config/ReportingConfiguration.java` (`base-url` without default, `timeout`, `min-samples`).

## Phase 4: US1 — Values for a period (P1) (blocked until spec approved, RQ3, RQ4, RQ5)

- [ ] T014 [P] [US1] Write failing unit tests for period validation in `TechnicalMetricsService` (injected `Clock`; bounds from RQ5).
- [ ] T015 [US1] Write the integration test for AC3: fixture responses with hand-computed expected p95, rate and counts; the adapter must send exactly the PromQL in contracts/metrics-source-port.md.
- [ ] T016 [US1] Implement `reporting/application/TechnicalMetricsService.java` and `reporting/adapter/web/TechnicalMetricsController.java` (`GET /api/v1/reporting/technical-metrics`, 422 Problem Details via `api/Problems`).
- [ ] T017 [US1] Cucumber feature `app/backend/src/test/resources/features/reporting/technical-metrics.feature` with the AC1, AC2, AC3 scenarios, tagged `@REQ_WW-117`.
- [ ] T018 [P] [US1] Frontend: Vitest tests then `app/frontend/src/pages/TechnicalMetricsPanel.tsx` (period control per RQ5, three values, counts, "unavailable" with reason, help text per RQ1/RQ3); API call in `app/frontend/src/api.ts`.
- [ ] T019 [US1] Place the panel in `ClientArea`, `FleetArea` and `AdminArea` (`app/frontend/src/pages/Areas.tsx`).
- [ ] T020 [US1] Set `WORK_WHEELS_REPORTING_PROMETHEUS_BASE_URL=http://prometheus:9090` for the backend in `app/compose.monitoring.yml` (configuration only, no new service).

## Phase 5: US3 — Roles (P1) (blocked until spec approved; technician line waits for RQ7)

- [ ] T021 [US3] Security integration tests: 200 for client manager, fleet manager, admin; 403 for employee; 401 without session; technician per RQ7.
- [ ] T022 [US3] Add the route rule in `iam/SecurityConfiguration.java`.
- [ ] T023 [US3] Playwright `app/e2e/tests/technical-metrics.spec.ts`: allowed roles see the panel (values "unavailable" in E2E), employee sees no link and is refused, axe has no violations.

## Phase 6: US4 — No tenant labels (P1) (blocked until spec approved)

- [ ] T024 [US4] Integration test: traffic and telemetry from two synthetic organizations, then scan every label value from `/actuator/prometheus` for organization ids, subjects, e-mails and vehicle identifiers.

## Phase 7: Polish

- [ ] T025 Update docs at their owner: `doc/content/architecture/telemetry-contract.md` (lag metric), `doc/content/qa/slo-and-load.md` (server-side error-rate definition, if RQ3 changes it; QA owns), ADR 0008 implementation note. Docs are not in this spec package; they change in the implementation PR.
- [ ] T026 Run `make verify` and `make e2e`; fill the handoff ([qa/handoff-contract.md](../../qa/handoff-contract.md)); run the deployed AC3/AC5 checks from [quickstart.md](quickstart.md) when an environment with the monitoring overlay is available.

## Dependencies

T001 → everything after Phase 0. T006 → T007; T008 and T007 → T015. T010 → T011 → T013 → T016. T012 → T013. T014 → T016. T016 → T017, T018 → T019. T021 → T022 → T023. T024 needs T007 and T008. T025, T026 last.
Parallel after approval: T004, T005, T006, T008, T010, T014, T018 (tests and frontend scaffolding).
