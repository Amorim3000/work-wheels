> Status: Draft — review consolidated 2026-12-07; not approved. Pending: XD-18 (ADR 0008 amendment, WW-117 AC5 rewording, Product Specification and QA Manual wording), RQ1 per-organization selection for FLEET_MANAGER/ADMIN.

# Research: WW-117 — Technical metrics

What the code and sources say today, checked on the worktree at `origin/main` cf86b0f. Each finding ends with its consequence for the plan. Provenance labels follow the cross-cutting register: **Official requirement**, **PO decision**, **Reviewer decision**, **Engineering recommendation**, **Pending PO approval**, **Developer contract with <story/owner>**. Cross-cutting items carry their `XD-nn` ID.

Decisions taken in the 2026-12-07 review (Reviewer decisions by the story author, not PO-approved): RQ1 per-organization metrics, RQ2 minimum 100 samples, RQ3 5xx only, RQ4 one aggregated p95 per scope plus per-route instrumentation kept, RQ5 presets 15 min / 1 h / 24 h / 7 d (default 1 h), RQ6 WW-117 adds the meters, RQ7 CLIENT_MANAGER/FLEET_MANAGER/ADMIN, RQ8 WireMock + promtool + no Prometheus in E2E, RQ9 endpoint p95 < 800 ms and a 500 ms Prometheus budget, RQ10 WW-86 reuses the panel, RQ11 coverage below 90 % is `INSUFFICIENT_COVERAGE`. Outcomes and evidence: [review-questions.md](review-questions.md).

## R1. Prometheus scrape exists; nothing reads Prometheus yet

- `micrometer-registry-prometheus` is a dependency (`app/backend/pom.xml:43-44`).
- `application.yml:62-72` exposes `health,info,metrics` and adds common tags `application`, `environment`, `release`. The deployment overlay adds `prometheus` on a private management port 8081 (`app/compose.deploy.yml:27-29`). Security permits the Prometheus endpoint only through that management port (`SecurityConfiguration.java:102-103`).
- Prometheus v3.16.0 runs only in the monitoring overlay (`app/compose.monitoring.yml:7-20`), scrapes `backend:8081/actuator/prometheus` every 15 s (`app/monitoring/prometheus.yml:2,9-12`), keeps 7 days **or** 1 GB, whichever is hit first (`compose.monitoring.yml:11-12`), with `mem_limit: 512m`. It is not published outside the Compose network and has no authentication; Grafana is published on loopback only and needs an admin password.
- No `reporting` package exists (`app/backend/src/main/java/pt/ua/workwheels/` has `api`, `fleet`, `iam`, `organization`, `telemetry`).

**Consequence:** the Jira dependency on WW-84 is already satisfied for the scrape. The work is the reader side (new `reporting` module) plus the missing meters below. Retention bounds any period to at most 7 days, and the 1 GB cap can evict data earlier (see R12 on coverage).

## R2. p95 latency cannot be computed today

Spring Boot's `http.server.requests` timer exposes `_count`, `_sum` and `_max` only, unless histogram buckets are switched on. No `percentiles-histogram`, `slo` or `histogram` setting exists in `application.yml`, the Compose files or `app/deploy` (grep, 2026-12-07). The Grafana baseline dashboard has no bucket query. QA §4.3 requires Prometheus histograms for p95 and forbids averaging instance percentiles.

**Consequence (Engineering recommendation, RQ6):** publish SLO-aligned buckets with `management.metrics.distribution.slo.http.server.requests` (Spring Boot per-meter property, checked in the Spring Boot reference on 2026-12-07) instead of the full `percentiles-histogram`. Boundaries proposed: 50, 100, 200, 300, 500, 800 ms, 1, 2, 5, 10 s. Ten buckets instead of the roughly 70 of the default histogram, and the SLO1/2/5 thresholds (500, 300, 800 ms) are bucket edges, so "below the SLO" is read exactly instead of interpolated. This meter stays **without** an organization label and keeps `uri`/`method`/`status`, so WW-84 can evaluate each SLO per route (RQ4).

## R3. No telemetry lag metric exists, and telemetry does not know the organization

