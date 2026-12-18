> Status: Draft / Pending independent approval. Vocabulary: designed, implemented, executed, approved, imported-to-Xray. This strategy remains the target; the executed portions and outstanding checks are recorded in [handoff.md](handoff.md). QA approval and Xray import have not occurred.

# Test strategy: WW-29

## Levels and tools

| Level | What | Tools |
|---|---|---|
| Unit (pure domain) | interval overlap with turnaround, battery rule 19/20 and freshness 50/51 s, ranking and tie-break, alternatives probes (clock injected) | JUnit, jqwik (properties: the result never lists a vehicle with an overlapping booking; order is total and deterministic) |
| Integration (real PostgreSQL) | overlap, previous-booking and quota reads on the `booking` table; row-level security; two organizations with a non-BYPASSRLS user; index usage | Testcontainers `postgres:18-alpine` |
| API acceptance | AC1 to AC6, Problem Details, validation order, headers | Cucumber design tags `@REQ_WW-29`, `@AC1`..`@AC6`, `@RULE_BR22`, `@TEST_TBD-new-split-of-WW-44-<part>` (placeholder; QA creates the real keys); provisional PO decisions AD-29-03 and AD-29-04 remain tagged `@pending_po` until human validation. Executable controller validation and security cases are listed in [handoff.md](handoff.md). |
| Combination | filter conditions: type match, active, state, relocating, overlap, buffer, quota, start now or future, battery fresh or stale | PICT (pairwise, then order 3 for battery × start × state; feasible tuple coverage measured as covered/total, model, cases, seed and results kept) |
| Agreement (shared with WW-30) | without concurrent changes, compare search+quota with `CreateBooking`; the shared `Availability.assign` implementation provides eligibility and ranking | WW-29 PICT/jqwik vectors plus shared integration assertions; no duplicated rule |
| Contract | OpenAPI shapes; inventory route unchanged | OpenAPI test, existing vehicle tests |
| UI | form, errors, empty state, alternatives, not-a-reservation text, axe | Playwright with axe (`app/e2e`), unit tests for formatting |
| Performance | SLO2 | k6, `EXPLAIN (ANALYZE, BUFFERS)` |

## Oracle ownership

Business oracles (boundary values, reasons, ordering) come from the Specification and the examples in [spec.md](spec.md), not from the code under test. Independent test design writes the scenario matrix; the QA owner approves the oracles of the critical stories first (QA Manual §2.3). The author of the implementation must not choose the expected values.

**Who writes which tests.** The pure rules, reads and `Availability` are implemented once in WW-30; WW-29 supplies independent oracles, generated PICT vectors and API agreement checks. The route, validation, page, inventory characterization and SLO2 load step are WW-29's. Remaining human approvals are the role gate, official product SLO wording and QA acceptance of the inventory characterization/Xray split.

## Risks to cover

- Concurrency: a search during a committing booking never blocks, never errors; a booking race is WW-30's. A property test runs searches while another transaction books and asserts only that every response is valid for **some** committed state.
- Isolation: two organizations with the same hub names (vehicle identifiers are unique across organizations); unknown id versus other-organization id bodies equal.
- Restart: none; the search is stateless.
- Time: injected `Clock`; instants across a daylight-saving change are plain instants; exact `now + 30 days`.
- Telemetry: reading exactly at the limit, `receivedAt` newer than `observedAt`, never reported.

## Performance test plan (SLO2) — WW-84 measurement pending

- **Target** (Table 4.2): p95 of the availability search below 300 ms, 50 concurrent users, 60 vehicles, 10,000 bookings, error rate below 1 percent. Measured on `GET /api/v1/availability` once the route is approved (RQ-01), from `http.server.requests{uri}`.
- **Dataset**: the WW-84 benchmark dataset (3 organizations, 6 departments, 4 hubs, 60 vehicles, 10,000 bookings) with the additions in [data-model.md](data-model.md): future bookings in the horizon, a department at quota for some periods, live telemetry (simulator or refresh step) with a small unknown share, one EMPLOYEE token per organization.
- **Workload** (proposal): constant 50 virtual users, warm-up then 5 minutes (as SLO1), mixed organizations, hubs from `GET /api/v1/hubs`, starts spread between now and 29 days, one search per second per user; most searches succeed, a measured share (target about 20 percent) returns empty so the alternatives path is inside the p95; a second scenario forces every search empty (worst case) and is reported separately. `now` searches are a minority (they add the battery rule).
- **Script changes** (QA, RQ-13): route, parameter names (`hubId`, `durationMinutes`), type value `ELECTRIC_BIKE`, read `.vehicles` from an object response, keep the guards (abort on fewer than 3 tokens, `count>0`, probe must be 200 **and** contain the expected shape), tags `name:search`.
- **Evidence** (Specification measurement guidance): build SHA, environment, seed counts and tenant distribution, tool version, workload, duration, request counts, warm-up, error-rate denominator separating expected refusal (404, 422) from technical failure (5xx), raw k6 summary and exit status, histogram of `uri=/api/v1/availability`.
- **Query plan checks**: `EXPLAIN (ANALYZE, BUFFERS)` of the overlap, previous-booking and quota reads on the full dataset, with a future booking in range and with all-past history. Pass when the plans use `booking_no_overlap`, `booking_quota` and `booking_vehicle_previous` and no sequential scan of `booking` remains for these reads. Engineering budget (proposal, not an SLO): database time under about a third of the 300 ms.
- **Indexes the design relies on** (WW-30's list): `booking_no_overlap` (GiST on `vehicle_id`, `tstzrange(start_at, blocked_until,'[)')`, partial on status), `booking_quota` (GiST on `department_id`, `tstzrange(start_at, quota_end,'[)')`, partial), `booking_vehicle_previous` (btree `vehicle_id`, `blocked_until DESC`, partial), `ix_vehicle_current_hub`, `ix_vehicle_organization`, hub primary key.
- **Implemented**: `app/load/lib/availability.js` checks that a 200 answers the request and does not contradict itself. `k6-booking-flow.js` uses it; until 2026-12-16 it counted any 200, 404 or 422 as a success without reading the body. `k6-availability.js` runs the mix above and compares each answer with the one computed from the dataset.
- **Rehearsed, not measured**: [test-design/performance](test-design/performance/README.md) is a run on a developer machine with a synthetic dataset of the official size. WW-84 owns the dataset, the environment and the SLO2 result.

## `@wip`, RED and mutation goal

`@wip` is only for scenarios of stories not yet built (reported skipped, never passed). RED is a separate commit on the PR branch and the PR head must be green; no mandatory scenario stays `@wip` or `@Disabled` at acceptance (QA Manual §5.1). PIT on the availability rules: goal at least 80% for critical Java modules (team objective, QA Manual §3.3, not a Sonar threshold), every survivor classified, thresholds never changed to pass.

## Planned for later sessions

External work is the QA split/import of WW-44 and human approval of its corrected oracles, product-owner/source-document synchronization, the WW-84 SLO2 run and query-plan evidence, and human acceptance. PICT generation and vector execution, jqwik properties, unit tests and the WW-29 API integration suite are executed locally; Playwright and final full verification are tracked in `handoff.md`.
