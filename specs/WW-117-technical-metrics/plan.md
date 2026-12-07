> Status: Draft for review, not approved. Prepared 2026-12-07.

# Implementation Plan: WW-117 — Technical metrics in the client backoffice

**Branch:** `WW-117-technical-metrics` | **Date:** 2026-12-07 | **Spec:** [spec.md](spec.md)
**Artifacts:** [research.md](research.md), [data-model.md](data-model.md), [contracts/](contracts/), [quickstart.md](quickstart.md), [test-strategy.md](test-strategy.md), [review-questions.md](review-questions.md)

## Summary

Add a read-only `reporting` module that asks Prometheus, over its HTTP API, for three aggregate figures over a period and turns each into "available with value and sample count" or "unavailable". Expose them on `GET /api/v1/reporting/technical-metrics` and show them in one React panel in the client, fleet and admin areas. Two metric pieces are missing on `main` and must exist first: HTTP histogram buckets (for p95) and the telemetry lag timer. All engineering choices below are **proposed, pending review**; product points are open (RQ1–RQ7, RQ9).

## Technical context

- **Language/version:** Java 21, Spring Boot 4.2.0 (`app/backend/pom.xml:8`); React + TypeScript + Vite frontend.
- **Primary dependencies already present:** Micrometer with `micrometer-registry-prometheus` (`pom.xml:43-44`); Spring `RestClient` (from `spring-boot-starter-webmvc`, `pom.xml:35`).
- **Storage:** none for this story. Reads Prometheus v3.16.0 (`app/compose.monitoring.yml:8`), 15 s scrape (`app/monitoring/prometheus.yml:2`), 7 d / 1 GB retention.
- **Existing metrics:** `http.server.requests` (Spring Boot, count/sum/max only, research R2); `telemetry.messages{result}` (`TelemetryMetrics.java:10-25`); `telemetry.mqtt.subscribed` (`TelemetryConfiguration.java:95-97`).
- **Security:** `SecurityConfiguration.routes` (`iam/SecurityConfiguration.java:82-137`) with default deny; Problem Details through `api/Problems` (ADR 0016).
- **Testing:** JUnit 5, Spring Boot test slices, Testcontainers, Cucumber (`app/backend/src/test/resources/features/`), ArchUnit (`ArchitectureTest`), Vitest, Playwright + axe (`app/e2e/tests/`).
- **Performance:** SLO5 (p95 < 800 ms) may apply to this endpoint (RQ9); Prometheus timeout must stay inside that budget.
- **Constraints:** no tenant labels, no new infrastructure without asking (Jira); domain free of Spring (AGENTS.md).

## Constitution check

| Principle | Assessment |
| --- | --- |
| 1. QA process: Gherkin ACs, unit tests for domain logic, integration tests for adapters | PASS (design): every AC has a Gherkin scenario ([traceability.md](traceability.md)); policy unit-tested; Prometheus adapter integration-tested against a fake. |
| 2. Domain isolation | PASS (design): `reporting.domain` has no Spring; `reporting` reads no other module (Prometheus only), so no cross-module call; the telemetry change stays inside `telemetry.application`. ArchUnit rule added. |
| 3. Feature scope | **OPEN:** RQ6 asks whether adding the lag timer and HTTP buckets belongs to this story. Recorded, not resolved. |
| 4. Testing integrity | PASS (design): tests assert against independently written PromQL results and fixed fixtures, not the implementation's own queries. |
| 5. Secrets and privacy | PASS (design): no credentials (Prometheus is unauthenticated inside the Compose network); synthetic fixtures; AC5 label test. |
| Spec gate: no unresolved `[NEEDS CLARIFICATION]` | **FAIL, recorded:** RQ1–RQ5 and RQ7 remain open. Implementation tasks are blocked until the spec is approved. |

Re-check after Phase 1 design: unchanged.

## Project structure

### Documentation

```text
specs/WW-117-technical-metrics/
├── spec.md  plan.md  research.md  data-model.md  quickstart.md
├── contracts/technical-metrics-api.md  contracts/metrics-source-port.md
├── tasks.md  test-strategy.md  traceability.md  review-questions.md
└── checklists/requirements.md
```

### Source code (proposed, pending review)