- `TelemetryMetrics.java:10-25` registers only the counter `telemetry.messages{result}`. The only other telemetry meter is the gauge `telemetry.mqtt.subscribed` (`TelemetryConfiguration.java:95-97`).
- ADR 0008 decides "telemetry lag is a Micrometer timer measured between `observed_at` and the state update"; it is not implemented.
- `TelemetryService.decide` reads `now` before the write (`TelemetryService.java:51`) and passes it as `received_at`. The write is a single `JdbcClient` statement with no surrounding transaction (`JdbcLatestTelemetryStore.java:36-46`; no `@Transactional` in the telemetry module), so the update is committed when `upsertIfNewer` returns.
- Observations up to 5 minutes in the future are accepted (`max-future-skew: PT5M`, `application.yml:60`), so `now − observed_at` can be negative. Micrometer ignores negative durations silently.
- The vehicle lookup returns `VehicleRef(id, identifier)` only (`fleet/api/VehicleRef.java`); `FleetApi.findByIdentifier` gives no organization. Vehicles can be unallocated (`FleetApi.registerIfAbsent` accepts a null organization).

**Consequence (Engineering recommendation):** add a `telemetry.lag` timer recorded only for `APPLIED`, measured as a second `clock.instant()` read right after `upsertIfNewer` returns `APPLIED` (before the log line and before `markUnderMaintenance`), minus `observed_at`; negative durations go to a `telemetry.lag.invalid` counter and are not part of the p95 (QA §4.3 "track invalid durations separately"). For per-organization lag (XD-18), `VehicleRef` needs an additive, nullable `organizationId` — **Developer contract with the fleet module owner** (see R13).

## R4. Error rate: what the server can tell apart

- Business refusals are 409 or 422 with a stable `code` in an RFC 9457 body (ADR 0016; `VehicleExceptionHandler.java:28-70`; `ProvisioningExceptionHandler.java:18,48`). The `code` is in the body only, not in any metric tag.
- `http.server.requests` tags are `method`, `uri` (templated, so no ids), `status`, `outcome`, `exception`, `error`.
- The k6 definition (`doc/content/qa/slo-and-load.md:26`) counts as failed every status except 200, 201, 409 and 422. Network errors are counted by k6 but never reach the server.

**Consequence (Reviewer decision RQ3):** the panel's error rate counts only HTTP 5xx responses observed by the backend (plus requests that end with an unhandled exception, which the container turns into 500). The k6 definition is **not** changed; the two numbers measure different things and the panel help text says so.

## R5. Latency scope

SLO1 (POST bookings), SLO2 (GET vehicles) and SLO5 (dashboard/KPI endpoints) are per endpoint; the AC asks for one "API p95 latency"; QA §4.3 wants per route and method. Current route templates (2026-12-07): 15 (`/api/v1/csrf`, `/me`, `/status`, four `/demo/*`, four `/vehicles` handlers, `/invitations`, two `/organizations`) plus actuator paths.

**Consequence (Reviewer decision RQ4):** the panel shows one p95 per selected scope over all `/api/v1/**` requests except `/api/v1/status`. The aggregated p95 does **not** prove any per-endpoint SLO; per-route evaluation stays on `http.server.requests` (R2) for WW-84.

## R6. Tenant scope versus "no tenant labels" — the XD-18 conflict

Sources in conflict, quoted:

| Source | Text | Provenance |
| --- | --- | --- |
| ADR 0008, Consequences | "Metrics carry no tenant or personal data." | Official requirement (accepted ADR) |
| WW-117 AC5 | "Metric labels contain no tenant or personal data." | Official requirement (Jira AC) |
| WW-117 workflow note | "Ask before adding tenant labels to metrics or new infrastructure." | Official requirement (Jira) |
| Product Specification, data section (`ps.txt:1007`) | "Micrometer/Actuator application metrics are separate Prometheus time series; no personal or tenant business data in labels." | Official requirement |
| QA Manual §4.3, Security and resource management | "Expose approved aggregate technical metrics through authorised reporting APIs; tenant-scoped business KPIs remain in PostgreSQL … Exclude emails, tokens, vehicle and booking IDs from labels." | Official requirement (QA policy) |
| `app/monitoring/prometheus.yml:8` | "no tenant or user labels exist." | Code comment |
| WW-121 scenario 4 (Xray umbrella Test) | label scan finds no tenant data | Test design |
| Product Specification UC10 (`ps.txt:554`) | "managers inspect tenant-scoped business KPIs and technical metrics" | Official requirement |
| Product Specification US21 / N6 (`ps.txt:437,476-477`) | "Tenant-scoped calculations"; "tenant filter applies; technical metrics show 'unavailable' rather than 0" | Official requirement |

