> Status: Draft for review, not approved. Prepared 2026-12-07.

# Review questions: WW-117 — Technical metrics

Ten open points. Recommendations are recommendations only: nothing here is decided. "Blocks the spec" means the spec cannot be approved as is; "blocks implementation" means the spec can be approved with the marker, but the affected code cannot be finished.

| ID | Topic | Blocking | Who decides |
| --- | --- | --- | --- |
| RQ1 | Platform-wide or tenant-only values for client managers | Blocks the spec | PO |
| RQ2 | Minimum sample count for "too few samples" | Blocks implementation | PO with QA |
| RQ3 | Which responses count as errors | Blocks implementation | PO with QA |
| RQ4 | One API latency figure or per route | Blocks implementation | PO with QA |
| RQ5 | Period-selection bounds and presets | Blocks implementation | PO (DevOps gives the retention limit) |
| RQ6 | Who adds the lag timer and HTTP histogram buckets | Blocks implementation | Team |
| RQ7 | Technician access | Non-blocking | PO |
| RQ8 | Test environment: WireMock and Prometheus in E2E | Blocks implementation (test tasks) | Engineering, team |
| RQ9 | Does SLO5 apply to this endpoint; timeout budget | Non-blocking | QA |
| RQ10 | WW-86 AC6 is still "to confirm at refinement" | Non-blocking for WW-117 | PO (in WW-86) |

---

## RQ1. Do client managers see platform-wide values or only their organization's?

**Context and source.** Jira AC5 and ADR 0008 say metric labels carry no tenant data, and the Jira workflow note says to ask before adding tenant labels. The Spec describes the same metrics as tenant-scoped: UC10 "managers inspect tenant-scoped business KPIs and technical metrics", US21 "Tenant-scoped calculations", N6 "tenant filter applies". Without a tenant label Prometheus can only return platform-wide values (research R6).

**Why it matters.** It decides what AC1's numbers mean for Rui and the `scope` field of the contract. It can also be read as one client seeing an aggregate that includes other clients' traffic. That aggregate holds no identifiable data, but the product should accept it explicitly.

**Alternatives.**
1. *Platform-wide for every role, labelled "whole platform".* No label changes and it fits AC5. Rui sees the operator's technical service level, which is what an SLA check needs. Cost: it does not literally match "tenant-scoped".
2. *Tenant label on HTTP metrics (organization id).* Gives per-tenant values, but contradicts AC5 and ADR 0008, needs a new ADR, raises cardinality, and telemetry lag still has no tenant without a vehicle→org lookup.
3. *Per-tenant figures from the database instead of Prometheus.* That is a different source, contradicts ADR 0008 ("reporting queries Prometheus") and Table 4.5, and there is no request log in PostgreSQL.

**Recommendation.** Option 1. Technical metrics describe the shared platform, and the SLA is the operator's. Correct UC10/US21/N6 wording so that "tenant-scoped" applies to business KPIs (WW-90) only.

**Blocking?** Blocks the spec (FR-010). **Who decides:** PO.

## RQ2. What is the minimum sample count for "too few samples"?

**Context and source.** Jira AC2. Neither the Spec nor the QA Manual gives a number. QA §4.3 mentions only "calibrated minimum sample counts" for alerts and "missing or insufficient data is unknown, not healthy".

**Why it matters.** FR-006, the domain policy, Cucumber boundary scenarios (min−1, min).

**Alternatives.**
1. *One configurable minimum for all three metrics,* set by PO/QA. Simple, and one number to explain.
2. *Per metric:* p95 needs more samples to mean anything than an error ratio does. More precise, with three numbers to agree.
3. *Statistical rule:* for example, p95 needs at least 20 samples so that at least one sample lies above it. Principled, but harder to explain to a client manager.

**Recommendation.** Option 1, configurable (`work-wheels.reporting.min-samples`), and the same value the alert rules will use (WW-84), so the panel and alerts agree. I am not proposing a value: the QA Manual says it must be calibrated, and inventing one would be a guessed default.

**Blocking?** Blocks implementation (policy tests need the boundary). **Who decides:** PO with QA.

## RQ3. Which responses count as errors?

**Context and source.** Jira design note: "error rate counts technical failures; expected business refusals (QUOTA_EXCEEDED etc.) aren't errors". Spec Table 4.3: "technical error rate, denominator recorded". QA §4.3: "unexpected errors separately from business refusals". `doc/content/qa/slo-and-load.md:26` (k6): every status except 200/201/409/422 is a failure, so 400, 401, 403 and 404 count. The server sees `status` and `outcome`, not the refusal `code` (research R4). Network errors never reach the server.

**Why it matters.** FR-002, the PromQL failure filter, and consistency with SLO1 measurements.

