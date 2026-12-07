> Status: Draft for review, not approved. Prepared 2026-12-07.

# Research: WW-117 — Technical metrics

What the code and sources say today, checked on the worktree at `origin/main` cf86b0f. Each finding ends with its consequence for the plan. Engineering choices are "proposed, pending review"; product points stay open in [review-questions.md](review-questions.md).

## R1. Prometheus scrape exists; nothing reads Prometheus yet

- `micrometer-registry-prometheus` is a dependency (`app/backend/pom.xml:43-44`).
- `application.yml:62-72` exposes `health,info,metrics` and adds common tags `application`, `environment`, `release`. The deployment overlay adds `prometheus` on a private management port 8081 (`app/compose.deploy.yml:27-29`). Security permits the Prometheus endpoint only through that management port (`SecurityConfiguration.java:102-103`).
- Prometheus v3.16.0 runs only in the monitoring overlay (`app/compose.monitoring.yml:7-20`), scrapes `backend:8081/actuator/prometheus` every 15 s (`app/monitoring/prometheus.yml:2,9-12`), keeps 7 days / 1 GB (`compose.monitoring.yml:11-12`).
- No `reporting` package exists (`app/backend/src/main/java/pt/ua/workwheels/` has `api`, `fleet`, `iam`, `organization`, `telemetry`).

**Consequence:** the Jira dependency on WW-84 is already satisfied for the scrape. The work is the reader side (new `reporting` module) plus the two missing metric pieces below. Retention bounds any period to at most 7 days (RQ5).

## R2. p95 latency cannot be computed today

Spring Boot's `http.server.requests` timer exposes `_count`, `_sum` and `_max` only, unless histogram buckets are switched on. No `percentiles-histogram` or `histogram` setting exists in `application.yml`, the Compose files or `app/deploy` (grep, 2026-12-07). The Grafana baseline dashboard (`app/monitoring/grafana/dashboards/work-wheels-baseline.json`) has no bucket query. QA §4.3 requires Prometheus histograms for p95 and forbids averaging instance percentiles.

**Consequence (proposed, pending review):** set `management.metrics.distribution.percentiles-histogram.http.server.requests: true` in `application.yml`. Application configuration, not new infrastructure. Cost: about 70 extra bucket series per `uri`×`method`×`status`×`outcome`×`exception` combination; acceptable for the current route count, recheck when routes grow. Ownership: RQ6.

## R3. No telemetry lag metric exists

- `TelemetryMetrics.java:10-25` registers only the counter `telemetry.messages{result}`. The only other telemetry meter is the gauge `telemetry.mqtt.subscribed` (`TelemetryConfiguration.java:95-97`).
- ADR 0008 decides "telemetry lag is a Micrometer timer measured between `observed_at` and the state update"; it is not implemented.
- `TelemetryService.decide` reads `now` before the write (`TelemetryService.java:51`) and passes it as `received_at`. The write is a single `JdbcClient` statement with no surrounding transaction (`JdbcLatestTelemetryStore.java:36-46`; no `@Transactional` in the telemetry module), so the update is committed when `upsertIfNewer` returns.
- Observations up to 5 minutes in the future are accepted (`max-future-skew: PT5M`, `application.yml:60`; telemetry contract line 29), so `now − observed_at` can be negative. Micrometer ignores negative durations silently.

**Consequence (proposed, pending review):** add to `TelemetryMetrics` a timer `telemetry.lag` (histogram on, no vehicle or tenant tag) recorded only for `APPLIED`, measured as `clock.instant()` read again *after* `upsertIfNewer` returns minus `observed_at`; and a counter `telemetry.lag.invalid` for negative durations. This matches QA §4.3 ("measure observed_at to committed update for applied messages … track invalid durations separately"). Ownership: RQ6 (WW-84 says "metrics available to WW-117"; SLO3 measurement depends on WW-28).

## R4. Error rate: what the server can tell apart