The Reviewer decision RQ1 (2026-12-07) chooses per-organization technical metrics, following UC10, US21 and N6. Any per-organization value read from Prometheus needs an organization dimension in the stored series. An opaque key does **not** make that dimension non-tenant data: it still identifies one organization and its activity over time. So RQ1 contradicts the first six rows above, and this spec keeps them as written and records the change as **Pending** (XD-18): ADR 0008 amendment (team/architecture), AC5 rewording (PO), and aligned wording in the Product Specification, QA Manual, `prometheus.yml` comment and WW-121 (owners named in R14).

## R7. Roles, tenant context and how scope works today

- Roles: `FLEET_MANAGER`, `CLIENT_MANAGER`, `EMPLOYEE`, `TECHNICIAN`, `ADMIN` (`SecurityConfiguration.java:106-137`, default deny via `.anyRequest().denyAll()`).
- `TenantContextFilter.java:37-40,73-91` derives the **database** scope: `FLEET_MANAGER` and `TECHNICIAN` get `Scope.ALL`; `CLIENT_MANAGER` and `EMPLOYEE` get `Scope.of(org)` only when their organization-role memberships point to exactly one organization, otherwise no scope (fail-closed); `ADMIN` gets no scope (`MembershipService.provisionAdmin`: "ADMIN is technical and has no organization").
- `VehicleController.java:70-89` already has the authorization rule for "one organization or all": `FLEET_MANAGER` wins and sees every organization (null scope); otherwise the organization comes from `memberships.findBySubjectAndRole(subject, CLIENT_MANAGER)`, and an absent membership raises `AccessDeniedException` (403).
- `/actuator/**` is limited to `FLEET_MANAGER` and `ADMIN` (`SecurityConfiguration.java:104-107`); client managers cannot reach it, which is why WW-117 needs its own endpoint.
- Frontend areas exist per role: `/app/client`, `/app/fleet`, `/app/admin` (`app/frontend/src/App.tsx:8-12`).

**Consequence (Engineering recommendation, XD-16; Developer contract with WW-22 and WW-86 owners for the shared membership policy of XD-15):** the endpoint must **not** use `TenantContext.current()` as its authorization: it would give `ADMIN` nothing and `TECHNICIAN` everything. It uses (1) the route role rule (`CLIENT_MANAGER`, `FLEET_MANAGER`, `ADMIN`; `EMPLOYEE` and `TECHNICIAN` denied by default deny) and (2) the `VehicleController` rule for the organization: `FLEET_MANAGER` or `ADMIN` → platform view; otherwise the `CLIENT_MANAGER` membership's organization, read server-side; none → 403. The membership lookup reads PostgreSQL in `iam`, which already depends on `organization.api.MembershipService`; reporting receives only the resolved, authorized context (Francisco Correia's engineering decision, 2026-12-11, replacing the earlier plan to call `MembershipService` from reporting, which WW-26's `ReportingArchitectureTest` forbids). Per-organization selection for `FLEET_MANAGER`/`ADMIN` fits the existing `Scope.ALL` model for the fleet manager but is a **Pending PO approval** item (XD-18); `ADMIN` has no business permissions (XD-15), which is an argument to keep `ADMIN` at platform view only.

## R8. HTTP client and test doubles

- `spring-boot-starter-webmvc` brings Spring's `RestClient`; no new runtime dependency is needed to call the Prometheus HTTP API (`GET /api/v1/query`).
- WireMock is not in `pom.xml`. **Reviewer decision RQ8:** add WireMock in test scope for HTTP behaviour (down, slow, error body, partial failure). WireMock proves the adapter's HTTP handling and request shape, **not** that a PromQL expression computes the right value (see R11).

## R9. Test environment

`make e2e` runs its own stack without the monitoring overlay; the Prometheus endpoint is exposed only in the deploy overlay. In E2E every value therefore reads `SOURCE_UNAVAILABLE`. **Reviewer decision RQ8:** do not add Prometheus to the E2E stack. AC1/AC3 are proven by real PromQL tests (R11), integration tests, and a deployed comparison ([quickstart.md](quickstart.md)).

## R10. Query shape and formulas

All queries for one request use the same evaluation instant `T = to` and the same range `R = to − from` in whole seconds (`GET /api/v1/query?query=…&time=T`). Exact expressions: [contracts/metrics-source-port.md](contracts/metrics-source-port.md). Formula summary (Engineering recommendation, from the report):

