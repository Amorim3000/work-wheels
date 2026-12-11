> Status: Draft — review consolidated 2026-12-07; not approved. Pending: XD-18.

# Test strategy: WW-117 — Technical metrics

**These are test designs, not executed tests.** Nothing here has run. The QA Manual asks for selective TDD: the availability policy, the lag measurement and the organization attribution are rule logic, so their tests are written first. Oracles are independent of the implementation: expected numbers are hand-computed from deterministic series. Tags: `@REQ_WW-117` on every scenario, `@TEST_WW-<n>` once QA creates the per-criterion Tests.

## Levels per acceptance criterion

| AC | Unit (JUnit, no Spring) | Real PromQL (promtool) | Integration (Spring, WireMock / Testcontainers) | Cucumber (API) | Playwright + axe |
| --- | --- | --- | --- | --- | --- |
| AC1 three values with counts | Policy: AVAILABLE carries value, count, coverage; s → ms | p95, error rate and counts on deterministic series | Controller JSON shape; adapter sends the contract's queries | Values and counts in the response | Panel shows three values with counts (unavailable in E2E) |
| AC2 unavailable, never 0/healthy | Every input class → its state; order of states; 99/100; 0.89/0.90 | Coverage: gap > 10 %, period before the marker, MQTT unsubscribed | Down, slow (> 500 ms), HTTP 500, `status:"error"`, empty, NaN, partial failure | Source down → all `SOURCE_UNAVAILABLE`; below minimum → that metric only | The word "unavailable" with reason; no 0, no green state |
| AC3 values match PromQL | Golden strings equal the promtool file | Expected values hand-computed | — | Same deterministic data through HTTP | — (deployed comparison, quickstart) |
| AC4 roles and scope | Scope resolution: fleet manager/admin → platform; client manager → own org; none → 403 | — | 200 client manager, fleet manager, admin; 403 employee, technician; 401 | Same matrix with bearer tokens | Employee/technician see no link; direct URL refused |
| Proposed AC6 isolation *(XD-18)* | — | Two organizations: org A query ignores org B samples | Client manager A sees only A; `organizationId=B` → 404 like unknown; zero/two orgs → 403 | Two-organization scenario | — |
| AC5 labels | Meters registered with the allowed tags only | — | Label scan after two-organization traffic | — | — |

## Supporting tests outside a single AC

- **Lag timer (TDD):** fixed `Clock`; `APPLIED` records post-upsert time − `observed_at`; `DUPLICATE`, `STALE`, `FUTURE`, `UNKNOWN_VEHICLE` record nothing; negative → invalid counter only; MQTT Testcontainers test checks `telemetry_lag_seconds_count` grows by applied messages.
- **Measurement point:** the clock is read after `upsertIfNewer` returns (test double records call order).
- **Organization attribution *(XD-18)*:** client manager and employee of A → `A`; fleet manager, technician, admin, unauthenticated, ambiguous → `none`; vehicle reallocated A → B mid-window: earlier samples stay on A; unallocated → `none`.
- **No double counting *(XD-18)*:** per-organization counts plus `none` equal the platform count (Prometheus-side in promtool, and on the real scrape in integration).
- **HTTP buckets:** `http_server_requests_seconds_bucket` exported with the agreed `le` values and no organization label.
- **Cardinality:** series count on the deployed stack before/after (T034); a recorded measurement, not a pass/fail gate until thresholds are agreed.
- **Platform health (FR-015, TDD):** unit test of the mapping (`UP`, `DOWN`, `OUT_OF_SERVICE`, `UNKNOWN`, exception, timeout); integration: present for fleet manager and admin, absent for client manager, unchanged when Prometheus is down; Cucumber (API): the same role outline (traceability row FR-015). WW-86 owns only the admin-page E2E that shows it.
- **Architecture:** ArchUnit for `reporting`.
- **Frontend (Vitest):** four states in plain words; never 0 when `value` is null; an available 0 shows 0 %; ratio → percentage; counts marked approximate.

## Boundary values

| Input | Cases |
| --- | --- |
| Sample count (min 100) | 99 → `INSUFFICIENT_SAMPLES`; 100 → available; 99.6 from `increase()` → floor 99 → `INSUFFICIENT_SAMPLES` |
| Coverage (min 0.90) | 0.89 → `INSUFFICIENT_COVERAGE`; 0.90 → passes |
| Error rate | 0 requests → `INSUFFICIENT_SAMPLES`; ≥ 100 requests and no 5xx series ever created → available 0; all 5xx → 1.0 |
| Period | each preset; missing → `PT1H`; unknown value → 422 |
| Lag | 0 → recorded; −1 ms → invalid counter; hours → recorded (last bucket) |
| Prometheus deadline | answer just inside and just outside 500 ms |
| Counter reset in window | promtool series with a reset; expected count uses `increase()` semantics |

## Two-organization tests

Required now (they were "not applicable" in the first draft): isolation of the API answer, attribution of the meters, the no-double-counting invariant, the label scan. They use real PostgreSQL with the application user (no BYPASSRLS) for the membership lookup, and synthetic organizations, users and vehicles.

## Ownership of tests

- **WW-117 owns:** everything above.
- **Consumers own:** WW-86 — the admin platform-health page places the panel and shows `platformHealth` (the E2E check that both render there); WW-84 — dashboards and alerts using the meters; WW-28 — the SLO3 run reading `telemetry.lag`.

## Which checks prove it

| Check | Proves |
| --- | --- |
| `make test` | Policy, period, scope resolution, lag timer, golden strings, `platformHealth` mapping |
| promtool target (new, CI) | PromQL values, counts, coverage, isolation in queries |
| `make integration` | WireMock adapter, controller, security and isolation, `platformHealth` presence by role, attribution, label scan, MQTT lag IT, ArchUnit, Cucumber |
| `make frontend-build` | Panel unit tests, typecheck, build |
| `make e2e` | Role visibility, unavailable rendering, axe |
| Deployed comparison (quickstart) | AC3 end to end: synthetic load → series → PromQL → API → panel, same period and organization |

## Not tested here, and why

- Real values in Playwright: no Prometheus in E2E (RQ8).
- SLO attainment: WW-84 (k6) and WW-28 (simulator). The aggregated p95 does not prove per-endpoint SLOs.
- Grafana dashboards and alerts: WW-84.
- Client-side network failures: invisible to the server.
