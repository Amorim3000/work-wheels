> Status: Draft / Pending independent approval. The performance design is not an execution result. The WW-29 k6 search step exists locally; no SLO2 workload or query-plan measurement has been run. Independent test designer, 2026-12-13.

# SLO2 performance test design (design only)

**Requirement (official, Product Specification Table 4.2 / ADR 0017)**: p95 latency of the search (named there as `GET /api/v1/vehicles` with hub, type, start, duration) below 300 ms with 50 concurrent users, 60 vehicles, 10 000 bookings; measured with k6 thresholds. SLO3 sets how to measure: record build SHA, environment, seed counts, tenant distribution, tool version, workload, duration, request counts, raw outputs and threshold results; report warm-up and the error-rate denominator; distinguish expected refusal from technical failure.

**Route decision (README F-01)**: the PO approved `GET /api/v1/availability` for SLO2 in PR #122 (RQ-01); `GET /api/v1/vehicles` retains inventory semantics. The load script measures the availability route. The Product Specification source still needs its owner to synchronize the route text.

## Dataset (to be built by WW-84, deterministic, synthetic)
- 60 vehicles over 4 hubs (15 per hub), at least 2 types, 3 organizations and 6 departments (matching Product Spec Table 4.2 population) so tenant filtering and department quotas are exercised; a documented split of the 10 000 bookings per organization.
- 10 000 bookings: mostly STARTED/CANCELLED/RELEASED in the past (there is no COMPLETED status) (the realistic majority, ~80 percent), ~20 percent CONFIRMED/STARTED across the next 30 days with intervals that never violate V1; fixed random seed recorded; dataset hash recorded.
- 50 employees (one per virtual user), spread over departments with ample and with tight quota (to exercise the quota read), 10 percent searching a different known catalogue type.
- Telemetry: fresh for ~70 percent, stale for ~20 percent, never reported for ~10 percent.
- Distribution of the "past" bookings is the stress for the query: the dataset must contain vehicles with thousands of rows each (e.g. 3 vehicles with 1 000 historic bookings) to catch a query that scans history.

## Workload
- 50 constant virtual users, 5 min measured after a 60 s warm-up (excluded from the threshold, included in the raw output); think time 1-3 s. Search mix (documented, seeded): 60 percent future start with a result, 15 percent `start=now`, 10 percent empty result (alternatives computed), 5 percent quota-blocked, 5 percent 422, 5 percent 404 (other tenant hub).
- Reading of the empty case matters most: alternatives run extra reads, so the empty case must be inside the budget (report it separately and combined).
- Separate arrival-rate run (open model, 25 req/s) to check queueing is not hiding behind closed-loop think time.
- Background: a booking writer at ~2 bookings/s and a telemetry writer at 1 reading/s per vehicle to reflect real conditions; second run without background load for the baseline.

## Thresholds and error accounting
- `http_req_duration{name:search}` p(95) < 300 ms (official). Also record p50, p99, max (reported, not gated).
- Error rate: only 5xx and transport failures count (contract). 200-empty, 404 and 422 are expected refusals and excluded. Gate: error rate < 1 percent (the same limit SLO1 states; SLO2 does not state one, so it is a proposal for QA to confirm).
- Zero 5xx is required for the correctness check below.
- Result must not be reported as met unless the route, dataset hash, SHA and environment are recorded.

## Plan evidence (alongside the run, not instead)
- `EXPLAIN (ANALYZE, BUFFERS)` of the overlap read, the quota read and the previous-booking read on the 10 000-row dataset (Jira: "check the query plan with the 10 000-booking dataset"): each uses an index and the rows read are proportional to the overlapping bookings, not to history. Record the plans and the number of statements per request.
- Query count per request is asserted (no N+1 per vehicle for the telemetry read at 15 vehicles per hub): at most a documented constant number of statements.
- Hot vs cold cache: report both.

## Correctness under load (otherwise a fast wrong answer passes)
- Each virtual user checks the response against an independent expected set computed from the dataset by the seeded generator (`app/load/local/rehearse.py`), for at least 5 percent of calls.
- After the run: V1 and V2 hold on committed data; no booking row was created or changed by a search (V3: dataset hash before/after, ignoring the background writer's own rows).

## Environment
Same container image and resources as the CI/staging profile; PostgreSQL on its own container; fixed CPU/memory limits documented; clock sources consistent (SLO3). The k6 script and the dataset are versioned by WW-84; this document does not change them. The script change (route, params, shape) is RQ-13 and needs QA and Francisco.

## Status
design: yes; WW-29 k6 search step: implemented; performance workload: not executed; approved: no; imported-to-Xray: no. Xray Test: TBD-new-split-of-WW-44-PERF.