- **API latency p95** = `histogram_quantile(0.95, sum by (le) (increase(<api buckets>{scope}[Rs])))`, seconds → milliseconds in the backend. Linear interpolation inside a bucket makes it an estimate between bucket edges.
- **Error rate** = 5xx requests ÷ all requests of the same population and scope, both from `increase()` over `[Rs]`; ratio in the API, percentage only in the frontend.
- **Telemetry lag p95** = p95 of (committed latest-state update − `observed_at`) for applied messages with a non-negative duration, seconds → milliseconds.
- **Counts** from `increase()` are extrapolated estimates (can be fractional); the API reports `floor` and flags them as estimates. `increase()` handles counter resets (backend restarts).
- **Invalid results:** an empty vector where a value is expected, `NaN`, `±Inf`, a negative value, or a ratio above 1 are never shown; the denominator 0 gives count 0 and therefore `INSUFFICIENT_SAMPLES`, never 0 %.
- **Real zero vs no data:** a scope with ≥ 100 requests and no 5xx shows 0 % (numerator `or vector(0)`, because Micrometer creates the 5xx series only after the first 5xx); a scope with no requests shows `INSUFFICIENT_SAMPLES`.

## R11. Testing PromQL for real

`app/monitoring/alerts.test.yml` already uses `promtool test rules` (documented in `doc/content/development/delivery-rollback.md:71`), but no CI workflow or Makefile target runs it (grep of `.github/workflows/*.yml` and Makefiles, 2026-12-07). `promtool test rules` supports `promql_expr_test` with deterministic `input_series`.

**Consequence (Engineering recommendation):** write the panel's queries, instantiated for fixed inputs (for example `R = 3600`, one fixed organization UUID), in `app/monitoring/technical-metrics.test.yml` with hand-computed expected values, and add one CI step (plus a `make` target) that runs `promtool` from the already-used `prom/prometheus:v3.16.0` image on both test files. A backend unit test asserts the adapter renders exactly the same query strings for the same inputs, so the promtool test and the code cannot drift apart. This is a CI step, not new runtime infrastructure.

## R12. Coverage: telling "no activity" from "not collected" (RQ11)

A healthy `up{job="backend"}` today says nothing about whether the **new** meters existed earlier in the window: before the release that adds them, the scrape was healthy but the series did not exist. Absence of an organization's series is also ambiguous: Micrometer creates a tagged series only after the first observation, so a quiet organization and a collection gap look the same.

**Consequence (Engineering recommendation, Reviewer decision RQ11 for the 90 % threshold):**

- The release that adds the meters also registers an always-present gauge `workwheels.technical.metrics.instrumentation` (value 1, common tags only). Its stored samples prove both "Prometheus scraped" and "this instrumentation was deployed".
- **API coverage** = `min(1, sum(count_over_time(workwheels_technical_metrics_instrumentation{job="backend"}[Rs])) × S ÷ R)`, with `S` the scrape interval (15 s, configured in the backend to match `prometheus.yml`). Counting stored samples (not instant lookups) avoids Prometheus' 5-minute lookback hiding gaps.
- **Telemetry coverage** = the smaller of API coverage and `sum(sum_over_time(telemetry_mqtt_subscribed{job="backend"}[Rs])) × S ÷ R` (samples in which the MQTT consumer was subscribed). A stopped simulator with a subscribed consumer is "no activity" (`INSUFFICIENT_SAMPLES`); a broker outage is "not collected" (`INSUFFICIENT_COVERAGE`).
- Coverage is the same for every organization: one scrape carries every organization's series, so there is no per-organization collection failure. An organization with no traffic has full coverage and lands in `INSUFFICIENT_SAMPLES`.
- Limitation stated plainly: the sum assumes one backend instance per environment (as deployed). Two overlapping instances would over-count; `min(1, …)` caps the ratio but would hide a gap in one of them.
- Practical effect for the PO: the 7-day preset equals the retention, and the 1 GB cap can evict older data first, so the 7-day view will often be `INSUFFICIENT_COVERAGE`, especially in the first week after the release. That is the honest answer, not a bug.

## R13. Per-organization dimension: alternatives, cardinality, retention, privacy, security (XD-18)

### Alternatives checked against the code

| Option | What it means | Verdict |
| --- | --- | --- |
| **A.** Add `organization` to `http.server.requests` | Every `uri × method × status × outcome × exception × le` combination multiplied by (organizations + 1) | Rejected (Engineering recommendation): multiplies the largest meter, grows with every route and every organization |
| **B.** Keep `http.server.requests` per route without organization; add one small timer `workwheels.api.requests{organization, server_error}` with the same SLO buckets; add `organization` to `telemetry.lag` | One extra series family whose size depends only on organizations | **Recommended** (Engineering recommendation) |
| **C.** Per-organization request log in PostgreSQL | New table, write per request | Rejected: contradicts ADR 0008 ("`reporting` queries Prometheus") and Table 4.5, and is new storage |
| **D.** Platform-only (no organization dimension) | Original RQ1 recommendation | Fallback if XD-18 is rejected; contradicts the Reviewer decision RQ1 and UC10/US21/N6 wording |