- Business refusals are 409 or 422 with a stable `code` in an RFC 9457 body (ADR 0016; `VehicleExceptionHandler.java:28-70`; `ProvisioningExceptionHandler.java:18,48`). The `code` (for example `QUOTA_EXCEEDED`) is in the body only, not in any metric tag.
- `http.server.requests` tags are `method`, `uri` (templated, so no ids), `status`, `outcome` (`SUCCESS`, `CLIENT_ERROR`, `SERVER_ERROR`, …), `exception`, `error`. So the server can separate 5xx from 4xx, and 409/422 from other 4xx, by `status`.
- The k6 definition (`doc/content/qa/slo-and-load.md:26`) counts as failed every status except 200, 201, 409 and 422, so 400, 401, 403 and 404 are failures there. Network errors are counted by k6 but never reach the server.
- The Spec (§4.2) says "distinguishing expected refusal from technical failure"; QA §4.3 says "unexpected errors separately from business refusals".

**Consequence:** a server-side error rate can be built from `status`, but which statuses count is a definition the PO/QA must fix (RQ3). Transport errors cannot be included server-side; say so in the panel help text. `QUOTA_EXCEEDED` itself does not exist yet (booking is WW-30); the rule is by status, so it covers it when it arrives.

## R5. Latency scope

SLO1 (POST bookings), SLO2 (GET vehicles) and SLO5 (dashboard/KPI endpoints) are per endpoint; the AC asks for one "API p95 latency"; QA §4.3 wants per route and method. Booking and dashboard endpoints do not exist yet, so per-SLO values would read "unavailable" today. **Open (RQ4).** The `uri` label also reports actuator paths, `/api/v1/status` and, for unmatched routes, a placeholder value; the query must filter to API routes.

## R6. Tenant scope versus "no tenant labels"

- AC5 and ADR 0008 forbid tenant data in labels; the scrape config comment says "no tenant or user labels exist" (`prometheus.yml:8`).
- Spec UC10 ("managers inspect tenant-scoped business KPIs and technical metrics"), US21 ("tenant-scoped calculations") and N6 ("tenant filter applies") read as tenant-scoped.
- With no tenant label, Prometheus can only return platform-wide values.

**Consequence:** platform-wide values are the only option compatible with AC5. Whether the PO accepts that client managers see platform-wide technical figures is open (RQ1).

## R7. Roles and tenant context

- Roles: `FLEET_MANAGER`, `CLIENT_MANAGER`, `EMPLOYEE`, `TECHNICIAN`, `ADMIN` (`SecurityConfiguration.java:106-137`). ADR 0014 calls the fleet manager "operator"; `TenantContextFilter.java:37-40` treats `FLEET_MANAGER` and `TECHNICIAN` as operator scope.
- `ADMIN` gets no tenant scope. That is fine here: the endpoint reads Prometheus, not PostgreSQL, so RLS (ADR 0016, V7) never applies.
- Frontend areas exist per role: `/app/client`, `/app/fleet`, `/app/admin` (`app/frontend/src/App.tsx:8-12`; `pages/Areas.tsx:197,209,232`).

## R8. HTTP client and test doubles

- `spring-boot-starter-webmvc` brings Spring's `RestClient`; no new runtime dependency is needed to call the Prometheus HTTP API (`GET /api/v1/query`).
- WireMock (named in Jira) is **not** in `pom.xml`. Options: add `wiremock` as a test dependency, or use `MockRestServiceServer` (spring-test, already present) for request/response checks plus a closed port for "down". **Proposed, pending review:** WireMock, because "down", "slow" and "error body" are real HTTP behaviours; the alternative avoids a dependency (RQ8).

## R9. Test environment

`make e2e` runs its own stack without the monitoring overlay; the Prometheus endpoint is exposed only in the deploy overlay. In E2E every value will therefore read "unavailable". Showing real values in E2E needs Prometheus in that stack: new infrastructure, so ask first (Jira; RQ8). AC3 is proven by the integration test against the fake plus a non-destructive check on a deployed environment ([quickstart.md](quickstart.md)).

## R10. Query shape

Prometheus `GET /api/v1/query?query=…&time=<to>` with a range selector of length `to − from`, for example `increase(x[3600s])`. `increase()` extrapolates to the window edges, so counts can be fractional; the panel reports them rounded down to whole samples (proposed). Exact queries: [contracts/metrics-source-port.md](contracts/metrics-source-port.md).

## R11. Sources without an answer

- Minimum sample count: the Spec has none; QA §4.3 mentions only "calibrated minimum sample counts" for alerts. **Open (RQ2).**
- Period bounds or presets: none in the Spec, QA Manual or Jira. **Open (RQ5).**
- Technician access: not stated in AC4. **Open (RQ7).**
