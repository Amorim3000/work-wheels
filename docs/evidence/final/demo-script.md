# Work Wheels — DevOps Final Demonstration Script (~3 minutes)

Concise live walkthrough for the TQS defence. If the DETI VM is reachable, follow **Track A**; otherwise follow **Track B (offline/hosted fallback)** and state plainly what is not live.

## Track A — Live VM Demo (~3 min)

1. **CI/CD & Quality Gate (40 s):** Open the latest `main` run in GitHub Actions. Point out the single-lifecycle backend job (5,018 tests, 579 Cucumber, JaCoCo), SonarCloud Quality Gate PASSED, Trivy FS + SBOM scan, and `SonarQube quality gate` aggregate. Show the `Delivery` job triggered after the gate (despite E2E being legitimately skipped on push via `!cancelled()`), the Quality Passport artifact check, three GHCR images pinned by `sha256` digest, SPDX SBOMs, and `release-manifest.json`.
2. **Deployment & Smoke (30 s):** Show `deploy` logs for staging (preflight, `pg_dump` verified backup, digest pull, `smoke.sh` validating JSON/HTML/OIDC and rejecting exposed `/actuator/prometheus`).
3. **Observability & SLOs (45 s):** Open Grafana (`Work Wheels baseline & SLOs`): show backend up, probes, SLO1 booking p50/p95/p99, SLO2 search, SLO3 telemetry lag, SLO5 dashboard, HikariCP pool, and Loki logs. Show the `promtool`-verified 7 alert rules (`alerts.yml`). Mention the latest `slo-runner.py` report and distinguish reference VM vs local runs.
4. **Controlled Failure & Recovery (40 s):** On **staging only** (never demo), run `docker compose -p work-wheels-stage stop broker` → show `TelemetryBrokerDisconnected` firing in Prometheus/Alertmanager + backend logs → `docker compose -p work-wheels-stage start broker` → alert clears automatically. Mention `deploy.sh` automatic rollback refuses incompatible Flyway migrations.
5. **Promotion by Identical Digest (25 s):** Show `promote.yml` requiring manual `workflow_dispatch` from `main`, protected `demo` reviewer approval, `build-promotion-qual.sh` binding `stage/qualified.json` + `stage/deployed.json` + `release-manifest.json` — zero rebuild.

## Track B — Offline / No-VM Fallback (~3 min)

1. Show real hosted CI run `50705648917` (and the WW-131 PR run) + why `delivery` was skipped before WW-131's `!cancelled()` fix.
2. Run locally:
   - `python3 -W error::SyntaxWarning .github/scripts/test-delivery-trigger.py -v` (AC01–AC04)
   - `bash app/deploy/test/run.sh` (100+ assertions: preflight, backup, rollback, DB inspection, smoke stub, promotion negatives)
   - `python3 -m unittest app/deploy/test_slo_runner.py -v` (all 8 SLO guards)
   - `make monitoring-test` (7 alert rules + PromQL + Grafana JSON checks)
3. Explicitly note what requires VM access (`H02–H06` in `delivery-rollback.md`).

## Probable Professor Technical Questions & Grounded Answers

- **Why was `Delivery` skipped on `main` even when `quality-gate` was green?**
  GitHub Actions implicitly prepends `success()` to any `if:` without a status-check function. `success()` checks *transitive* dependencies including `e2e`, which is legitimately skipped on `push` to `main`. Replacing implicit `success()` with `!cancelled()` while keeping `needs.quality-gate.result == 'success'`, `event_name == 'push'`, and `ref == 'refs/heads/main'` fixes the skip without using blanket `always()`.
- **Why not run the self-hosted runner on PRs?**
  The repository is public; executing untrusted PR code on a persistent runner with Docker socket access allows host compromise. PR validation stays exclusively on ephemeral GitHub-hosted runners. Only trusted `main` pushes (with `STAGING_ENABLED=true`) and human-approved `main` promotions (with `DEMO_ENABLED=true`) target `[self-hosted, linux, deti-vm, staging|demo]`.
- **How do you guarantee demo runs the exact same bits tested in staging?**
  `delivery.yml` builds each image once, pushes by commit tag, scans by `sha256` digest, and writes `release-manifest.json`. `promote.yml` rebuilds nothing: `build-promotion-qual.sh` checks that staging's `qualified.json` and `deployed.json` both match the exact `source_sha`, manifest SHA-256, and three image digests before `deploy.sh` pulls those digests into the isolated `work-wheels-demo` project.
- **What happens if a failed release already ran a Flyway migration?**
  `deploy.sh` takes and verifies a `pg_dump` before changing containers. On failure, `recover()` queries `flyway_schema_history`. If the DB version exceeds `qualified.json`'s `flyway_latest`, automatic rollback is *refused* so older code cannot corrupt a newer schema; human restore from the verified dump is documented in `delivery-rollback.md`.
- **Why did `image-scan.yml` fail before WW-131?**
  Run `49388738419` reported 4 HIGH `libc` CVEs on `eclipse-temurin:21-jre` (Ubuntu 26.04). Upgrading OS packages fixed `libc` (0) and `app.jar` (0), but exposed 6 HIGH CVEs in Ubuntu 26.04's bundled `/usr/bin/pebble` binary. Switching to `eclipse-temurin:21-jre-alpine` with `apk upgrade --no-cache` and `apk add --no-cache bash` (for `compose.yml`'s `/dev/tcp` healthcheck) eliminates that attack surface without adding `.trivyignore.yaml` waivers.
- **How do you prevent false-positive smoke tests and SLO passes?**
  `smoke.sh` disables blind redirect following and checks HTTP status, `Content-Type`, and JSON/HTML structure (plus confirming `/actuator/prometheus` is not publicly exposed). `slo-runner.py` rejects zero-sample runs, business-refusal-only booking runs (0 genuine `201`), wrong datasets (<60 vehicles or <10k bookings), short observation windows (<30 min for SLO6), and labels non-reference runs as `LOCAL_PASS` instead of `PASS`.