### The label

- Name `organization`; value = the organization's existing internal UUID (`organization.id`), or `none`. No new key table, no migration (Engineering recommendation). The UUID is random and non-guessable, but it **is** a tenant identifier and appears in API responses (`GET /api/v1/organizations`); calling it "opaque" does not change that. A separate random metrics key was considered: it would add a migration and a lookup, and anyone able to use it would also need the mapping, so it buys little; it is listed as an alternative for the ADR reviewers.
- Never an organization name, slug, department, user, e-mail, token, vehicle or booking identifier.
- **Requests:** `organization` = the caller's organization when their organization-role memberships resolve to exactly one organization (`CLIENT_MANAGER`, `EMPLOYEE`, same rule as `TenantContextFilter`); `none` for unauthenticated calls, `FLEET_MANAGER`, `TECHNICIAN`, `ADMIN`, and ambiguous memberships. So an organization's figures cover requests made by its own users, not operator actions on its data. A client manager's own requests rejected by security with 401/403 are counted as `none`, because the organization is resolved only after authentication succeeds. **Pending PO approval** as part of XD-18 (it is what "per organization" will mean to Rui).
- **Telemetry:** `organization` = the vehicle's allocated organization read during ingestion (`none` when unallocated). Prometheus samples are immutable, so a later reallocation never rewrites history: lag recorded before a transfer stays with the old organization. Known limit: the organization is read at the vehicle lookup, a few milliseconds before the commit; a reallocation committed in between is attributed to the previous organization (accepted, documented).
- **No double counting:** each request or applied message increments exactly one `organization` value. Platform view = sum over all values including `none`; organization view = one value. No untagged duplicate series exists for the panel's population. Planned invariant test: sum of per-organization counts plus `none` equals the platform count for the same window.

### Cardinality (estimates, to be measured on the deployed scrape)

Inputs: 15 route templates today; 3 organizations in the seed (`SyntheticDataset.java:40-42`: one operator, two clients) and 3 in the Product Specification workload (`ps.txt:880`); `+1` for `none`. Common tags add no combinations (one value each per release).

| Family | Series per organization value | Seed (3 + none) | 100 organizations |
| --- | --- | --- | --- |
| `http.server.requests` with 10 SLO buckets, no organization (about 45 uri/method/status combinations × 13 series) | — | about 585 | about 585 (grows with routes only) |
| `workwheels.api.requests` (2 `server_error` values × (11 buckets incl. `+Inf` + count + sum)) | 26 | 104 | 2,626 |
| `telemetry.lag` (10 buckets incl. `+Inf` + count + sum) | 12 | 48 | 1,212 |
| Option A instead, `http.server.requests` × organization | about 585 | about 2,340 | about 59,000 |

Storage at 15 s scrape for 7 days = 40,320 samples per series. Option B at seed size adds about 150 series ≈ 6 million samples ≈ 10 MB (at roughly 1.5 bytes per sample); at 100 organizations about 3,840 series ≈ 155 million samples ≈ 230 MB, a quarter of the 1 GB cap. Head memory at a few KB per active series stays far below `mem_limit: 512m` in both cases. These figures are planning estimates; the implementation must measure series count (`prometheus_tsdb_head_series`) and TSDB size on the deployed stack before and after.

Guard (Engineering recommendation): organizations are created only by fleet managers (`SecurityConfiguration.java:132-133`), so the value set is bounded by real tenants, not by user input. A Micrometer `MeterFilter` cap on `organization` values is optional and not proposed now (KISS); revisit if the organization count approaches hundreds.

### Retention and privacy