```text
app/backend/src/main/java/pt/ua/workwheels/reporting/
├── domain/        MeasurementPeriod, MetricKind, TechnicalMetric, TechnicalMetricsReport,
│                  AvailabilityPolicy, TechnicalMetricsSource (port), SourceReading
├── application/   TechnicalMetricsService (validates period with Clock, calls port, applies policy)
├── adapter/
│   ├── prometheus/ PrometheusMetricsSource (RestClient, PromQL from contracts/metrics-source-port.md)
│   └── web/        TechnicalMetricsController (GET /api/v1/reporting/technical-metrics)
└── config/        ReportingConfiguration (@ConfigurationProperties work-wheels.reporting.*)
app/backend/src/main/java/pt/ua/workwheels/telemetry/application/TelemetryMetrics.java   (+ lag timer, invalid counter; RQ6)
app/backend/src/main/java/pt/ua/workwheels/telemetry/application/TelemetryService.java   (record lag after APPLIED)
app/backend/src/main/java/pt/ua/workwheels/iam/SecurityConfiguration.java                (one route rule)
app/backend/src/main/resources/application.yml   (percentiles-histogram for http.server.requests; reporting.* properties; RQ6)
app/compose.monitoring.yml   (backend env WORK_WHEELS_REPORTING_PROMETHEUS_BASE_URL=http://prometheus:9090; config only)
app/frontend/src/pages/TechnicalMetricsPanel.tsx  (+ test), used from Areas.tsx ClientArea, FleetArea, AdminArea
app/backend/src/test/...   ArchitectureTest (+ reporting rules), unit, IT, Cucumber feature reporting/technical-metrics.feature
app/e2e/tests/technical-metrics.spec.ts
```

**Structure decision:** the same `domain / application / adapter / config` split as `telemetry` and `fleet`. `reporting` exposes no `api` package yet because no module calls it; WW-86 consumes the HTTP contract and the React panel, not Java. The module has no dependency on other modules, which matches components.md ("`reporting`: public module APIs only; read-only"). WW-90 and WW-24 will add their own read models to the same module later; this plan does not pre-build them.

## Design notes

- **Module boundary:** `reporting` reads Prometheus only. It never imports `telemetry` classes; the lag timer lives in `telemetry` and reaches `reporting` only through Prometheus.
- **Tenancy and RLS:** no tenant-owned data is read or written, so there is no RLS policy and no two-tenant data test in the usual sense. The tenant-safety check is AC5: labels carry no tenant data. `ADMIN` has no tenant scope (`TenantContextFilter.java:37-40`), which is harmless because nothing touches PostgreSQL.
- **Concurrency and locking (ADR 0003):** not applicable; read-only, no shared mutable state. The `RestClient` is thread-safe. No caching (proposed): every request queries Prometheus, so values cannot be stale; revisit only if SLO5 measurements require it.
- **Timeouts:** one overall deadline per request so a slow Prometheus never blocks the page (value: RQ9). On timeout the metric is `SOURCE_UNAVAILABLE`.
- **Configuration:** `work-wheels.reporting.prometheus.base-url` has no default; unset means "unavailable", which is the correct behaviour for local dev and the current E2E stack. `work-wheels.reporting.min-samples` has no default value in code; it must be set from the RQ2 decision.
- **Lag timer (RQ6):** record only for `APPLIED`, read the clock after `upsertIfNewer` returns (the JDBC statement autocommits, research R3), count negative durations separately. No per-vehicle tag.
- **HTTP buckets (RQ6):** `management.metrics.distribution.percentiles-histogram.http.server.requests: true`. Optionally bound them with `minimum-expected-value`/`maximum-expected-value` if series count matters.
- **Migrations:** none. If review adds one anyway, it takes the next free Flyway version at merge time (V9 is taken by PR #84); never a hard-coded number.

## Risks

| Risk | Effect | Mitigation |
| --- | --- | --- |
| Product decisions RQ1–RQ5 stay open | Spec cannot be approved; queries and thresholds unknown | Blocked tasks marked; recommendations in review-questions.md |
| Lag timer and buckets added by another story with different names | PromQL mismatch | RQ6 settles ownership; names fixed in contracts/metrics-source-port.md |
| Bucket series grow with routes | Prometheus memory (512 MB limit) | Bounded buckets; recheck series count on the deployed stack |
| E2E stack has no Prometheus | Playwright can only see "unavailable" | AC1/AC3 proven by IT + deployed check; adding Prometheus to E2E only after asking (RQ8) |
| Server-side error rate differs from k6 | Two different "error rate" numbers | RQ3 fixes one definition; help text says network errors are excluded |
| Platform-wide values shown to client managers | Possible product objection (UC10 says tenant-scoped) | RQ1; no tenant labels added without asking |
| Period crosses a backend restart | Counter reset | `increase()` handles resets; IT covers it |

## Complexity tracking

No constitution violation needing justification. One new module (`reporting`) was already planned by ADR 0001; one new test dependency (WireMock) is proposed and can be avoided (RQ8).
