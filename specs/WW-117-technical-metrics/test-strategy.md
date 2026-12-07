> Status: Draft for review, not approved. Prepared 2026-12-07.

# Test strategy: WW-117 — Technical metrics

These are test designs, not executed tests. The QA Manual (I3) asks for selective TDD: the availability policy and the lag measurement are rule logic, so their unit tests are written first. Tags: `@REQ_WW-117` on every scenario, and `@TEST_WW-<n>` once QA creates the per-criterion Tests (keys pending).

## Levels per acceptance criterion

| AC | Unit (JUnit, no Spring) | Integration (Spring + fake Prometheus) | Cucumber (API) | Playwright + axe |
| --- | --- | --- | --- | --- |
| AC1 three values with sample counts | Policy: Available carries value + count; units ms/ratio | Adapter sends the exact PromQL from the contract and parses value + count; controller JSON shape | Fixture series → three values and counts in the response | Client manager sees three values with counts (values "unavailable" in E2E, see below) |
| AC2 unavailable, never 0 or healthy | Policy: every input class → Unavailable with reason; no path yields value 0 for missing data | Fake down (connection refused), slow (beyond timeout), HTTP 500, `status:"error"`, empty vector, `NaN`; one metric down while others answer | Source down → all three `UNAVAILABLE`; below minimum → that metric only | Panel shows the word "unavailable", no 0, no green/healthy state |
| AC3 values match PromQL | — | For a fixture with known buckets and counts, controller output equals the independently computed expected numbers (hand-calculated in the test, not by calling the adapter) | Same fixture through the HTTP API | — (deployed check in [quickstart.md](quickstart.md)) |
| AC4 roles | — | Security slice: 200 for `CLIENT_MANAGER`, `FLEET_MANAGER`, `ADMIN`; 403 for `EMPLOYEE`; technician per RQ7; 401 without session | Same matrix with bearer tokens | Employee sees no panel link; direct URL refused |
| AC5 no tenant/personal labels | Lag meters registered with only common tags | After requests from two synthetic organizations/users and applied telemetry for two vehicles, scrape `/actuator/prometheus` and assert no label value equals any organization id, user subject, e-mail or vehicle identifier used | — | — |

Supporting tests outside a single AC:
- **Lag timer (RQ6), unit, TDD:** with a fixed `Clock`, `APPLIED` records `now_after_upsert − observed_at`; `DUPLICATE`, `STALE`, `FUTURE`, `UNKNOWN_VEHICLE` record nothing; negative duration increments `telemetry.lag.invalid` and records no timer sample.
- **Lag timer, integration:** existing MQTT Testcontainers test extended to assert `telemetry_lag_seconds_count` increases by the number of applied messages.
- **HTTP buckets:** integration test asserts `http_server_requests_seconds_bucket` is exported.
- **Architecture:** ArchUnit: `reporting.domain` free of Spring; `reporting` imports no other module's internals.
- **Frontend unit (Vitest):** panel renders `UNAVAILABLE` as text with reason; never renders 0 when `value` is null; renders an error rate of 0 % when it is an available 0.

## Boundary values

| Input | Cases |
| --- | --- |
| Sample count vs minimum `m` (RQ2) | `m − 1` → unavailable; `m` → available; fractional `m − 0.4` from `increase()` → floor → unavailable |
| Error rate | 0 requests → unavailable (`INSUFFICIENT_SAMPLES`); `m` requests and no failure series ever created since start → available 0 (a real zero, via `or vector(0)`); all failures → 1.0 |
| Period (RQ5) | `from == to` → 422; `from > to` → 422; missing parameter → 422; bounds at the approved limits ±1 s |
| Lag duration | 0 → recorded; −1 ms → invalid counter; very large (hours) → recorded |
| Prometheus timeout | answer just inside and just outside the deadline |
| Counter reset inside the period | fixture with a reset; expected count uses `increase()` semantics |

## Two-tenant test

There is no tenant-owned data in this story, so the usual two-tenant repository test does not apply. The tenant-safety test is the AC5 label scan with two synthetic organizations. AC4 also checks that a client manager of either organization gets the same platform-wide report (pending RQ1).

## Concurrency

Not applicable: read-only, no shared mutable state, no locking (ADR 0003 not involved). Parallel calls to the same endpoint are covered by load, not by a concurrency test.

## Test data

Synthetic only: fixture Prometheus JSON responses written by hand in `src/test/resources/reporting/prometheus/`; two synthetic organizations, users and vehicles from the existing test fixtures; no production data, no secrets.

## Which checks prove it

| Check | Proves |
| --- | --- |
| `make test` | Unit: policy, period validation, lag timer, frontend-independent backend logic |
| `make integration` | Adapter against fake Prometheus, controller, security matrix, label scan, MQTT lag IT, ArchUnit, Cucumber |
| `make frontend-build` | Panel unit tests, typecheck, build |
| `make e2e` | Role visibility, "unavailable" rendering, axe (WCAG 2.2 AA) |

## Not tested here, and why

- Real values in Playwright: the E2E stack has no Prometheus (RQ8). AC1/AC3 are proven at integration level and by the deployed check in quickstart.md.
- SLO attainment (p95 < 500/300/800 ms, lag < 5 s): this story displays metrics and does not verify SLOs; that is WW-84 (k6, simulator run).
- Grafana dashboards and alerts: WW-84.
- Per-vehicle freshness or telemetry history: WW-27.
- Client-side network failures in the error rate: invisible to the server (research R4).