- Retention unchanged: 7 days / 1 GB, the same as every other series. No organization deletion exists today, so there is no erasure case; if one is added, its series age out within 7 days.
- No personal data in any label. Per-organization request volume, error rate and timing are **tenant business information** (for example, a hospital's activity at night), which is exactly what the Product Specification sentence excludes.
- Who can see it: anything on the environment's Compose network (Prometheus is unauthenticated there), Grafana users (operator staff, authenticated), and through the API only the organization's own client managers plus fleet managers and admins at platform level. Grafana dashboards must not add per-organization panels unless the amendment allows it.

### Security

- The organization in a query comes only from the server: the caller's membership (a `java.util.UUID`) for client managers. No client string is ever interpolated into PromQL; the period is an enum preset, so PromQL injection is not possible by construction.
- A client manager asking for another organization gets the same `404 ORGANIZATION_NOT_FOUND` as for an unknown organization (XD-14, no existence leak).
- Fail-closed: a client manager without exactly one organization gets 403, never the platform view.
- Prometheus stays unpublished; Grafana stays on loopback behind authentication (`compose.monitoring.yml`).

## R14. Proposed amendment texts (XD-18, not approved)

None of these texts is in force. They are proposals for the named approvers. Until all are approved, the spec stays "not approved".

**ADR 0008 — amendment (approver: team/architecture; Pending)**

> *Amendment 2026-12-xx (WW-117).* Metrics carry no personal data. One tenant dimension is allowed: the label `organization`, whose value is the organization's internal identifier or `none`, and only on `workwheels.api.requests` and `telemetry.lag`. No organization name, department, user, e-mail, token, vehicle or booking identifier appears in any label. The backend derives the value from the authenticated membership (requests) or the vehicle's allocation at ingestion (telemetry), never from client input. Prometheus stays unpublished and Grafana authenticated; retention stays bounded. The `reporting` module serves an organization's values only to that organization's client managers and platform-wide values to fleet managers and admins. Adding the label to any other meter needs a new amendment.

**WW-117 AC5 — rewording (approver: PO; Pending)**

> Current: "Metric labels contain no tenant or personal data."
> Proposed AC5: "Metric labels contain no personal data; the only tenant data is the organization's internal identifier, on the meters allowed by ADR 0008."
> Proposed new AC6: "A client manager sees technical metrics only for their own organization, determined from their account and never from the request; operators and admins see platform-wide values."

**Product Specification data section (`ps.txt:1007`) — wording (approver: PO; Pending)**

> "…separate Prometheus time series; no personal data in labels, and no tenant business data beyond the organization's internal identifier on the technical-metrics meters allowed by ADR 0008."

**QA Manual §4.3, Security and resource management — wording (approver: QA owner; Pending)**

> "Expose approved aggregate technical metrics, platform-wide or per organization, through authorised reporting APIs; the only tenant label is the internal organization identifier allowed by ADR 0008; tenant-scoped business KPIs remain in PostgreSQL…"

**Follow-ups after approval (not decisions):** update the `prometheus.yml:8` comment in the implementation PR; QA updates WW-121 scenario 4 and adds the isolation scenario.

**Example for the PO.** Rui (Hospital da Ria) opens the panel for the last hour. Today's AC5 allows only "the whole platform had p95 240 ms, 0.3 % errors over 9,800 requests", which mixes the university's traffic into his SLA check. With the amendment he sees "your organization: p95 180 ms, 0.1 % errors over 2,150 requests". Inês (fleet manager) still sees the platform figure.

## R15. Re-estimate (proposed, not agreed)

Jira says "Suggested estimate: 3 (not yet agreed)", written for a platform-only panel without the missing meters. With the 2026-12-07 scope:

| Part | Size |
| --- | --- |
| HTTP SLO buckets + `workwheels.api.requests` filter with organization attribution and 5xx class | medium |
| `telemetry.lag` + invalid counter + organization from fleet (FleetApi contract) | small–medium |
| Coverage marker and coverage queries | small |
| `reporting` module: port, Prometheus adapter, policy with four states, presets, scope resolution | medium |
| promtool PromQL tests + CI step | small |
| Isolation, role and attribution tests (two organizations, transfer, `none`, invariant sum) | medium |
| Panel in three areas, accessibility | small–medium |
| ADR/AC/Spec/QA wording proposals and follow-up | small |

**Proposed estimate: 8** (was 3). If XD-18 is rejected and the panel is platform-only, the organization attribution, fleet contract and isolation tests drop out: **5**. Both are proposals for the team's estimation, not agreed values.

## R16. Dependencies changed by this review

- XD-20 says "WW-117 is independent except for the ADR 0008 approval". Per-organization telemetry lag adds a **Developer contract with the fleet module owner** (additive nullable `organizationId` on `VehicleRef`). It is small and does not wait for any I4 story, but it is a dependency. Recorded as an escalation in [review-questions.md](review-questions.md).
- WW-84 and WW-28 consume the meters added here (RQ6); WW-86 consumes the panel and contract (RQ10, XD-18).