**Alternatives.**
1. *5xx only* (`outcome="SERVER_ERROR"`). This is the clearest "technical failure": 4xx are client or business outcomes. It differs from k6.
2. *k6 definition* (everything except 200/201/409/422). Matches SLO1, but counts an expired session (401), a forbidden call (403) or a not-found lookup as platform errors.
3. *5xx plus 429/408* (overload and timeouts). In between.

**Recommendation.** Option 1, and align `slo-and-load.md` so that k6 reports the same split separately (QA owns that file). Show in the panel's help text that network failures seen by clients are not included.

**Blocking?** Blocks implementation. **Who decides:** PO with QA.

## RQ4. One API latency figure, or per route?

**Context and source.** The Jira AC asks for "API p95 latency" (one figure). SLO1/2/5 are per endpoint (POST bookings, GET vehicles, dashboard/KPI). QA §4.3 says per route and method, and never average instance percentiles. Booking and dashboard endpoints do not exist yet (WW-30, WW-89/90).

**Why it matters.** FR-001, the route filter in every query, and the contract's shape (one metric, or a list per route).

**Alternatives.**
1. *One figure across all `/api/v1` routes* except `/api/v1/status` (public health) and actuator. This matches the AC as written and is simple. It mixes fast and slow routes.
2. *One figure per SLO route* (booking, search, dashboard). This maps straight onto SLO1/2/5, but most values would read unavailable until those stories land, and the contract becomes a list.
3. *Both:* the overall figure now, with SLO-route breakdown added later as an optional contract field.

**Recommendation.** Option 3: ship the overall figure (AC), keep the contract additive so per-SLO figures can be added once the endpoints exist.

**Blocking?** Blocks implementation (route filter). **Who decides:** PO with QA.

## RQ5. Which periods can be selected?

**Context and source.** Jira: "for a chosen period". There is no bound in the Spec, QA Manual or Jira. Technical ceiling: Prometheus keeps 7 days / 1 GB (`app/compose.monitoring.yml:11-12`); the scrape interval is 15 s, so periods under about a minute have almost no data.

**Why it matters.** FR-004, request validation (422), UI control, boundary tests.

**Alternatives.**
1. *Presets only* (last hour, last 24 h, last 7 days). This is simple to use and test, and every option fits within retention.
2. *Free from/to* within [now − 7 days, now], minimum 5 minutes. Most flexible, with more validation.
3. *Presets plus custom.* The most UI work.

**Recommendation.** Option 1 for I4 (the API still takes `from`/`to`, so option 2 can follow without a contract change). The 7-day ceiling is a technical fact; the presets are the PO's choice.

**Blocking?** Blocks implementation (validation and UI). **Who decides:** PO; DevOps confirms retention.

## RQ6. Who adds the telemetry lag timer and the HTTP histogram buckets?

**Context and source.** Neither exists (research R2, R3). ADR 0008 decides that lag is a Micrometer timer; no code implements it. WW-84 says "Metrics available to WW-117". WW-84 ties SLO3 to WW-28. QA §4.3 says "extend TelemetryMetrics".

**Why it matters.** Without them, AC1 cannot show p95 latency or lag at all (both would be permanently unavailable). It also affects constitution principle 3 (scope).

**Alternatives.**
1. *WW-117 adds both* (small: one config line, one timer, one counter). This unblocks the story itself, and WW-84 and WW-28 reuse them.
2. *WW-84 adds both* (it owns monitoring). WW-117 then waits for WW-84, which is blocked by WW-131.
3. *Split:* WW-84 adds the buckets and WW-28 the lag timer. That spreads two small changes over two blocked stories.

**Recommendation.** Option 1, with names fixed in [contracts/metrics-source-port.md](contracts/metrics-source-port.md) and WW-84/WW-28 told.

**Blocking?** Blocks implementation. **Who decides:** Team (Francisco owns WW-84 and WW-117; Nuno owns WW-28).

## RQ7. Can technicians see the panel?

**Context and source.** Jira AC4 lists client managers, operators and admins as allowed, and employees as refused. Technicians are not mentioned. ADR 0014 lists operator and technician as separate roles, but `TenantContextFilter.java:37-40` groups them as operator scope.

**Why it matters.** FR-008, security rule, one 403/200 test.

**Alternatives.** (1) Refuse, by default deny. This keeps the panel for people who judge the SLA. (2) Allow, since technicians are operator staff.

**Recommendation.** Refuse. The panel is for SLA and platform oversight, not field work. It can be added later without a contract change.

**Blocking?** Non-blocking: the role rule is one line either way. **Who decides:** PO.

## RQ8. Test environment: WireMock, and Prometheus in the E2E stack

