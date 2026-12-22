# Work Wheels — Final Delivery Evidence Index (`WW-131`)

**Snapshot date:** 2026-12-21, updated 2026-12-22 · **Latest deployed `main` SHA:** [`9051902e`](https://github.com/Amorim3000/work-wheels/commit/9051902efaa6f51d93ff7d9fa837295d6ca493d6) · **CI/CD Run:** [`51032151374`](https://github.com/Amorim3000/work-wheels/actions/runs/51032151374)
**Live staging origin (UA network/VPN):** `https://deti-tqs-05.ua.pt` (`192.168.160.29`, Caddy `tls internal`) · **Docs:** [`https://amorim3000.github.io/work-wheels/`](https://amorim3000.github.io/work-wheels/)
**Related documents:** [34-practice compliance matrix](compliance-matrix.md) · [Sanitized SLO JSON](slo-evidence-2026-12-21.json) · [SLO1/SLO2 load runs of 22 Dec](load-slo1-slo2-2026-12-22.json) · [3-minute DevOps demo script](demo-script.md) · [Delivery & rollback runbook](../../../doc/content/development/delivery-rollback.md) · [Product Specification v3 PDF](../../TQS26-Product-Specification-v3.pdf) · [QA Manual v3 PDF](../../TQS26-Quality-Manual-v3.pdf)

> **Evidence integrity rule:** Every row distinguishes **live deployed (`deti-tqs-05.ua.pt`)**, **CI hosted (`ubuntu-latest`)**, **local isolated rehearsal**, **fixture/simulation**, and **NOT_RUN / pending UA-VPN**. Results collected on `4e584af0` and `5bf839a3` are explicitly attributed to their exact SHA rather than attributed retroactively to `60a0139d`. The same holds for `9051902e`, deployed on 22 Dec: only the SLO1/SLO2 load runs in section 4 were measured on it, and every other figure keeps the SHA it was collected on. No `demo` deployment is claimed (single-VM `3.7 GiB` RAM trade-off per PO decision).

## 1. Continuous Delivery (`D3`, `D4`, `D5`), Quality Passport & Deployed Release

Five consecutive automatic CD runs succeeded on `main` via self-hosted runner `deti-vm-staging` (`[self-hosted, linux, deti-vm, staging]`):

| Run ID | `main` SHA | Triggered by | Result | Notes |
| --- | --- | --- | --- | --- |
| [`50856652251`](https://github.com/Amorim3000/work-wheels/actions/runs/50856652251) | `4e584af0` | PR #182 (`WW-131`) | PASS (deploy `17:58:43Z`) | First live automated CD deploy to `https://deti-tqs-05.ua.pt`. |
| [`50867827852`](https://github.com/Amorim3000/work-wheels/actions/runs/50867827852) | `6f72b87f` | PR #195 (`WW-295`) | PASS (deploy `18:51:45Z`) | Second consecutive automatic CD deploy. |
| [`50874626125`](https://github.com/Amorim3000/work-wheels/actions/runs/50874626125) | `5bf839a3` | PR #196 (`X-Forwarded-Proto`) | PASS (deploy `19:22:34Z`) | Fixed HTTPS OIDC issuer & Bearer auth; strict `smoke.sh` passed. |
| [`50883800966`](https://github.com/Amorim3000/work-wheels/actions/runs/50883800966) | `1cf6dab8` | PR #198 (`WW-125` v3 PDFs) | PASS | Docs run [`50883800929`](https://github.com/Amorim3000/work-wheels/actions/runs/50883800929) also green. |
| [`50886810905`](https://github.com/Amorim3000/work-wheels/actions/runs/50886810905) | **`60a0139d`** | PR #199 (Stripe `2026-11-18.endive`) | **PASS (deploy 57 s)** | Deployed release on 21 Dec (`Flyway V30`, Trivy `PASS`, 3 SPDX SBOMs). |

**22 Dec:** PRs #200 (`295ba74d`, `WW-309`) and #193 (`1d744754`, `WW-294`) were merged at `02:15Z`. Their `main` runs ([`50952189744`](https://github.com/Amorim3000/work-wheels/actions/runs/50952189744), [`50952261291`](https://github.com/Amorim3000/work-wheels/actions/runs/50952261291)) failed `Security scan` on CRITICAL `CVE-2026-118028` (`tomcat-embed-core`), so `Delivery` was skipped and nothing was deployed. PR #203 (`9d7eec8b`, Tomcat 11.0.29) cleared the scan and run [`51028733254`](https://github.com/Amorim3000/work-wheels/actions/runs/51028733254) deployed at `10:30:37Z`; run [`51032151374`](https://github.com/Amorim3000/work-wheels/actions/runs/51032151374) then deployed PR #197 (`9051902e`, `WW-302` redesign) at `11:06:14Z`. `/api/v1/status` has reported `release: 9051902efaa6` since.

**Image digests of `60a0139d` (`release-manifest.json` from run [`50886810905`](https://github.com/Amorim3000/work-wheels/actions/runs/50886810905)):**
- `ghcr.io/amorim3000/work-wheels-backend@sha256:4be7cfe747ea4fef76d7350965aa61631220468d84302ea99d7420a96f9f82fa`
- `ghcr.io/amorim3000/work-wheels-frontend@sha256:9782035bc52082132829461a8bee8cd3b594c4b7856706a948f56b5762af8de8`
- `ghcr.io/amorim3000/work-wheels-simulator@sha256:d0b37c5e89af22155616fe22572e5d266694c95a23a12994ce838834296dc8d8`

**TLS & professor access note:** `deti-tqs-05.ua.pt` resolves to campus-private IP `192.168.160.29`, so Caddy uses `tls internal` (no public ACME endpoint). Browsers/CLI outside the VM need either the exported public Caddy root certificate (`DETI-TQS-05-Caddy`) trusted locally or a UA/DETI-issued certificate; all automated checks in this qualification trusted the public root CA explicitly (never `-k` / `ignoreHTTPSErrors`).

**`demo` environment trade-off (`D5`):** The VM has `3.7 GiB` RAM (`1.5–1.7 GiB` available with full `staging` + monitoring). Per PO decision (21 Dec), running a second full Authentik stack simultaneously was deferred to keep `staging` rock-solid for the defence. Two-user promotion isolation (`ww-stage`/`ww-demo`), `export-env-meta.sh`, `handoff.sha256`, and `build-promotion-qual.sh` remain verified offline in CI (`app/deploy/test/run.sh`).

## 2. Automated Testing, Coverage & Security (`60a0139d`, run `50886810905`)

| Suite / Control | Count / Coverage | Status | Source |
| --- | --- | --- | --- |
| Backend unit (Surefire, Docker-free guard) | **1,478** tests (123 files, 0 fail, 0 skip) | PASS (CI) | [Run 50886810905](https://github.com/Amorim3000/work-wheels/actions/runs/50886810905) |
| Backend integration (Failsafe + Testcontainers) | **3,879** tests (112 files, 0 fail, 0 skip; **5,357 total**) | PASS (CI) | [Run 50886810905](https://github.com/Amorim3000/work-wheels/actions/runs/50886810905) |
| Cucumber BDD | **603/603** scenarios (27 `.feature` files, **129** distinct `@TEST_` keys + 25 `@REQ_` story keys; 11 scenarios still `@TEST_pending` at this SHA; PR #193, merged 22 Dec, brings `main` to 148 distinct `@TEST_` keys at `9051902e`) | PASS (CI) | [Run 50886810905](https://github.com/Amorim3000/work-wheels/actions/runs/50886810905) |
| JaCoCo coverage | Line **96.0%** (`10,767/11,211`) | PASS (CI) | Quality Passport `50886810905` |
| SonarCloud Quality Gate | **PASSED** (`SonarQube quality gate` aggregate required) | PASS (CI) | [Run 50886810905](https://github.com/Amorim3000/work-wheels/actions/runs/50886810905) · [SonarCloud](https://sonarcloud.io/project/overview?id=Amorim3000_work-wheels) |
| Dependency scan (`Q3`) | Trivy FS + CycloneDX Maven SBOM; `.trivyignore.yaml` empty | PASS (CI) | [Run 50886810905](https://github.com/Amorim3000/work-wheels/actions/runs/50886810905) |
| Container image scan (`Q6`) | All 3 GHCR images scanned by digest: **0 HIGH/CRITICAL** + 3 SPDX SBOMs | PASS (CI) | [Run 50886810905](https://github.com/Amorim3000/work-wheels/actions/runs/50886810905) · [Q6 run 50842982632](https://github.com/Amorim3000/work-wheels/actions/runs/50842982632) |
| Playwright E2E (`T4`) | **37** `.spec.ts` files (+ opt-in `remote-candidate.spec.ts`); PR #196 & #199 real-stack E2E green | PASS (CI) | PR #196 (`16m04s`), PR #199 (`15m55s`) |
| Accessibility (`T8`) | **22** Playwright specs invoke `AxeBuilder` (`@axe-core/playwright`) | PASS (auto) | `app/e2e/tests/*.spec.ts` (manual WCAG pending) |
| PICT pairwise (`T7`) & jqwik | **9** `.pict` models (`BookingPictApiIT` 6/6) · **9** `@Property` classes | PASS (CI) | [Run 50886810905](https://github.com/Amorim3000/work-wheels/actions/runs/50886810905) |
| Key SLO ITs (not remote load) | `BookingConcurrencyIT` **5/5** (`75.6s`) · `PaymentDuplicationIT` **17/17** (`322.7s`) · `OvertimeDuplicationIT` **2/2** (`260.7s`) · `StripeClientTest` **9/9** (`0.3s`) | PASS (CI IT/UT) | [Run 50886810905](https://github.com/Amorim3000/work-wheels/actions/runs/50886810905) |
| Xray import (`PM5`) | Last green import 18 Dec (`WW-178`, `WW-193`, `WW-245`); PR #193 (WW-29/WW-31 keys) merged 22 Dec; WW-130 holds 147 Tests and Test Execution WW-308 (readback [run 50885367258](https://github.com/Amorim3000/work-wheels/actions/runs/50885367258), 21 Dec); the import on `9051902e` (22 Dec) created Test Execution WW-311, read back by [run 51038668527](https://github.com/Amorim3000/work-wheels/actions/runs/51038668527) | PASS (import 22 Dec, `9051902e`) | [Xray run 50332295195](https://github.com/Amorim3000/work-wheels/actions/runs/50332295195) · [Xray run 51034695933](https://github.com/Amorim3000/work-wheels/actions/runs/51034695933) |

## 3. Live Observability & Staging-Only Broker Drill (`D6`)

Enabled `compose.monitoring.yml` on `work-wheels-stage` (`deti-tqs-05.ua.pt`) with exact CI digests (`15/15` containers healthy, `1.5–1.7 GiB` available RAM / `3.7 GiB`, `0` OOM kills):
- **Prometheus targets:** `backend:8081/actuator/prometheus`, `probe/http://frontend/`, `probe/http://frontend/api/v1/status` — all **`up`**.
- **Alert rules:** 7 rules loaded with `health=ok` (`BackendDown`, `HealthProbeFailing`, `TelemetryBrokerDisconnected`, `TelemetryRejectedHigh`, `BookingLatencyHigh`, `TelemetryLagHigh`, `ApiErrorRateHigh`).
- **Grafana `13.4.0`:** healthy (`database: ok`), provisioned dashboard `work-wheels-baseline.json` (private loopback `127.0.0.1:3201`, accessed via SSH tunnel).
- **Loki + Alloy:** collecting logs from all **15** `work-wheels-stage` services.
- **Alertmanager `0.35.1`:** `cluster: ready`, routing to internal staging `mailpit:1025` (`require_tls: false`, zero external SMTP secrets).

**Controlled staging-only MQTT broker outage & recovery drill (`4e584af0`, 2026-12-21):**
- `18:13:08Z` — Baseline: `telemetry_mqtt_subscribed = 1.0`, `applied_total = 1,100`, `alerts = []`, `mailpit = 0`. Stopped `work-wheels-stage-broker-1`.
- `18:13:08.836Z` — Loki captured backend log: `MQTT disconnected (reason code 0); reconnecting`.
- `18:13:19Z` — Prometheus observed `telemetry_mqtt_subscribed = 0.0` (`activeAt: 18:13:25Z`).
- `18:14:25Z` — `TelemetryBrokerDisconnected` fired after `for: 1m`; Alertmanager active.
- `18:14:35.342Z` — Mailpit received `[FIRING:1] TelemetryBrokerDisconnected stage (work-wheels-backend backend:8081 backend 4e584af00cf1 warning)`.
- `18:14:43Z` — Restarted `work-wheels-stage-broker-1`.
- `18:15:36.242Z` — Loki captured backend log: `MQTT subscribed to fleet/+/telemetry (QoS 1)`.
- `18:16:05.338Z` — Mailpit received `[RESOLVED] TelemetryBrokerDisconnected ...`; Alertmanager alerts cleared (`[]`), `applied_total` resumed `1,168 → 2,444`.

## 4. Eight SLOs Status Matrix (`Product Spec §4.2`)

| SLO | Threshold | Observed Status | Evidence, SHA & Honest Caveat |
| --- | --- | --- | --- |
| **SLO1 — Booking** | `POST /api/v1/bookings` p95 < 500 ms, tech errors < 1%, 50 VUs × 5 min | **PASS with caveat (live `9051902e`, 2 orgs)** | Real `grafana/k6:1.3.0`, `k6-slo1-booking.js`, 50 VUs × 5 min, two runs on 22 Dec ([JSON](load-slo1-slo2-2026-12-22.json)). **Run 1** (`11:56:42Z`, laptop busy rendering video: CPU avg `32%`, max `99%`): booking **p95 `368.8 ms`**, `9,706` created, `0` refused, `0` errors; the k6 run exited `99` because the search threshold of the same script was crossed (see SLO2). **Run 2** (`12:23:09Z`, laptop idle, the single repetition agreed before run 1): booking **p95 `115.9 ms`**, `9,763` created, `0` errors, exit `0`. Server-side p95 (Prometheus): `162 ms` and `99 ms`. **Caveats:** 2 client organizations instead of 3 (`MIN_ORGS=2`, staging has only two); every attempt returned `201`, so the refusal path was not exercised. All `19,564` test bookings were cancelled through the API. |
| **SLO2 — Search** | `GET /api/v1/availability` p95 < 300 ms, 50 VUs, 60 vehicles & 10,000 bookings | **NOT MET as specified** (live latency measured on `9051902e`, without the 10,000-booking dataset) / **LOCAL_PASS (mix)** | Live, same two runs as SLO1 ([JSON](load-slo1-slo2-2026-12-22.json)): search **p95 `306.8 ms` in run 1 (FAIL, over 300 ms)** with `12,925` searches while the laptop was busy (server-side p95 `94 ms`), and **p95 `89.4 ms` in run 2** with `14,167` searches (server-side `70 ms`). **Not claimed as met:** staging was not seeded with the 10,000 bookings of the objective (the only extra rows were about 9,800 cancelled bookings left by run 1) and only 2 organizations took part. Laptop rehearsal (`seed 292026`, 60 vehicles, 10k bookings): mixed **p95 `42 ms`** (PASS locally); empty-only stress **p95 `1.48 s`** (FAIL, CPU-saturated, motivated V23 index, `auto_explain` `911 → 158` pages). PO confirmed route `GET /api/v1/availability` (21 Dec). |
| **SLO3 — Telemetry** | 100 vehicles, 10 msg/s × 5 min, p95 lag < 5 s | **PASS (live `4e584af0`)** | Verified via `slo-runner.py`: **`100` vehicles**, **`10.175 msg/s`**, **`3,052` updates in `300 s`**, **`p95 = 0.453 s`**, `p99 = 0.597 s`, **`0` errors**, `vehicle_telemetry_state` = 100 fresh rows. Re-check steady-state on `60a0139d` after UA-VPN reconnect. |
| **SLO4 — Consistency** | 200 concurrent contenders, 0 overlaps & 0 quota overruns | **PASS (CI Integration IT)** | `BookingConcurrencyIT` (`5/5`, `75.6s` in run `50886810905`): `200` threads × `50` rounds on last vehicle (`0` overlaps) and last quota slot (`0` overruns) against **Testcontainers PostgreSQL 18** (NOT a remote HTTP load test). |
| **SLO5 — Dashboards** | 25 VUs, p95 < 800 ms (`/api/v1/me/mobility` + `/api/v1/business-kpis`) | **PASS with caveat (live `5bf839a3`)** | Real `grafana/k6:1.3.0` (`25 VUs × 3m`, exit `0`): `mobility` **`p95 = 123.62 ms`** (`3,128` req), `business-kpis` **`p95 = 119.65 ms`** (`3,103` req), `checks = 99.59%`. The `25` failed requests (`0.40%`) were all `60s` timeouts when the laptop dropped off UA Wi-Fi at `3m00s` (summary JSON write also hit container UID permission). Re-run cleanly with `--user $(id -u):$(id -g)` once back on UA VPN. |
| **SLO6 — Availability** | ≥ 99% probes over ≥ 30 min window | **PASS (live `4e584af0`)** | Verified via `slo-runner.py` (`18:16:22Z → 18:46:44Z`, **`1,822 s`**): **`121/121` = `100.0%`**, `0` missed intervals, `/actuator/health` + `/api/v1/status`, `p95 = 203 ms` (`min 149 / max 566 ms`). Cross-checked by Prometheus Blackbox `avg_over_time(probe_success[30m]) = 1`. Re-check post-`5bf839a3` probe file once back on UA VPN. |
| **SLO7 — Billing** | ≥ 100 forced retries/timeouts, 0 duplicate ledger entries | **PASS (CI Integration IT)** | `PaymentDuplicationIT` (`17/17`, `322.7s`: 3 seeds, ≥100 faults/retries, F1–F8 + app-stop + negative control) + `OvertimeDuplicationIT` (`2/2`, `260.7s`: 2 seeds, ≥100 faults/retries) against **controlled Stripe HTTP stub + PostgreSQL 18**. Live Stripe `2026-11-18.endive` `create→confirm→cancel` test-mode probe verified; full trip E2E on `60a0139d` awaits UA-VPN reconnect. |
| **SLO8 — Journey** | ≤ 3 screens to confirmed booking | **PASS (live `5bf839a3`, non-trip)** | `remote-e2e.sh` (`WW_REMOTE_SKIP_TRIP=1`, strict TLS): **2/2 PASS (`3.0 s`)** — **`3` screens** (`/login -> /if/flow/ww-authentication/ -> /app/employee`), `Booking confirmed on bike-021 (CONFIRMED).`, real cross-tenant denial `HTTP 404` on UA hub `4b6f2c1e-9a3d-4e57-8b21-6c0d9e3f1a03`, `/api/v1/me/mobility` `200`. Full trip-start/deposit/end/release re-run on `60a0139d` awaits UA-VPN reconnect. |

## 5. TDD (`T6`), Stress (`T10`) & AI Practices (`AI3–AI6`)

- **`T6` (TDD RED → GREEN pairs on `main`):** `0b4eefdc → 8744eba3` (`WW-29` `NearestHubsTest`), `6490831c → 2107496f` (`WW-29` `SearchConnectionPoolIT`), plus `62faff36 → 659a2a58`, `aa0e676f → 2e38b644`, `e517c66e → 439f589b`, `98ae603b → 46191f94`, `01815746 → 920aa9f6`.
- **`T10` (Further non-functional):** Local WW-29 mixed/stress/EXPLAIN benchmarks (`specs/WW-29-availability-search/test-design/performance/`) **plus** live staging telemetry (`SLO3`), dashboards (`SLO5`), and 30-min availability (`SLO6`).
- **`AI4` — Two Complete SDD User Stories to Demonstrate:**
  1. **`WW-29` (`specs/WW-29-availability-search/`):** `spec.md` → `review-questions.md` → `autonomous-decisions.md` → `plan.md` → `tasks.md` → `contracts/` → `test-design/` (3 `.feature` files, 2 PICT models, mutation testing 188/190, negative controls 19/19, local SLO2/EXPLAIN) → `independent-ai-review.md` → `ai-log.md` → `handoff.md` → TDD pairs → merged & live on `deti-tqs-05.ua.pt`.
  2. **`WW-30` (`specs/WW-30-booking/`):** `spec.md` → `decisions/BR20-priority-2026-12-16.md` → `postgresql-spike.md` → `plan.md` → `tasks.md` → `contracts/` → `test-design/` (10 `.feature` files, 3 PICT models, PIT mutation XML, jqwik properties, `BookingConcurrencyIT` for SLO4) → `review-disposition.md` → `ai-log.md` → `handoff.md` → merged & live on `deti-tqs-05.ua.pt`.
  *(Additional full chains: `WW-105` Hubs, `WW-117` Technical Metrics.)*
- **`AI3` / `AI5` — Real Defects Caught by Independent Review & Live D6 Qualification:**
  - All PR #182 review findings (`slo-runner.py` 5 false positives, `qualify.sh` evidence-less final scope, `build-promotion-qual.sh` pre-recorded smoke, two-runner permissions, `compose.deploy.yml` env forwarding, `remote-candidate.spec.ts` routes, unsafe `pg_restore`, `generate-index.py`, `W131-F-01`..`W131-F-05`) locked down with regression tests.
  - **Two critical live production defects caught during `deti-tqs-05.ua.pt` qualification (21 Dec):**
    - **PR #196 (`5bf839a3`):** `ak_proxy.conf`/`bff_proxy.conf` overwrote Caddy's `X-Forwarded-Proto: https` with `http`, causing Authentik to emit `http://` OIDC issuer/JWT `iss` and `401 UNAUTHENTICATED`. Fixed via Nginx `map` + strict `smoke.sh` issuer-origin check.
    - **PR #199 (`60a0139d`):** D6 Prometheus surfaced `workwheels_billing_stripe_calls_seconds_count{operation="create",outcome="HTTP_400"}` because Stripe `2026-11-18.endive` removed `payment_method_types[]=card` (missed by CI WireMock stubs). Fixed via `automatic_payment_methods[enabled]=true` + `allow_redirects=never` + `StripeClientTest` 9/9.
- **`AI6`:** Versioned `AGENTS.md`, `CLAUDE.md`, `doc/content/qa/handoff-contract.md`, and cross-role `specs/*/handoff.md` files.

## 6. Pending Human Actions & Final Release Tag

- **Francisco:** Run full `remote-e2e.sh` (without `WW_REMOTE_SKIP_TRIP=1`) on the deployed release (`9051902e`) to verify live Stripe trip-start/deposit/end/release; re-run clean `SLO5` (`--user $(id -u):$(id -g)`); confirm `SLO3`/`SLO6` on `9051902e`; run `SLO2` against a staging dataset with 10,000 bookings (and `SLO1` with a 3rd client organization) if the objective is to be claimed in full. Done on 22 Dec: the `SLO1`/`SLO2` load runs with every test booking cancelled through the API, and PR #200 (`WW-309` simulator battery recharge) merged and deployed.
- **Nuno (QA):** Refresh QA Manual ratings using Section 2–5 above (especially `D3`, `D4`, `D6`, `T1–T4`, `T6`, `T8`, `T10`, `Q6`, `AI3`, `AI5`); PR #193 (`WW-294`) is merged and `xray-import.yml` ran on `9051902e` (22 Dec, Test Execution WW-311), so confirm the coverage in Xray.
- **Afonso (PO):** Record formal Jira acceptance on completed US (`WW-29`, `WW-30`, `WW-31`, `WW-89`, `WW-90`, `WW-28`, `WW-118`, `WW-105`, `WW-117`, `WW-131`); keep Product Specification v3 synced with `GET /api/v1/availability` (SLO2).
- **Human release tag (after final PR merge, never auto-tagged):**
  ```bash
  git tag -a v1.0-delivery <FINAL_MAIN_SHA> -m "Work Wheels TQS final delivery"
  git push origin v1.0-delivery
  ```
