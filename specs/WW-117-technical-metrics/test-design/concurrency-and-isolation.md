# WW-117: concurrency and tenant-isolation test design

Independent test design, 2026-12-11. Derived from `spec.md` (FR-001..FR-016, edge cases, SC-001..SC-007), `contracts/technical-metrics-api.md`, `contracts/metrics-source-port.md`, `data-model.md`, the register (XD-14, XD-16, XD-18) and ADR 0008. Not derived from any implementation, and nothing here has run.

WW-117 writes nothing to PostgreSQL. It reads the caller's membership and queries Prometheus. So its "concurrency" questions are not lock races. They are about measurement under concurrent activity: parallel queries under one deadline, counting under concurrent traffic, attribution when an allocation changes, and the lag measurement point. Its isolation questions concern the scope of the answer, the labels on the meters, and what reaches a PromQL string.

## Techniques

- **WireMock stub of the Prometheus HTTP API.** It gives per-query answers, delays and faults. Requests are recorded so tests can assert which queries were sent, their `time`, their range and their matchers. It never proves PromQL semantics.
- **promtool** (`promql_expr_test`, file `app/monitoring/technical-metrics.test.yml`): deterministic `input_series`, R = 3600, S = 15, two fixed organization UUIDs plus `none`, and hand-computed expected values. A backend unit test asserts that the adapter renders exactly the promtool expressions for the same inputs (golden strings).
- **Real scrape** of `/actuator/prometheus` in a Spring integration test. The meter registry is read after controlled traffic.
- **PostgreSQL**: Testcontainers, application role without BYPASSRLS (checked first with `SELECT rolbypassrls FROM pg_roles WHERE rolname = current_user` = `false`), for the membership lookup only.
- Repetitions: concurrency cases run **50 times** with a `CyclicBarrier` start and a fresh registry each time, unless stated otherwise. The clock is a fixed, injected `Clock`.

## Concurrency and timing cases

| Id | Situation | Oracle | Technique |
| --- | --- | --- | --- |
| C-117-01 | All seven queries of one request run in parallel under **one** 500 ms deadline. The stub delays them by 100, 200, 300, 400, 450, 480 and 490 ms | All metrics `AVAILABLE`; total endpoint time < 800 ms (SC-007). The deadline is overall, not per query: if the queries had run in sequence, the same delays would have exceeded it | WireMock fixed delays; wall time measured; 50 runs, p95 recorded (a measurement, not a gate until RQ9 is calibrated) |
| C-117-02 | Same, but the `lagCount` query alone is delayed 600 ms | `telemetryLagP95` = `SOURCE_UNAVAILABLE`; the other two `AVAILABLE`; endpoint returns within 500 ms + 100 ms of overhead; the late answer, when it arrives, changes nothing (no state leaks into the next request) | WireMock; a second request right after must not reuse the late answer |
| C-117-03 | 20 concurrent panel requests from different roles at the same instant | Each response has the scope of its own caller (no thread-local or cache leak between a client manager and a fleet manager); every response's queries share one `time` and one range | Barrier, 20 threads, 50 runs; assert per response on the recorded stub requests, correlated by a request header or by thread |
| C-117-04 | One request straddling a clock tick: the injected clock advances 1 s between the first and the last query | All seven queries carry the same `time` = `to` and the same `[Rs]` (key entities: "every query of one request uses the same from/to") | Clock that advances on every read |
| C-117-05 | **No double counting** under concurrent traffic: 3 threads send requests as a client manager of A, an employee of B and a fleet manager (`none`) | `workwheels_api_requests_seconds_count` summed over `organization` equals the number of `/api/v1/**` requests sent except `/api/v1/status` (and including 401/403 answered by security); each request increments exactly one `organization` value. Under XD-18 rejected: no `organization` label; the plain count equals the requests | Real scrape after N = 300 requests; exact equality |
| C-117-06 | **Vehicle reallocated A → B mid-window** while telemetry flows (`VehicleRef.organizationId` read per message) | Lag samples applied before the reallocation commit are labelled A, those after are labelled B; the total equals applied messages; none labelled with both | Deterministic: apply 10 messages, commit the reallocation, apply 10 more; scrape. Racing variant: a reallocation thread and an ingestion thread ×50; invariant: count(A) + count(B) = applied messages |
| C-117-07 | **Lag measured after the commit**: the clock is read right after `upsertIfNewer` returns `APPLIED` | A test double records the call order: `upsertIfNewer` → `clock.instant()` → `timer.record`. With `observed_at` = 10:00:00.000 and the post-upsert clock 10:00:01.200, one sample of 1.2 s. With a reader thread polling the latest state, the reader never sees a state whose recorded lag sample was taken before the state became visible | Unit test with a fixed `Clock` and a recording spy; integration test with an MQTT Testcontainers broker |
| C-117-08 | `DUPLICATE`, `STALE`, `FUTURE`, `UNKNOWN_VEHICLE` messages interleaved with `APPLIED` | `telemetry_lag_seconds_count` grows only by the number of `APPLIED` messages; a negative duration (−1 ms) increments `telemetry_lag_invalid_total` only | MQTT Testcontainers, scripted sequence |
| C-117-09 | Backend restart inside the window (counter reset) | promtool series with a reset: expected count uses `increase()` semantics, computed by hand | promtool |
| C-117-10 | `platformHealth` while the health indicator is slow | An indicator that blocks beyond the request budget yields `UNKNOWN`; the metrics still return; endpoint time bounded | Indicator stub with a latch |

