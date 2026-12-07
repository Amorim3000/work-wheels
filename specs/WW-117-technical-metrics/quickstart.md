> Status: Draft for review, not approved. Prepared 2026-12-07.

# Quickstart: how a reviewer verifies WW-117 later

Nothing here modifies data or configuration. Run it after implementation, on the PR head and on a deployed environment that runs the monitoring overlay.

## 1. Checks on the PR head

`make test`, `make integration`, `make frontend-build`, `make e2e` (see [test-strategy.md](test-strategy.md) for what each one proves). Record exact results in the handoff ([qa/handoff-contract.md](../../qa/handoff-contract.md)).

## 2. AC3 on a deployed environment: panel values equal the PromQL

1. Sign in as a client manager and open `/app/client`. Choose a period, for example the last hour. Note the three values, sample counts and the `from`/`to` shown.
2. Ask Prometheus the same queries for the same period from inside the environment (Prometheus is not published). With `R` = `to − from` in seconds and `T` = `to` as epoch seconds:

```bash
# read-only Prometheus HTTP API; run from a container on the environment's Compose network
curl -sG http://prometheus:9090/api/v1/query --data-urlencode "time=$T" \
  --data-urlencode 'query=histogram_quantile(0.95, sum by (le) (increase(http_server_requests_seconds_bucket{job="backend",uri=~"/api/v1/.+",uri!="/api/v1/status"}['"$R"'s])))'
```

   Repeat with each expression in [contracts/metrics-source-port.md](contracts/metrics-source-port.md), exactly as written there (including `or vector(0)` in the error-rate numerator, otherwise a period without failures returns an empty result) (the route and failure filters as finally approved under RQ3/RQ4).
3. Expected: each panel value equals the query result (latency and lag converted from s to ms), and each sample count equals the count expression rounded down.

## 3. AC2 on a deployed environment

Read-only variant: open the panel for a period before the backend's first scrape (no samples) and check every value reads "unavailable". Stopping Prometheus to test "source down" changes the environment, so it belongs to the automated tests, or to a staging check that a human authorises first.

## 4. AC5

```bash
# read-only: list every label name and value exported by the backend
curl -s http://backend:8081/actuator/prometheus | grep -v '^#' | grep -o '{[^}]*}' | tr ',' '\n' | sort -u
```

Expected: only route templates, methods, statuses, outcomes, exception class names, `result`, `le` and the common tags (`application`, `environment`, `release`). No organization, department, user, e-mail or vehicle value.

## 5. AC4

Open the panel URL or call `GET /api/v1/reporting/technical-metrics` with each demo role: client manager, fleet manager, admin see it; employee gets 403. Technician: as decided in RQ7.
