# Handoff: WW-117 — Technical metrics

Author handoff following [qa/handoff-contract.md](../../qa/handoff-contract.md). Facts only. The independent human review and QA verification are **pending**; nothing here is an approval.

## Process deviation (recorded, not resolved)

The spec, plan and tasks are **not approved** (QA Manual §2.3). On 2026-12-12 the person responsible for the implementation authorized the agent to implement WW-117 on this branch before that approval. PR #113 carries spec, plan, code, tests and evidence together and stays a draft. That authorization is not an independent approval and does not waive the QA Manual, which was not edited.

## 1. Input and scope

- **Jira key / branch / PR:** WW-117 / `WW-117-technical-metrics` / #113 (draft). Head SHA: see the PR.
- **Stack:** `main ← WW-116 (#84) ← WW-26 (#107) ← WW-117 (#113)`. WW-26's `reporting` module is reused through a merge commit; nothing was copied, and #113's base is WW-26's branch.
- **Implemented:** `GET /api/v1/reporting/technical-metrics` (p95 latency, 5xx rate, telemetry lag, sample counts, coverage, four unavailable states, four periods, platform health for fleet managers and admins); own Prometheus adapter with one 500 ms deadline; meters and SLO buckets; panel in the fleet and client areas; shared freshness rule `telemetry.api.FreshnessPolicy`; promtool tests; the Prometheus address in the monitoring overlay; SLO5 workload `app/load/k6-dashboards.js`.
- **Left out:**
  - Organization figures (XD-18 pending). Request attribution exists behind `work-wheels.reporting.organization-metrics` (off); a client manager gets `SCOPE_NOT_COLLECTED`, never platform figures. Telemetry lag attribution is not built (T003).
  - The administration-area placement (WW-86): prepared on `WW-117-admin-health-integration`.
  - T017, T034 (cardinality on a deployed stack) and the deployed AC3 comparison.
- **Contract deviations** (noted in `contracts/`): one `read` method on the port; status `SCOPE_NOT_COLLECTED`; `HttpClient` instead of `RestClient`; "too few samples: N" without the minimum.

## 2. Verification

| Command (at `2dad227` or later) | Result |
|---|---|
| `make verify` (with `MAVEN_ARGS=-Dmaven.repo.local=…`, root-owned folders in `~/.m2`) | **PASS**: 454 backend unit, 243 integration and Cucumber, 0 failures, 0 skipped; 72 frontend; promtool |
| `make e2e BASE_PROJECT=ww117 PORT_OFFSET=60` (at `3dbb1a1` plus the panel, before the review fixes) | **PASS**: 81/81 |

The integration branch (below) includes the final code and its own end-to-end run.

### Follow-up of 2026-12-12 (monitoring)

- **Overlay:** `compose.monitoring.yml` now opens the management port itself, unpublished. `app/scripts/monitoring-overlay.test.sh` (part of `make monitoring-test`) fails on the previous file. With a real Prometheus on development compose + monitoring only: target `backend:8081` up, `/actuator/prometheus` on the public port answers 401, Prometheus publishes no port.
- **Coverage** used to add up all instances. **Adapter** used to take the first sample of any answer; it now needs a vector of at most one. Both with regression tests.
- **Cardinality** (local stack, 100 synthetic vehicles, 3 organizations, simulator on, `k6-dashboards.js` 25 VUs for 2 min plus requests by five roles): 364 samples per scrape with organization figures off. With the label switched on in that throwaway stack only, each organization (and `none`) adds 28 series; the label stays **off** in the project until XD-18.
- **SLO5 is not demonstrated.** Dashboard p95 was about 10 ms on a laptop with an almost empty ticket table. WW-164 stays open for a reference environment.

Negative controls, each in a throwaway checkout of `d1d2a25` (`TechnicalMetrics*IT` plus the reporting unit tests); every mutation made tests fail:

| Protection removed | Failing tests |
|---|---|
| Role rule on the route and in reporting access | 3 in `TechnicalMetricsApiIT` |
| A client manager's scope (treated as platform) | 3 in `TechnicalMetricsApiIT`, 2 errors in `TechnicalMetricsOrganizationScopeIT` |
| Organization selector in the queries | 1 in `TechnicalMetricsOrganizationScopeIT` |
| Global figures kept from a client manager (service) | 2 in `TechnicalMetricsServiceTest` |
| No forbidden identifier in labels (`user` tag added) | 1 in `TechnicalMetricsApiIT` |

## 3. Reviews

Two read-only subagents and one Codex review (`codex review --base origin/WW-26-operator-fleet-dashboard`, no actionable findings; it ran after the first two fixes).

| Finding | Source | Outcome |
|---|---|---|
| The `server_error="true"` series was born with the first 500, which `increase()` never counts: errors after a start could show as 0 % | both subagents | fixed, failing test first |
| Telemetry lag was timed before the commit, so rolled-back writes were counted | metrics review | fixed (recorded after commit) |
| No test that a returned 500 or an escaping exception counts as a server error | metrics review | test added |
| The deadline test delayed a single query | metrics review | test with every query hanging added |

## 4. Risks and known limits

- An organization's error series is created with its first request, so its first scrape interval is a gap (only relevant once organization figures are on).
- Both error series reset with the process; `increase()` handles the reset, but errors in the last unscraped interval before a crash are lost.
- The first health computation after a start can exceed the deadline and read `UNKNOWN`.
- **One backend instance is supported.** Prometheus scrapes `backend:8081` by name, so replicas would be sampled at random. Coverage is computed per instance and the worst one counts (never added up); an instance with no sample at all in the period is still invisible.

**Open decisions:** §2.3 approval (a reviewer other than the author); XD-18 with its ADR 0008 amendment and AC5/AC6 (team, PO); whether fleet managers may pick an organization (PO); the `fleet.api` contract of T003.

## 5. AI assistance

Claude Code (Opus 5.5 and Sonnet 5.5) wrote the code, tests and documents under the implementation owner's direction. Reviews as in section 3. No human review has happened.

## Sign-off

- **Author handoff:** 2026-12-12.
- **Independent review / QA verification:** pending.
