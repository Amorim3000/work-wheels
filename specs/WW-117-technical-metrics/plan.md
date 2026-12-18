> Status: Draft — review consolidated 2026-12-07, team answers incorporated 2026-12-11; not approved (QA Manual §2.3 approval of spec and plan pending). Pending: XD-18 (ADR 0008 amendment, AC5/AC6, Product Specification and QA Manual wording; FLEET_MANAGER/ADMIN organization selection).

# Implementation Plan: WW-117 — Technical metrics in the client backoffice

**Branch:** `WW-117-technical-metrics` | **Date:** 2026-12-07 | **Spec:** [spec.md](spec.md)
**Artifacts:** [research.md](research.md), [data-model.md](data-model.md), [contracts/](contracts/), [quickstart.md](quickstart.md), [test-strategy.md](test-strategy.md), [review-questions.md](review-questions.md)

## Summary

Add the missing meters (SLO-bucketed HTTP histogram, an organization-tagged API request timer, an organization-tagged telemetry lag timer, a coverage marker) and a read-only technical-metrics service inside the `reporting` module introduced by WW-26 (PR #107) that queries Prometheus over HTTP for one period and scope, then turns each reading into one of four states. Expose it on `GET /api/v1/reporting/technical-metrics` (plus an additive `platformHealth` field for FLEET_MANAGER and ADMIN, from the backend's own health indicator; Developer contract with WW-86) and show it in one React panel that WW-117 places in the client and fleet areas; WW-86 places it in the admin area. Engineering choices are **Engineering recommendations**; product choices are **Reviewer decisions** (RQ1–RQ11); the organization dimension is **Pending** XD-18.

## Technical context

- **Language/version:** Java 21, Spring Boot 4.2.0; React + TypeScript + Vite.
- **Present:** Micrometer with `micrometer-registry-prometheus`; Spring `RestClient`; `MembershipService`; promtool usage in `app/monitoring/alerts.test.yml` (not run in CI today).
- **Storage:** none. Reads Prometheus v3.16.0, 15 s scrape, 7 d / 1 GB retention, `mem_limit: 512m`.
- **Security:** `SecurityConfiguration.routes` default deny; Problem Details through `api/Problems`.
- **Testing:** JUnit 5, Spring Boot test slices, Testcontainers, Cucumber, ArchUnit, Vitest, Playwright + axe; WireMock (test scope, new); promtool (CI step, new).
- **Performance:** endpoint p95 < 800 ms; Prometheus budget 500 ms (Reviewer decision RQ9, subject to measurement).
- **Constraints:** no new runtime infrastructure; no Prometheus in E2E; domain free of Spring; no client text in PromQL.

## Constitution check

| Principle | Assessment |
| --- | --- |
| 1. QA process | PASS (design): every AC and proposed AC has a Gherkin scenario ([traceability.md](traceability.md)); policy unit-tested first; PromQL proved by promtool; adapter integration-tested with WireMock. |
| 2. Domain isolation | PASS (design): `reporting.domain` has no Spring; `reporting` uses only `organization.api` (memberships) and Prometheus; the telemetry change stays in `telemetry.application`; the fleet change is additive in `fleet.api`. ArchUnit rules added. |
| 3. Feature scope | PASS after RQ6 (Reviewer decision): WW-117 owns the meters it needs; WW-84/WW-28 reuse them. |
| 4. Testing integrity | PASS (design): expected values are hand-computed from deterministic series, not produced by the implementation. |
| 5. Secrets and privacy | **OPEN:** the `organization` label is tenant data and contradicts ADR 0008 and AC5 until XD-18 is approved. No personal data in labels; synthetic fixtures. |
| Spec gate | **FAIL, recorded:** spec not approved until XD-18 approvals. Tasks touching the `organization` label are blocked; platform-only tasks can start once the team accepts the Reviewer decisions. |

## Project structure

### Documentation

```text
specs/WW-117-technical-metrics/
├── spec.md  plan.md  research.md  data-model.md  quickstart.md
├── contracts/technical-metrics-api.md  contracts/metrics-source-port.md
├── tasks.md  test-strategy.md  traceability.md  review-questions.md
└── checklists/requirements.md
```

### Source code (Engineering recommendation)

```text
app/backend/src/main/java/pt/ua/workwheels/reporting/
├── domain/        MeasurementPeriod, MetricsScope, MetricKind, TechnicalMetric, TechnicalMetricsReport,
│                  AvailabilityPolicy, TechnicalMetricsSource (port), SourceReading
├── application/   TechnicalMetricsService (Clock, scope from the authorized context that `iam` resolves from local memberships and passes as a request attribute; never `MembershipService`, which WW-26's `ReportingArchitectureTest` forbids in reporting (Francisco Correia's engineering decision, 2026-12-11); parallel reads, policy, platformHealth for FLEET_MANAGER/ADMIN)
├── adapter/
│   ├── prometheus/ PrometheusMetricsSource (RestClient, PromQL from contracts/metrics-source-port.md)
│   └── web/        TechnicalMetricsController; API request metrics filter (workwheels.api.requests)
└── config/        ReportingConfiguration (work-wheels.reporting.*), coverage marker gauge
app/backend/src/main/java/pt/ua/workwheels/telemetry/application/TelemetryMetrics.java   (+ lag timer, invalid counter)
app/backend/src/main/java/pt/ua/workwheels/telemetry/application/TelemetryService.java   (record lag after APPLIED)
app/backend/src/main/java/pt/ua/workwheels/fleet/api/VehicleRef.java (+ nullable organizationId; developer contract)
app/backend/src/main/java/pt/ua/workwheels/iam/ (request attribute with the resolved organization; one route rule)
app/backend/src/main/resources/application.yml   (SLO buckets for http.server.requests; reporting.* properties)
app/compose.monitoring.yml   (backend env WORK_WHEELS_REPORTING_PROMETHEUS_BASE_URL=http://prometheus:9090; config only)
app/monitoring/technical-metrics.test.yml (promtool) + CI step and make target running promtool on both test files
app/frontend/src/pages/TechnicalMetricsPanel.tsx (+ test), placed in Areas.tsx ClientArea and FleetArea (WW-86 places it in AdminArea)
app/e2e/tests/technical-metrics.spec.ts
```

**Structure decision:** reuse WW-26's `reporting` module and its `domain / application / adapter / config` split; WW-117 adds its own service and Prometheus adapter and extends `ReportingArchitectureTest` (agreed in PR #107). `reporting` exposes no Java `api` package; WW-86 consumes the HTTP contract and the React panel.

## Design notes

- **Scope and authorization (research R7):** route rule for `CLIENT_MANAGER`, `FLEET_MANAGER`, `ADMIN`. `VehicleController.organizationScope` gives the platform scope only to FLEET_MANAGER; this endpoint extends that rule with ADMIN: fleet manager or admin → platform; otherwise the client-manager membership's organization; none → 403. Never `TenantContext.current()` as authorization (XD-16).
- **API request timer (constraint, not class design):** it must see every `/api/v1/**` response including 401/403 from security, so it wraps the security chain. The organization is known only after authentication and the `TenantContext` binding is closed by the time the request ends, so the organization is passed through a request attribute set where the scope is resolved and read when the timer stops. Unhandled exceptions count as `server_error=true`.
- **Telemetry lag:** in `TelemetryService`, on `APPLIED`, read the clock again right after `upsertIfNewer` returns (the statement autocommits, research R3), before the log line and `markUnderMaintenance`; negative → invalid counter. Organization from `VehicleRef.organizationId` (or `none`).
- **No double counting:** one `organization` value per observation; platform = sum over all values.
- **Coverage:** marker gauge registered in the same release as the meters (research R12).
- **Concurrency (ADR 0003, XD-17):** not applicable; read-only, no locks. `RestClient` is thread-safe; queries run in parallel under one deadline. No cache.
- **Configuration:** `prometheus.base-url` has no default (unset → `SOURCE_UNAVAILABLE`); `min-samples` 100, `min-coverage` 0.90, `timeout` 500 ms, `scrape-interval` 15 s.
- **If XD-18 is rejected:** drop the `organization` tag, the scope resolution and the fleet contract; keep everything else (platform-only fallback).
- **Platform health (coordinator decision 2026-12-07):** `platformHealth` (`UP` / `DOWN` / `UNKNOWN`) read in-process from the backend's aggregated health indicator, only for FLEET_MANAGER and ADMIN; omitted for CLIENT_MANAGER. Not from Prometheus and not from `/actuator/health` over HTTP (the browser cannot reach it, `app/frontend/nginx.conf:16,29`; deployment moves actuator to port 8081, `app/compose.deploy.yml:27-28`). Whether the health bean is available in the main context with a separate management port is to be checked at implementation (Engineering recommendation).
- **Dependencies (integration order, coordinator 2026-12-07):** fleet `VehicleRef.organizationId` (developer contract) and the caller's organization resolved outside reporting (WW-22's `MembershipPolicy` stays internal to `organization`; [WW-153 register, "Engineering review and integration contracts"](https://github.com/Amorim3000/work-wheels/blob/WW-153-consolidated-review-decisions/doc/content/requirements/review-decisions-i4.md#engineering-review-and-integration-contracts-2026-12-11)).
- **Migrations:** none.

## Risks

| Risk | Effect | Mitigation |
| --- | --- | --- |
| XD-18 not approved or approved late | Organization tasks blocked | Platform-only path is a strict subset; build it first |
| Cardinality grows with organizations | Prometheus memory/disk | Separate small timer (option B), SLO buckets; measure `prometheus_tsdb_head_series` before/after (research R13) |
| Cross-organization leak through the API | Tenant data exposure | Server-derived scope, 404 for other organizations, two-organization tests, no client text in PromQL |
| PromQL correct in mocks but wrong in Prometheus | Wrong numbers | promtool tests on deterministic series; golden strings shared with the adapter |
| Coverage formula assumes one instance | Over-count with two | Documented; capped at 1; revisit if scaled out |
| 7-day preset mostly `INSUFFICIENT_COVERAGE` | Looks broken to users | Explained in panel text and to the PO |
| E2E has no Prometheus | Playwright sees only unavailable | AC1/AC3 by promtool + IT + deployed comparison |
| Aggregated p95 read as SLO compliance | Wrong conclusion | Help text; per-route evaluation stays with WW-84 |

## Complexity tracking

No new module: `reporting` comes from WW-26 (PR #107); this story adds a service and an adapter to it. New test dependency WireMock (RQ8). New CI step running promtool (existing image). One additive field on `fleet.api.VehicleRef`. No new runtime infrastructure.
