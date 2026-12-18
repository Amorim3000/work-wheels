# SLOs and k6 load test for the critical flow

Jira [WW-57](https://work-wheels-tqs.atlassian.net/browse/WW-57). Status on 2026-11-25:

| Item | State |
|---|---|
| SLO definitions | **Agreed** by the Product Owner on 2026-11-25 ([ADR 0017](../architecture/decisions/0017-mvp-scope-extensions-and-quality-targets.md)); SLO2 tightened to 300 ms |
| `app/load/k6-booking-flow.js` | **Prepared, not executed on the reference environment**: the script targets the WW-29 search route and WW-30 booking route; only local runs are recorded |
| `app/load/k6-smoke.js` | Availability probe of `/api/v1/status` only. **Not** a performance result for any business flow |
| Executed load test results | **None** |

!!! warning "What the smoke test proves"
    A passing status probe shows the process answers a trivial request. It says nothing about booking, search or telemetry performance. No SLO below may be reported as met because the probe passed.

## 1. Agreed SLOs for the critical flow (search, then book)

The IDs follow the [Product Specification](../requirements/product-specification.md) (section 4.2) so that one set of SLOs exists. If the specification changes a number, this table changes with it. Environment: a deployed instance (staging) with synthetic seed data of 3 organizations, 6 departments, 4 hubs, 60 vehicles and 10 000 historical bookings; the test client runs on a separate host.

| SLO | Objective | Formula and unit | Threshold | Load and window | Verified by |
|---|---|---|---|---|---|
| SLO1 | Booking is fast | 95th percentile of the duration of `POST /api/v1/bookings`, ms; error rate = failed requests ÷ requests | p95 < 500 ms; error rate < 1 % | 50 concurrent virtual users, 5 min, mixed organizations | `k6-booking-flow.js`, threshold `http_req_duration{name:book}`, `http_req_failed` |
| SLO2 | Search is fast | p95 of `GET /api/v1/availability` (hub, type, start, duration), ms | p95 < 300 ms | 50 concurrent virtual users, 5 min, same dataset | `k6-booking-flow.js`, threshold `http_req_duration{name:search}` |
| SLO4 | No double booking or quota overrun under concurrency | count of overlapping bookings and quota overruns | 0 and 0 | 200 concurrent attempts on the last slot | Integration test (Testcontainers) first; k6 may add load |
| SLO3, SLO5–SLO8 | Telemetry lag, dashboard, availability window, charges, journey time | see Product Specification | see Product Specification | not covered by this k6 script | Simulator run, integration tests, Playwright (I3/I4) |

Counted as failed: network errors and any HTTP status other than 200, 201, 409 and 422. A `409` or `422` is a valid business refusal (overlap, quota, validation) and counts toward latency but not as an error. A request is never excluded to improve the percentile.

**Approval.** Agreed by the Product Owner (Afonso) on 2026-11-25 ([ADR 0017](../architecture/decisions/0017-mvp-scope-extensions-and-quality-targets.md)); record it also as a Jira comment on WW-57. The numbers are working figures to be recalibrated after the first baseline run on representative data (I4).

**SLO2 route change (pending official sync).** WW-29 attaches SLO2 to `GET /api/v1/availability`, a read-only employee search with the same four values the booking body takes. The 300 ms threshold, the 50 virtual users, the 5-minute window and the dataset do not change. The Product Specification (Table 4.2) and the product baseline still name `GET /api/v1/vehicles` with a slot filter; the owner must sync that text before the official baseline (WW-29 RQ-01). `GET /api/v1/vehicles` stays the inventory route and keeps its own roles, filters and response shape; it is not the SLO2 route.

### SLO5: dashboard endpoints

`app/load/k6-dashboards.js` (Jira WW-164) reads `GET /api/v1/dashboard/fleet` and `GET /api/v1/dashboard/tickets` with 25 users and fails above p95 800 ms. With `CLIENT_TOKENS` it also reads `GET /api/v1/department-usage`, with and without a period (WW-24). That endpoint's SLO5 cannot be measured until booking exists: today its sections are unavailable. The server side of the same window can be read from Prometheus (WW-117 buckets):

```promql
histogram_quantile(0.95, sum by (le, uri) (increase(http_server_requests_seconds_bucket{job="backend",uri=~"/api/v1/dashboard/.*"}[5m])))
```

A run on a developer machine is recorded as a local measurement; SLO5 is only met or missed on the reference environment above.

## 2. Business KPIs versus technical metrics

| Kind | Metric | Definition | Source | Owner |
|---|---|---|---|---|
| Business KPI | Fleet utilization | time in use (trips) ÷ time active, per department and period ([ADR 0013](../architecture/decisions/0013-vehicle-availability-faults-and-maintenance.md)) | booking and fleet tables, dashboard (US04) | Product Owner |
| Business KPI | Vehicle availability | time available ÷ time active ([ADR 0013](../architecture/decisions/0013-vehicle-availability-faults-and-maintenance.md)) | fleet overview (US06) | Product Owner |
| Business KPI | Mean time to repair | hours from fault ticket opened to resolved | maintenance tickets (US15) | Product Owner |
| Technical | API latency p95 | per endpoint, ms | k6 summary, Micrometer if adopted | QA Engineer |
| Technical | Error rate | failed ÷ total requests | k6 summary, application logs | QA Engineer |
| Technical | Telemetry lag | `observed_at` to latest-state update, s | simulator run and timer | DevOps Master |

KPIs describe the service to clients and are not pass/fail tests; technical metrics have thresholds.

## 3. Running the booking-flow test

Preconditions: deployed instance with the search and booking API, synthetic seed data, one bearer token per seeded organization for an employee of each (3 tokens, comma-separated, stored as secret `K6_BEARER_TOKENS`, never in the repository). Virtual users use the tokens in rotation, which gives the mixed-organization load of SLO1.

```bash
BASE_URL=https://staging.example TOKENS=tokenOrgA,tokenOrgB,tokenOrgC [HUB_IDS='hubA1|hubA2,hubB1,hubC1'] [VEHICLE_TYPE=ELECTRIC_BIKE] \
  k6 run --summary-export=k6-summary.json app/load/k6-booking-flow.js
```

or the manual workflow `Load test` with scenario `booking-flow` (it uploads `k6-summary.json` as artifact `k6-summary`).

**Anti-false-positive guards.** `setup()` aborts when fewer than 3 tokens are given. The thresholds `http_reqs{name:book}` and `http_reqs{name:search}` require `count>0`, so a run in which no vehicle was found (and no booking was attempted) fails instead of passing vacuously (checked: a k6 run without such samples exits with code 99). Both were added after the independent Codex review (see the AI log). Requests follow ADR 0010: availability by hub, type, start and duration, and a booking request without a vehicle id (the system assigns it); starts stay within the 30-day horizon. Each token uses only its own organization's hubs, from `HUB_IDS` (per organization, in `TOKENS` order) or from `GET /api/v1/hubs` called with that token; if any organization has no hubs, `setup()` aborts. `VEHICLE_TYPE` must match a seeded type (`ELECTRIC_BIKE` or `CARGO_BIKE`). `setup()` also calls `GET /api/v1/availability` with the four required values and aborts unless it answers `200` with a `vehicles` array; that shape check distinguishes the search route from the inventory list. Without the endpoint no measurement is taken, so the run cannot pass. The guard was first verified on 2026-11-19 against the skeleton application, before the route existed:

```text
test aborted: Critical flow not available: GET /api/v1/vehicles returned 404. No measurement taken.
exit code 108
```

An aborted run is **not** a pass. k6 still prints `✓` for some thresholds that had no samples (for example `checks`); read the exit code and the abort line, not the tick marks.

`docker run grafana/k6:1.3.0 inspect k6-booking-flow.js` parses the script (syntax check only, not a performance result).

## 4. Evidence and hand-off

| When | What | Who |
|---|---|---|
| I2 (this PR) | SLO proposal, prepared script, guard verified | QA Engineer |
| I2 | PO approval of SLOs (agreed 2026-11-25, ADR 0017); Jira comment pending | Product Owner |
| I3 | Search and booking implemented; Testcontainers test for SLO4 | Developers |
| I4 | First baseline k6 run on deployed instance with representative data; summary linked in the QA manual (T5) | QA Engineer + DevOps Master |

Until that run exists, practice T5 stays *Partial* and no SLO is claimed as met.
