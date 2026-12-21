# Work Wheels — Final Delivery Evidence Index (`WW-131`)

**Snapshot date:** 2026-12-21 · **Base `main` SHA:** [`dece20be`](https://github.com/Amorim3000/work-wheels/commit/dece20be) (includes merged PRs #176–#181, #183–#192) · **Branch:** `WW-131-final-delivery`
**Related documents:** [34-practice compliance matrix](compliance-matrix.md) · [3-minute DevOps demo script](demo-script.md) · [Delivery & rollback runbook](../../../doc/content/development/delivery-rollback.md) · [Product Specification v2 PDF](../../TQS26-Product-Specification-v2.pdf) · [QA Manual v2 PDF](../../TQS26-Quality-Manual-v2.pdf)

> **Evidence integrity rule:** Every row distinguishes **CI hosted**, **local isolated**, **fixture/simulation**, **deployed environment** and **NOT_RUN**. No VM, staging or demo deployment has occurred yet, so no deployed qualification, SLO attainment or promotion is claimed.

## 1. CI, Quality Passport & Merge Gate

| Area | Status | Evidence | Notes |
| --- | --- | --- | --- |
| Aggregate gate (`quality-gate` / `SonarQube quality gate`) | PASS (CI) | [CI run 50705648917](https://github.com/Amorim3000/work-wheels/actions/runs/50705648917) (`7f5dd3ae`) | All mandatory jobs green; `E2E` explicitly skipped on push (`e2e=false`, scheduled/release scope). |
| Delivery caller root cause | FIXED (PR) | [CI 50705648917](https://github.com/Amorim3000/work-wheels/actions/runs/50705648917), [CI 50677078718](https://github.com/Amorim3000/work-wheels/actions/runs/50677078718) | Implicit `success()` skipped `delivery` whenever transitive `e2e` was skipped on push. Fixed with `!cancelled()` + explicit gate/event/ref check; guarded by `.github/scripts/test-delivery-trigger.py`. Post-merge confirmation pending on next trusted push to `main`. |
| Quality Passport (`schema_version: 1`) | PASS (CI) | Produced on every CI run; contract tested via `.github/scripts/test_passport_verifier_contract.py` | Verified exact SHA/run/attempt before any GHCR publish in `delivery.yml`. |
| Merge blocking evidence | PASS (CI/historical) | Ruleset requires `SonarQube quality gate` + 1 non-author approval; red gate blocked PR #112 (17 Dec) | Recorded in QA Manual I5 §1 (Q2, D1). |

## 2. Automated Testing & Coverage (`origin/main` `7f5dd3ae`)

| Suite | Count / Coverage | Status | Source |
| --- | --- | --- | --- |
| Backend unit (Surefire, Docker-free guard) | 1,430 tests, 0 failures, 0 skipped | PASS (CI) | [CI 50705648917](https://github.com/Amorim3000/work-wheels/actions/runs/50705648917) |
| Backend integration (Failsafe + Testcontainers) | 3,588 tests, 0 failures, 0 skipped (218 JUnit files total: 5,018 tests) | PASS (CI) | [CI 50705648917](https://github.com/Amorim3000/work-wheels/actions/runs/50705648917) |
| Cucumber BDD | 579 scenarios passed (23 `.feature` files, 146 distinct `@TEST_WW-*`/`@REQ_WW-*` keys) | PASS (CI) | [CI 50705648917](https://github.com/Amorim3000/work-wheels/actions/runs/50705648917) |
| JaCoCo coverage | Line **95.9%** (9,501/9,912) · Branch **84.4%** (2,860/3,388) · Instruction **95.9%** (44,330/46,217) | PASS (CI) | [CI 50705648917](https://github.com/Amorim3000/work-wheels/actions/runs/50705648917) |
| SonarCloud Quality Gate | **PASSED** (705/705 source files analyzed, branch `main`) | PASS (CI) | [CI 50705648917](https://github.com/Amorim3000/work-wheels/actions/runs/50705648917) · [SonarCloud](https://sonarcloud.io/project/overview?id=Amorim3000_work-wheels) |
| Playwright E2E | 33 `.spec.ts` files on `main` (+1 opt-in `remote-candidate.spec.ts` added in WW-131); last weekly run green | PASS (CI, 14 Dec) | [E2E run 49371853922](https://github.com/Amorim3000/work-wheels/actions/runs/49371853922) |
| Accessibility (`@axe-core/playwright`) | **19** Playwright specs invoke `AxeBuilder` (up from 16 in QA Manual v2) | PASS (automated) | `app/e2e/tests/*.spec.ts` (manual WCAG review still pending) |
| PICT pairwise models | **8** `.pict` models (`WW-29`, `WW-30`, `WW-85`, `WW-87`, `WW-88`) | PASS (CI) | `specs/**/test-design/**/*.pict` |
| jqwik property-based tests | **7** test classes using `@Property` (up from 6 in QA Manual v2) | PASS (CI) | `app/backend/src/test/` |
| Xray import | Last workflow run green (18 Dec); Executions WW-178, WW-193, WW-245 | PASS (import) | [Xray import 50332295195](https://github.com/Amorim3000/work-wheels/actions/runs/50332295195) (per-Test PO acceptance readback still pending) |

## 3. Security & Supply Chain (`Q3`, `Q6`)

| Control | Status | Evidence / Notes |
| --- | --- | --- |
| Dependency scan (Trivy FS + CycloneDX Maven SBOM) | PASS (CI) | Required `Security scan` job in [CI 50705648917](https://github.com/Amorim3000/work-wheels/actions/runs/50705648917). `.trivyignore.yaml` empty. |
| Container image scan (`image-scan.yml`, Q6) | PASS (CI) | [Image scan 50714838439](https://github.com/Amorim3000/work-wheels/actions/runs/50714838439) (PR #182, 21 Dec): **backend (1m24s), frontend (33s), simulator (23s) all passed** with 0 HIGH/CRITICAL. Previous scheduled failure [49388738419](https://github.com/Amorim3000/work-wheels/actions/runs/49388738419) (14 Dec) was fixed by switching `app/backend/Dockerfile` to `eclipse-temurin:21-jre-alpine` + `apk upgrade --no-cache && apk add --no-cache bash`. |
| PR #182 full CI + E2E | PASS (CI) | [CI 50714838432](https://github.com/Amorim3000/work-wheels/actions/runs/50714838432) (`394ca55a`): 5,018 backend tests (1,430 unit + 3,588 IT), 579 Cucumber scenarios, JaCoCo 95.9% line / 84.4% branch, SonarCloud PASSED, E2E Playwright green (12m53s) using the Alpine backend image. *(Re-run will follow the remediation commits in this PR.)* |
| Workflow lint (`actionlint` + `zizmor`) | PASS (CI & local) | SHA-pinned actions, minimal permissions, `deti-vm` label registered in `.github/actionlint.yaml`. |

## 4. Test-Driven Development (`T6`) & Non-Functional Stress (`T10`) Evidence for QA

### T6 — Verified RED → GREEN Commit Pairs on `main`
- **`0b4eefdc` → `8744eba3`** (`WW-29`): Failing test `NearestHubsTest` enforcing RQ-12 tie-break by hub ID (RED), then 4-line fix in `AvailabilityService.java` (GREEN).
- **`6490831c` → `2107496f`** (`WW-29`): Failing tests `SearchConnectionUseTest` / `SearchConnectionPoolIT` reproducing connection starvation on empty searches (RED), then fix moving alternatives outside search transaction (GREEN).
- Additional WW-29/WW-30 pairs on `main`: `62faff36` → `659a2a58`, `aa0e676f` → `2e38b644`, `e517c66e` → `439f589b`, `98ae603b` → `46191f94`, `01815746` → `920aa9f6`, `36249278` (WW-30 RED domain & jqwik tests).

### T10 — Local Stress & Query-Plan Evidence (`specs/WW-29-availability-search/test-design/performance/`)
- **Environment caveat:** Local laptop rehearsal (Intel i5-8365U, 15 GB, single host, 2m duration + 30s warm-up; NOT the reference VM environment).
- **Results (2026-12-16, seed `292026`, 60 vehicles, 10,000 bookings):**
  - Mixed search (50 VUs, 1–3s think): 3,001 req, 100% right answers, **p95 42 ms**, p99 111 ms (met locally; empty subset p95 106 ms).
  - Stress (empty searches only, 50 VUs, 0 think, ~57 req/s): 8,516 req, 100% right answers, **p95 1.48 s**, p99 1.99 s (**not met** — CPU-saturated; motivated V23 index fix).
  - PostgreSQL `auto_explain` page reads per normal search dropped from **911 → 158 pages** (booking overlap/quota/previous-booking under RLS).

## 5. Eight SLOs Status Matrix (`Product Spec §4.2`)

| SLO | Threshold | Current Status | Evidence / Remaining Gap |
| --- | --- | --- | --- |
| SLO1 — Booking | `POST /api/v1/bookings` p95 < 500 ms, tech errors < 1%, 50 VUs × 5 min | NOT_RUN (deployed) | `app/deploy/k6-slo1-booking.js` + `app/deploy/k6-adapter.py` + `app/deploy/slo-runner.py` verified against real `grafana/k6:1.3.0 --summary-export` (reports `created_ratio` & `refusal_ratio`). Note: `SyntheticDataset` seeds 1 operator + 2 client orgs (`prepare-load-fixture.py` provisions a 3rd client org without token reuse). |
| SLO2 — Search | `GET /api/v1/availability` p95 < 300 ms, 50 VUs, 60 vehicles & 10,000 bookings | LOCAL_PASS (mix) / NOT_RUN (ref VM) | Local rehearsal p95 42 ms (mix) / 1.48 s (stress). **PO confirmed route `GET /api/v1/availability` on 2026-12-21** (300 ms threshold unchanged; Google Doc & final PDF sync owned by PO). |
| SLO3 — Telemetry | p95 lag < 5 s, 100 vehicles, 10 msg/s × 5 min | NOT_RUN (deployed) | `telemetry_lag_seconds` histogram + `TelemetryLagHigh` alert tested via `promtool`; live sustained run pending VM. |
| SLO4 — Consistency | 200 concurrent contenders, 0 overlaps & 0 quota overruns | Automated IT (`BookingConcurrencyIT`) | Verified in backend integration suite (`make verify`); remote k6 contention run pending VM. |
| SLO5 — Dashboards | p95 < 800 ms, 25 users (`GET /api/v1/me/mobility` + `GET /api/v1/business-kpis`) | NOT_RUN (deployed) | `app/deploy/k6-slo5-dashboards.js` + `k6-adapter.py` + `slo-runner.py` verified against real `grafana/k6:1.3.0` with separate `EMPLOYEE` and `CLIENT_MANAGER` tokens and exit-code propagation (both WW-89 #177 and WW-90 #179 are now merged on `main`). |
| SLO6 — Availability | ≥ 99% probes over 30 min window | NOT_RUN (deployed) | Blackbox probes + `HealthProbeFailing` alert ready; requires reachable deployed environment. |
| SLO7 — Billing | 0 duplicates after 100 retries/timeouts | Automated IT (`PaymentDuplicationIT` + `OvertimeDuplicationIT`) | Verified in backend integration suite against controlled Stripe HTTP stub (including WW-118 #181 overtime/capture, now merged on `main`). |
| SLO8 — Journey | ≤ 3 screens to confirmed booking | PASS (isolated CI) / NOT_RUN (deployed) | Verified by `availability-journey.spec.ts` in CI. Opt-in `remote-candidate.spec.ts` validates `/api/v1/status` `release`, booking confirmation ≤ 3 screens, optional real foreign hub cross-tenant denial (`WW_REMOTE_FOREIGN_HUB_ID`), and `GET /api/v1/me/mobility`. |

## 6. Recently Merged PRs & Pending Human Actions

- **Merged on `main` (`dece20be`):** PR #176 (`WW-81` QA Manual v2), PR #177 (`WW-89` personal mobility dashboard), PR #178 (`WW-83` 40 AI log human dispositions), PR #179 (`WW-90` business KPIs), PR #180 (`WW-28` telemetry operator alerts), PR #181 (`WW-118` overtime charges & overdue recovery), and PR #192 (`WW-31` modify & cancel booking).
- **VM / Delivery / Observability:** The DETI VM (`deti-tqs-05.ua.pt`) is available. All repo scripts, guards, runner labels (`deti-vm`), two-user permissions, alerts and runbooks are prepared; live deployment and reference SLO execution remain `NOT_RUN` until post-merge checklist `H01–H06` in [delivery-rollback.md](../../../doc/content/development/delivery-rollback.md).
- **Jira:** No Jira CLI/MCP access in this session; update `WW-131` status/links manually.

## 7. Regenerating & Archiving the Final Run Index

```sh
# Generate a deterministic, sanitised Markdown index from collected JSON evidence:
python3 docs/evidence/final/generate-index.py --input path/to/final-evidence.json --out /tmp/final-evidence-index.md --fail-on-error

# Download and archive key GitHub Actions artifacts for the final main run (outside Git):
gh run download <RUN_ID> --repo Amorim3000/work-wheels --dir /tmp/ww-final-artifacts-<RUN_ID>
```

## 8. AI5 — Defects Caught by Independent Review in `WW-131` (for QA)

Independent review of PR #182 (`394ca55a`) caught real defects in AI-authored DevOps code. All were reproduced before fixing and locked down with regression tests:

| Defect found by review | Root cause | Fix & regression test |
| --- | --- | --- |
| `slo-runner.py` false positives (5 cases) | Defaulted missing `duplicates`/`overlaps`/`technical_errors` to `0`, ignored `vus`/`duration_s`/`route`, allowed login-only `SLO8`, and returned exit `0` for `{}` under `--strict`. | Rewrote strict type/finiteness/denominator checks, added `--mode exploratory|qualify`, never defaults missing fields to `0`. Covered by `app/deploy/test_slo_runner.py` (9 tests). |
| `qualify.sh` accepted evidence-less `final` scope | Only checked status strings, not `evidence`/`executed_at` or mandatory `slo` check. | Enforced `evidence` + `executed_at` on every `PASS`, required `smoke`/`security`/`e2e`/`slo` for `scope: "final"`, separated `baseline`. Covered in `app/deploy/test/run.sh`. |
| `build-promotion-qual.sh` pre-recorded demo `smoke: PASS` | Emitted `smoke: PASS` before `deploy.sh demo` ran. | Split into `--verify-only` (pre-deploy, verifies `handoff.sha256` & freshness) and `--record` (post-deploy, verifies `demo/deployed.json`). Covered in `app/deploy/test/run.sh`. |
| Two-runner `Permission denied` & silent isolation skip | Separate `ww-stage`/`ww-demo` users cannot read each other's `0700`/`0600` files. | Added `export-env-meta.sh` (SHA-256 secret fingerprints, zero plaintext), non-secret `WW_HANDOFF_DIR` + `handoff.sha256`, and fail-closed checks on unreadable peer files. |
| `compose.deploy.yml` did not forward `WW_BILLING_STUB` / `STRIPE_BASE_URL` | Present in `deploy.env.example` but missing in `compose.deploy.yml`. | Forwarded explicitly and verified in `app/deploy/test/compose-render.sh`; placeholder `sk_test_replace-*` and demo stubbing rejected. |
| `remote-candidate.spec.ts` ended at search panel & assumed wrong WW-89 routes | Never confirmed booking/trip/deposit/cross-tenant; used `/api/v1/trips/mine` instead of `/api/v1/me/trips` & `/api/v1/me/mobility`; relative JUnit path broke after `cd`. | Rewrote full journey with authenticated `page.request`, real WW-89 endpoints, absolute JUnit resolution, and origin allowlist. |
| Unsafe `pg_restore --clean --if-exists` example in runbook | Contradicted "fresh database" recovery text. | Replaced with isolated `work-wheels-restore-verify` recovery procedure in `delivery-rollback.md`. |
| `generate-index.py` allowed mandatory `PASS` without SHA/link | Only validated `N/A` reason. | Rejects mandatory `PASS` missing `revision` or `link`. Covered in `docs/evidence/final/test_generate_index.py`. |
| `#176 × #182` `README.md` merge conflict | Edited the same `Project resources` rows as PR #176. | Restored original table rows and moved WW-131 links to a dedicated section (verified clean merge with `origin/main` `50de37dc`). |
| `W131-F-01` (PR #182 review on `79ed3ecb`): `load-test.yml` green when k6 fails | `continue-on-error: true` with `--mode exploratory` never failed the job. | Added `app/deploy/check-load-result.py` after artifact upload; fails job on non-zero k6 exit, missing report, or any `FAIL` SLO while keeping `NOT_RUN` visible. |
| `W131-F-02` (`79ed3ecb`): `k6-adapter.py` failed healthy SLO1 runs | Real `k6 --summary-export` omits zero-sample counters and exports `Rate` as `value`, not `rate`. | Added `count>=0` thresholds in `k6-slo1-booking.js`, read `value` (fallback `rate`) in `k6-adapter.py`, verified against real `grafana/k6:1.3.0 --summary-export` fixture. |
| `W131-F-03` (`79ed3ecb`): VM runbook two-user permissions & `.runner` label check | `shared/` `0750` wasn't writable, `handoff/stage` lacked setgid, root `broker-auth.sh` created `0700` dir, official `.runner` stores no labels. | Fixed to `2770`/`2750`, pre-created `0700` per-env dir owned by runner user (`passwd` stays `0600` UID 1883), dropped `.labels` from `.runner` (check via GitHub UI/API). Validated with real `ww-stage` & `ww-demo` users in Alpine container. |
| `W131-F-04` (`79ed3ecb`): Remote SHA, fake foreign hub & SLO5 | `/api/v1/status` lacked `release`, foreign hub defaulted to fake UUID, SLO5 mapped `fleet` as `client_kpis` and dropped exit code. | Exposed `release` in `StatusController`/`StatusResponse`, removed fake UUID default (`NOT_RUN` if `WW_REMOTE_FOREIGN_HUB_ID` unset), added `k6-slo5-dashboards.js` (`/api/v1/me/mobility` + `/api/v1/business-kpis`) with role tokens and exit-code propagation. |
| `W131-F-05` (`bd943f0e`): Remote journey date offset & mobility history shape | `startIso.slice(0, 16)` stripped `Z` (rejected by search form) and `GET /api/v1/me/mobility` returns `history: { items, nextCursor }`, not a top-level array. | Filled full `startIso` (with `Z`), checked `mobilityBody.history.items` & `mobilityBody.history.nextCursor`, and executed `remote-e2e.sh` against an isolated full stack (`WW_REMOTE_ALLOW_HTTP=1`). |
