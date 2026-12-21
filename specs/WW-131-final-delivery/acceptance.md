# WW-131 acceptance design

This is proposed input for review, not an independently approved oracle or an execution record. Verify expectations against the referenced product rules and CI contracts. Use synthetic fixtures with known outcomes and at least one failing control for each critical safeguard.

## Behaviour and failure controls

| ID | Given | When | Then |
| --- | --- | --- | --- |
| AC01 | Trusted main push, approved E2E skip and green aggregate | Evaluate delivery with staging off | Hosted verification starts. A green run with required E2E also qualifies. No self-hosted job is scheduled. |
| AC02 | Fork, PR, tag, dispatch, wrong repository/ref, cancelled workflow, failed/skipped gate or unexplained E2E skip | Evaluate eligibility | No publish or deployment. A missing, malformed, mismatched or stale passport fails before registry write. Exercise a partial rerun. |
| AC03 | Three images for one validated SHA | Verify tags, digests, SBOM, Trivy and manifest | Each service built once. Missing scan, wrong repository, digest mismatch, incomplete image set or failed scan prevents deployment. Disabled staging reports NOT_RUN and preserves artifacts. |
| AC04 | VM absent, stage disabled or demo unconfigured | Inspect job graph and dry-run config | No live runner job or secret access. Enabled deployment requires protected trust boundary, complete labels, host readiness and valid URL. A PR cannot request a trusted deployment through any supported entry point. |
| AC05 | Empty host, second environment or misconfigured host | Render and preflight with dummy files | First boot works in isolation. Shared port, volume, project, secret or broker identity, placeholder key, wrong file mode, invalid TLS origin or missing required service fails before mutation. |
| AC06 | Existing data and prior qualified candidate | Force DB inspection error, bad dump, lock conflict, pull failure or bad smoke | Preflight/backup errors prevent update. A failed release stays failed. Restore only a known compatible qualified version. Missing target, unknown or advanced schema requires human recovery. |
| AC07 | Seeded deployment | Repeat safe initialisation and inspect data | No duplicate users, hubs or vehicles. Separate operator/client scopes, synthetic roles and permissions, latest telemetry, usable battery and deterministic test vehicle. No live Stripe key or real mail. |
| AC08 | Deployed candidate with verified SHA | Open public origin in a clean browser | Status, HTML application, OIDC discovery and documented API routes are genuine. Synthetic employee searches, books, starts and returns at a hub. Confirm the deposit outcome. Exercise history and overtime only on integrated revisions. Record a denial for an unrelated tenant. |
| AC09 | Approved workload and target identity | Run the SLO checks below | Record actual samples, p95, counts, business refusals, technical errors and exit code. Missing endpoint, wrong seed, no samples, failed prerequisite or unavailable origin cannot become PASS. |
| AC10 | Baseline, brief spike, sustained violation, empty series and recovery | Run promtool and dashboard checks | Existing four alerts remain valid. New alerts fire only for sustained, sampled violations. Missing data is visible. Verify alert resolution and bounded labels. A live alert requires separate evidence. |
| AC11 | Human-triggered demo promotion | Supply wrong ref, old run, changed manifest, absent checks, wrong deployed SHA or stale qualification | Promotion is refused. A valid promotion uses precisely the qualified digest set and fresh demo smoke. A failed candidate never becomes the recovery target. |
| AC12 | Mixed run results including a failed control | Build the evidence index twice | Deterministic output for the same input. Correct revision and scope, valid non-sensitive links, no duplicated Cucumber totals, no invented dates, coverage or sign-off. |
| AC13 | Empty, partial, complete or conflicting label catalogue | Plan, then simulate applying twice with a fake client | Default writes nothing. Add only missing names on explicit human application. Preserve existing labels and all issue/PR assignments. Drift is reported. |
| AC14 | No VM access and no confirmed public URL | Follow the handoff from a clean checkout | Local tests and readiness checks have commands and observations. A human can provision, verify, enable, recover and disable later. No untested environment is advertised as live. |

## SLO matrix

Preserve the Product Specification §4.2 thresholds. Collect generator version, exact SHA/digests, dataset and counts, environment, client location, warm-up, duration, request mix, sample counts, raw sanitised summary and verdict. Never substitute a workstation run for the agreed reference environment.

| SLO | Check | Independent evidence and controls |
| --- | --- | --- |
| 1 | POST /api/v1/bookings, p95 < 500 ms and technical error rate < 1%, 50 VUs for 5 min, mixed organisations | Reuse k6-booking-flow.js. Check the booking-specific denominator, genuine 201 creations and valid responses. Separate expected 409/422 business refusals with a recognised reason. Count unexpected errors and invalid success bodies. A run with zero creations cannot prove the booking flow. |
| 2 | Search p95 < 300 ms, 50 VUs, 60 vehicles and 10,000 historical bookings, three organisations, six departments, four hubs | WW-29 uses GET /api/v1/availability. The product table still names /vehicles. Flag the route discrepancy for the PO. Preserve latency and dataset. Report normal and empty searches separately. Never test the inventory endpoint as a substitute. |
| 3 | p95 from observed_at to latest-state update < 5 s, 100 simulated vehicles at 10 messages/s for 5 min | Confirm clock sync, ingestion, ordering and sustained volume. Verify the semantics of telemetry_lag_seconds against persisted updates and publish counts. A missing series or reception alone cannot establish the SLO. |
| 4 | 200 concurrent contenders for the last vehicle and last department slot, zero overlaps and quota overruns | Reuse BookingConcurrencyIT. Check committed state and at least one valid winner for an eligible scenario. Report any missing k6 contention evidence separately. |
| 5 | Dashboard and KPI p95 < 800 ms, 25 users | Reuse k6-dashboards.js and server_p95.py. Check personal and client KPI coverage individually. Fleet and ticket timings alone do not prove the personal dashboard SLO. |
| 6 | At least 99% successful /actuator/health probes during 30 min | Measure the correct protected health endpoint using an authorised probe. Count missed intervals and distinguish a short observation from the required window. Do not expose management endpoints publicly. |
| 7 | Zero duplicate ledger entries after 100 forced retries/timeouts | Reuse PaymentDuplicationIT and the controlled Stripe HTTP substitute. Confirm fault and retry counts, final ledger invariants and test mode. Record pending overtime coverage separately. No fault injection into demo. |
| 8 | At most three screens from opening the application to a confirmed booking | Reuse availability-journey.spec.ts and count screens through actual confirmation. Separate isolated CI evidence from the deployed journey. |

## Observability and demonstration

- Preserve BackendDown, HealthProbeFailing, TelemetryBrokerDisconnected and TelemetryRejectedHigh. Add BookingLatencyHigh, TelemetryLagHigh and ApiErrorRateHigh against measured series. Tie the latter to booking technical failures for SLO1. Keep the general API error panel separate. Use five-minute windows, explicit minimum samples, documented threshold boundaries and recovery tests. Do not infer request correctness solely from HTTP status.
- Check provisioning, query names, route labels, histogram buckets and units. Include HTTP p50/p95/p99, throughput, errors, MQTT, telemetry lag, JVM, pool saturation, readiness, release SHA and environment. Use low-cardinality labels. Never put personal or tenant identifiers into dashboards or alerts.
- On staging only, after human authorisation, demonstrate broker disconnect, alert receipt, logs, reconnect and resolution. Rehearse restore on disposable data. Keep fault drills separate from the SLO measurement window.
- Attach the exact run for each claim. Document decisions on AI findings, test-first history and stress tests as references for QA review. Keep human decisions and team-owned documents unchanged.