## Tenant-isolation cases

Fixture: Org A (client manager Rui, employee Marta, vehicle `WW-A-01`), Org B (client manager Sofia, employee Bruno, vehicle `WW-B-01`), a fleet manager, a technician, the platform admin, and the multi-role identity `FLEET_MANAGER + ADMIN`.

| Id | Case | Oracle | Status of the rule |
| --- | --- | --- | --- |
| I-117-01 | Scope is derived server-side. Rui sends no `clientId`, his own id, Org B's id, a random UUID, a non-UUID, and the same values as `organizationId` or `organization` query parameters | Own or none → served. B's id or a random UUID → `404 ORGANIZATION_NOT_FOUND`, bodies equal except `instance`, and no query sent. Non-UUID → `422`. Unknown parameter names are ignored and never change the scope | FR-010 Pending (XD-18); 404 rule Official (XD-14) |
| I-117-02 | **No client text reaches PromQL.** `clientId` = `"} or vector(1) #`, `%22%7D`, or a valid UUID followed by `"` | Rejected with 422 before any query (UUID parse). Every query string recorded by the stub contains only organization ids read from the membership (`java.util.UUID`) | Contract (metrics-source-port.md) |
| I-117-03 | Organization filter in PromQL (promtool) | Under XD-18 accepted: the Org A expressions over series of A, B and `none` return A's hand-computed values only; A + B + `none` equals the platform values (SC-005). Under XD-18 rejected: no `organization` matcher exists; platform values only | Pending XD-18 |
| I-117-04 | Membership lookup under RLS | Rui's request runs under tenant A; the lookup returns only A's membership. A client-manager row whose `organization_id` is NULL (fixture) → 403, and no query is sent. The lookup never uses `app.cross_organization` | Official (XD-16) |
| I-117-05 | Fleet manager, admin and the multi-role identity | Scope `PLATFORM`; `platformHealth` present; no `organization` matcher in their queries. Admin gets this panel and nothing else of business data (ADR 0014): the response contains no organization name, user or vehicle identifier | FR-011, FR-015 |
| I-117-06 | Label scan (AC5) after traffic from both organizations | As in the `@AC5` scenarios. The scan uses the fixture's known values, so it is exact (a regex for "anything that looks like a UUID" would also match the allowed organization ids). It also checks `exception`, `uri` and `error` tags for concrete paths or messages | AC5 official; tenant part Pending XD-18 |
| I-117-07 | The panel's own requests | The panel requests of Rui appear in Org A's figures (or in the platform figures if XD-18 is rejected), never in Org B's: the "panel's own requests" edge case | Edge case `spec.md:80` |
| I-117-08 | HTTP access matrix (bearer and browser session) | client manager, fleet manager, admin, multi-role → 200; employee, technician → `403 ACCESS_DENIED`; anonymous → `401 UNAUTHENTICATED`. Refusals send no query to the source | FR-009 |

## Frontend / E2E (Playwright, `app/e2e`)

The panel sits in `/app/client` and `/app/fleet`, placed by WW-117; WW-86 places it in `/app/admin` and owns that E2E check. The E2E stack has no Prometheus (RQ8), so the real values are always `SOURCE_UNAVAILABLE`. To render the other states, the backend JSON is replaced in the browser with `page.route`. That makes those checks UI-only and is stated as such. The axe dependency (`@axe-core/playwright`) is not in `app/e2e/package.json` today.

| Id | Check | Oracle |
| --- | --- | --- |
| E-117-01 | Rui opens the panel in the client area (real backend, no Prometheus) | Three metrics, each shown as the word "unavailable" with "metrics source not reachable"; no "0", no "0 %", no "—" that could read as zero, no green or "healthy" state. Period selector with four presets, "1 hour" selected. Scope text: "Your organization", or "Whole platform" if XD-18 is rejected |
| E-117-02 | Stubbed states (`page.route`) | `INSUFFICIENT_COVERAGE` with coverage 0.89 → "data collected for only 89 % of the period"; `INSUFFICIENT_SAMPLES` with 42 → "too few samples: 42 (minimum 100)"; `AVAILABLE` errorRate 0.0014 → "0.14 %"; available 0 → "0 %"; counts marked approximate. Help text says only 5xx seen by the backend are counted |
| E-117-03 | Fleet manager in `/app/fleet` | "Whole platform"; the panel is present |
| E-117-04 | Employee and technician | No panel link in their navigation; the direct URL of the client or fleet area shows "Access denied"; no request to the metrics endpoint is made |
| E-117-05 | Period change | Choosing "24 hours" makes exactly one request with `period=PT24H`; the shown window updates; focus stays on the selector |
| E-117-06 | Keyboard (PR #108) | Focus moves to the section heading after navigation; the period selector works with arrow keys and Enter; Tab-out closes the section menu |
| E-117-07 | axe (WCAG 2.2 AA) | 0 violations for each of the four metric states, and with the section menu open. Status is never conveyed by colour alone |
| E-117-08 | Widths 320, 330, 360, 520 px | No horizontal scroll; the three metrics and the "unavailable" reasons wrap without clipping; the selector stays reachable |
| E-117-09 | Multi-role `FLEET_MANAGER + ADMIN` at desktop and 360 px | The panel appears in the fleet area (and in the admin area through WW-86) with "Whole platform" |
