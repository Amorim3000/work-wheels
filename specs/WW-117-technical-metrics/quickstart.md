> Status: Draft — review consolidated 2026-12-07; not approved. Pending: XD-18.

# Quickstart: how a reviewer verifies WW-117 later

Nothing here modifies data or configuration, except the synthetic load in step 2, which needs a human's authorisation on the target environment. Run it after implementation, on the PR head and on a deployed environment with the monitoring overlay. No result is claimed here.

## 1. Checks on the PR head

`make test`, `make integration`, `make frontend-build`, `make e2e`, and the promtool target (see [test-strategy.md](test-strategy.md)). Record exact results in the handoff ([qa/handoff-contract.md](../../qa/handoff-contract.md)).

## 2. AC3 end to end: load → series → PromQL → API → panel

Goal: compare the five layers for exactly the same period and organization.

1. With authorisation, generate a small synthetic load as a client manager of one synthetic organization (for example 150 API requests, a few causing 5xx through a known test route if one exists, and simulator telemetry for that organization's vehicles). Note the start and end time and the organization UUID.
2. Wait at least one scrape interval (15 s). Choose the preset that contains the load (for example `PT15M`) and call the API at a recorded instant; note `from`, `to`, `scope.organizationId`, values, counts and coverage.
3. Read the exported series from inside the environment: `curl -s http://backend:8081/actuator/prometheus | grep -E 'workwheels_api_requests|telemetry_lag'`.
4. Run every expression of [contracts/metrics-source-port.md](contracts/metrics-source-port.md) with the same `T = to`, `R = to − from` and organization UUID, from a container on the environment's Compose network:

```bash
# read-only Prometheus HTTP API
curl -sG http://prometheus:9090/api/v1/query --data-urlencode "time=$T" \
  --data-urlencode 'query=histogram_quantile(0.95, sum by (le) (increase(workwheels_api_requests_seconds_bucket{job="backend",organization="'"$ORG"'"}['"$R"'s])))'
```

5. Expected: API values equal the query results (seconds → ms; ratio shown as a percentage in the panel), counts equal `floor` of the count expressions, and the panel shows the same numbers as the API. Repeat without the organization filter as a fleet manager for the platform figures; the organization's count must be at most the platform count.

## 3. AC2 on a deployed environment

Read-only variant: open the panel for a period before the release that added the meters and check the values read `INSUFFICIENT_COVERAGE`. Stopping Prometheus to test "source down" changes the environment; it belongs to the automated tests or to a staging check a human authorises first.

## 4. AC5 label scan

```bash
# read-only: every label name and value exported by the backend
curl -s http://backend:8081/actuator/prometheus | grep -v '^#' | grep -o '{[^}]*}' | tr ',' '\n' | sort -u
```

Expected: route templates, methods, statuses, outcomes, exception class names, `result`, `le`, `server_error`, the common tags, and — only if XD-18 is approved — `organization` with UUIDs or `none` on the two allowed meters. No name, department, user, e-mail, token, vehicle or booking value.

## 5. AC4 and isolation

Call `GET /api/v1/reporting/technical-metrics` with each demo role: client manager → own organization; fleet manager and admin → platform; employee and technician → 403. As client manager, add `organizationId` of another organization → 404, the same body as for a random UUID.

## 6. Cardinality

Record `prometheus_tsdb_head_series` and the TSDB size before and after the release (research R13).