**Context and source.** Jira names WireMock. It is not in `pom.xml` (research R8). The E2E stack has no Prometheus and no Prometheus endpoint (research R9), and Jira says to ask before new infrastructure.

**Alternatives.**
1. *Add WireMock (test scope); leave E2E without Prometheus.* E2E then proves AC2/AC4 and axe, while AC1/AC3 are proven by IT plus a deployed check.
2. *Use `MockRestServiceServer`* (no new dependency) and a closed port for "down". This covers the same cases but is less realistic for timeouts.
3. *Also add Prometheus to the E2E stack* so Playwright sees real values. It is new infrastructure, so it needs approval.

**Recommendation.** Option 1.

**Blocking?** Blocks the test tasks. **Who decides:** Engineering (dependency), team (infrastructure).

## RQ9. Does SLO5 apply to this endpoint?

**Context and source.** SLO5: p95 of "user dashboard and KPI endpoints" < 800 ms. Whether a technical-metrics endpoint is a "KPI endpoint" is not stated.

**Why it matters.** It sets the Prometheus timeout (six queries per request) and whether k6 (WW-84) must load this endpoint.

**Recommendation.** Treat it as in scope of SLO5. The overall Prometheus deadline should sit well below 800 ms, with queries run in parallel. This is non-blocking: it sets a config value.

**Who decides:** QA.

## RQ10. WW-86 AC6 is "to confirm at refinement"

**Context.** WW-86 says the platform-health criterion "was added on 29 Nov to cover FR-M3; confirm it at refinement". FR-M3 is a Should. WW-117's contract is role-agnostic either way.

**Recommendation.** No change here. If WW-86 drops AC6, WW-117 AC4 still gives admins the panel.

**Blocking?** Non-blocking for WW-117. **Who decides:** PO in WW-86.

---

## Inconsistencies found (report only, not resolved)

1. **Tenant scope:** Spec UC10, US21 and N6 ("tenant-scoped" technical metrics) versus Jira AC5, ADR 0008 and Spec §4.3 ("no tenant data in labels"). See RQ1.
2. **ADR 0008 "work not done" is out of date:** it names the `micrometer-registry-prometheus` dependency and a "Prometheus service and scrape config in `app/compose.yml`". Both now exist, but the scrape lives in the separate `app/compose.monitoring.yml` overlay and `app/monitoring/prometheus.yml` (WW-77), not in `compose.yml`; the dependency is in `pom.xml:43-44`.
3. **ADR 0008 decides a lag timer that does not exist** in code (`TelemetryMetrics.java` has only a counter).
4. **WW-84 "blocks" WW-117 for the Prometheus scrape**, but the scrape is already on `main` from WW-77. What WW-117 actually lacks (HTTP histogram buckets, lag timer) is not in WW-84's checklist.
5. **Two error-rate definitions:** `doc/content/qa/slo-and-load.md:26` (k6: 400/401/403/404 are failures) versus Jira and QA §4.3 (technical failures, separate from business refusals). See RQ3.
6. **WW-97** (umbrella Test for WW-90) is still titled "… technical metrics unknown when data missing", but technical metrics moved to WW-117/WW-121 on 29 Nov.
7. **Missing Jira links:** WW-117 is not linked to WW-90, which it was split from, and WW-86 is not linked to WW-117 (AC6).
8. **WW-121 umbrella coverage:** its scenarios cover the client manager (allowed) and the employee (403), but not operator or admin access (AC4), period selection, or the partial case where one metric is unavailable and the others are not.
9. **components.md** still lists Prometheus as "(planned)", although the monitoring overlay exists.
10. **ADR 0013 citation:** Jira and Table 4.3 cite ADR 0013 for this story. ADR 0013 covers the active flag, faults and the current-state table (where the lag ends), and says nothing about technical metrics. This is minor, but the reference is weak.
11. **WW-86 vs FR-M3 priority:** WW-117 is Must (FR-C5), while the admin reuse comes from FR-M3 (Should) and an unconfirmed WW-86 AC. This is consistent if AC4 alone gives admins the panel.
12. **PR #80 (tier b) on platform health:** `pr80-adr-diff` row 6 describes FR-M3 platform health as `/actuator/health` and metrics for ADMIN and FLEET_MANAGER, which matches `SecurityConfiguration.java:106-107`. Client managers cannot reach `/actuator/**`, which is why WW-117 needs its own endpoint. No other PR #80 decision touches this story.

## Cross-story review (2026-12-07)

Recorded after all nine I4 specs were drafted. These are coherence notes. None is a decision; each needs review with the stories named.

- C11: **WW-117 scope.** The panel is platform-wide (no tenant labels, AC5 and ADR 0008), while UC10, US21 and N6 call technical metrics tenant-scoped (WW-117 RQ1). WW-86 AC6 reuses the same response.
