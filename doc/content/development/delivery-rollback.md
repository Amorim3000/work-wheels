# Delivery, promotion, recovery and monitoring (WW-77)

This is the operational runbook for Continuous Delivery & Observability. It states what the repository implements and, separately, what still needs a human (VM, DNS/TLS, runner, secrets, alert recipient, reviewers). **No staging or demo environment exists yet; nothing below has been run on one.** Evidence that does exist is listed under [Evidence status](#evidence-status).

## Flow

```text
push to main -> ci.yml (validation graph, Quality Passport, quality-gate)
             -> delivery.yml (same run, callable only from ci.yml)
                  verify -> build (3 images, once) -> scan by digest + SBOM -> release-manifest.json
                  -> stage (only if STAGING_ENABLED=true): preflight, backup, deploy by digest, smoke
             -> qualification (app/deploy/qualify.sh)           <- needs remote E2E / applicable checks
promote.yml (manual, main only, `demo` environment reviewers) -> same digests to demo, no rebuild
```

- **Trust.** `delivery.yml` has only a `workflow_call` trigger. In `ci.yml`, `delivery.if` uses `!cancelled() && github.event_name == 'push' && github.ref == 'refs/heads/main' && needs.quality-gate.result == 'success'` (fixing the implicit `success()` skip caused whenever transitive `e2e` is skipped on push, observed in runs `50677078718` and `50705648917`). `delivery.yml` checks that the caller is a push to `main`, that `source_sha`, run id and attempt equal the calling run, then downloads the `quality-passport` artifact of the same run and verifies it with `app/deploy/verify-passport.sh` (repository, SHA, run, attempt, push to main, `eligibility.merge`, every merge-required check `PASS` or explicit `N/A` with a reason). A missing or failing Passport means no image is built. There is no `workflow_run` trigger, no manual ref and no pull-request path (zizmor `dangerous-triggers`). A `main` run is never cancelled by a newer push; GitHub keeps one *pending* run per concurrency group, so an older pending run can be replaced by the newest validated one.
- **Disabled VM guards.** When `vars.STAGING_ENABLED != 'true'`, `delivery.yml` runs a hosted `stage-disabled` job that writes an explicit `NOT_RUN` summary and never schedules a self-hosted job. When `vars.DEMO_ENABLED != 'true'`, `promote.yml` runs a hosted `preflight` job that writes `NOT_RUN` and exits without queueing the demo runner. When enabled, both workflows validate the target HTTPS origin on GitHub-hosted runners before dispatching to the DETI VM.
- **Runner labels (TP07 model).** Staging targets `[self-hosted, linux, deti-vm, staging]`; Demo targets `[self-hosted, linux, deti-vm, demo]` (declared in `.github/actionlint.yaml`).
- **Build once.** Each of backend, frontend and simulator is built once with Buildx, pushed to GHCR with the discovery tag `sha-<commit>`, with its native SBOM and provenance attached. Deployment never uses the tag: only digests. `app/backend/Dockerfile` uses `eclipse-temurin:21-jre-alpine` with `apk upgrade --no-cache` and `bash` (avoiding Ubuntu 26.04's `/usr/bin/pebble` CVEs while keeping `compose.yml`'s `/dev/tcp` healthcheck).
- **Scan by digest.** Trivy, HIGH and CRITICAL **including findings without a fix**; an accepted exception exists only as an entry in `.trivyignore.yaml` (reason, owner, expiry) added in a reviewed PR. An SPDX SBOM per image is stored as an artifact. A failed scan fails the job and no manifest is written. `image-scan.yml` remains the preventive PR/weekly scan and is not release evidence.
- **Manifest.** `release-manifest.json` (schema 1) holds repository, `source_sha`, validation run, `flyway_latest`, the three `image@digest` pairs and the scan result. `app/deploy/validate-manifest.sh` rejects a tag instead of a digest, an image outside `ghcr.io/<owner>/work-wheels-<service>`, a missing service, a failed scan and a wrong SHA, and prints the manifest's SHA-256, which the qualification record binds to.
- **Attestations.** GitHub artifact attestations are not claimed: provenance is the Buildx provenance plus the digest, SBOM and run links above.

## Environments

One VM, two isolated Compose projects: `work-wheels-stage` and `work-wheels-demo`. Each has its own env file (`/etc/work-wheels/<env>.env`, mode 600, outside Git; template `app/deploy.env.example`), state directory, volumes, network, database, credentials, frontend port and MQTT identities (`ww-<env>-backend`). `preflight.sh` refuses to run if the two env files share a port or a credential.

`app/compose.deploy.yml` (over `app/compose.yml`):

- publishes **only** the frontend, on `127.0.0.1:FRONTEND_HOST_PORT`; the VM's TLS reverse proxy (human-provisioned) forwards the public HTTPS origin to it. Database, broker, backend, Authentik and Mailpit are not published;
- runs the images by digest with `build` and `profiles` reset, restart policy and memory limits;
- uses the deployment broker (`mosquitto.deploy.conf`, `mosquitto.acl`): no anonymous access; `ww-telemetry-pub` may only write `fleet/+/telemetry`, `ww-telemetry-sub` may only read it. Passwords come from the env file; `app/deploy/broker-auth.sh <env-file> <passwd-file>` creates the password file;
- the backend connects to PostgreSQL as `workwheels_app` (`NOSUPERUSER NOBYPASSRLS`, row-level security applies, ADR 0016); Flyway migrates as the owner;
- Mailpit is the synthetic SMTP sink, so invitation mail never reaches a real recipient;
- exposes `/actuator/prometheus` only on the unpublished management port 8081.

**ADR 0015.** It wants one PostgreSQL server for both databases; the Compose stack keeps a separate Authentik database container. That topology is preserved and each environment has its own, until the owner approves a superseding decision. Not flattened silently.

## Synthetic seed

`WW_SYNTHETIC_DATA_ENABLED=true` loads profile `synthetic-inventory-100` at backend start: 3 organisations, 6 departments, 4 hubs (`hub` entities provisioned since WW-105) and 100 vehicles (`bike-001`…), deterministic for seed 77, idempotent. It never overwrites: an organisation or department id holding other content (including a different default flag), a vehicle owned by another organisation, or an existing vehicle whose type or attributes differ, aborts the start. Each organisation gets exactly one V8 default department (Fleet Operations, Mobility & Facilities, Campus Mobility: the same defaults as the development seed, which shares these ids), so invited users have a department to land in and the two seeds can run against one database in either order. The startup log prints the manifest (counts and SHA-256 of the generated vehicles). Run one backend instance when seeding (the overlay runs one). Off by default; never enable it on a real data set.

This is the *inventory* profile. The telemetry-100 workload (100 simulated vehicles, 10 msg/s, 5 min) and the search-60/10k-bookings profile are separate and are **not** provided by this seed: SLO2 and SLO3 are not claimed from it.

The organisation names come from the existing development seed (`DevSeeder`) shared with the E2E suite; renaming them to explicitly fictional labels is an open item for the product owner because it touches that suite.

## Deploy, backup and failure handling

`app/deploy/deploy.sh <stage|demo> <env-file> <manifest> <https-url> [other-env-file]`:

1. `preflight.sh` (changes nothing): environment name, `https` origin that is not a placeholder, env file mode/owner, every required secret non-empty and not a template placeholder (names reported, never values), environment/URL consistency, distinct MQTT passwords, broker password file, isolation from the other env file, free disk, manifest validity, `docker compose config` renders.
2. Per-environment lock (`flock`): a second deployment of the same environment is refused, never cancelled mid-flight.
3. If a database container exists: `pg_dump` into `$state/backups/`, verified with `pg_restore --list`; an unverifiable backup stops the deploy before anything is pulled. Seven backups are kept. First deploy: no database, no backup, no rollback target, and it says so.
4. `pull`, `up -d --wait --no-build` by digest, then `smoke.sh <url>` (status, frontend, same-origin proxy, OIDC discovery, OpenAPI).
5. Success writes `deployed.json`. **Deployed is not qualified.**

On failure the run **ends failed** and writes `failed.json`. Recovery is attempted only when a `qualified.json` exists **and** the database schema version is not newer than that release's `flyway_latest`; then the qualified digests are restored and smoke-tested, and the run is still reported failed. If there is no qualified release, or the schema is newer (Flyway is forward-only), nothing is reverted or reset; the message tells a human to restore from the backup. Never run `docker compose down -v` or reset volumes as a recovery step.

Manual rollback: deploy an older **qualified** manifest with `deploy.sh`; the schema check is the same. A migration that is incompatible with the previous release needs a restore under human control: stop the backend, `pg_restore` the pre-deploy dump into a fresh database, start the previous qualified release. Rehearse this on staging only.

## Qualification and promotion

`qualify.sh` records `qualified.json` (separate from `deployed.json`) only when: the deployed digests equal the manifest's; `smoke`, `security` and `e2e` are all present (an absent check is a refusal, not a pass); `smoke` and `security` are `PASS`; nothing is failing; a scope is stated; and any `NOT_RUN` check (for example `e2e` or `slo`) has a reason **and** a recorded `baseline_approval` (`approved_by`, `reference`) from PO/QA. It binds the manifest's SHA-256.

Qualification needs the **deployed-candidate** remote E2E (WW-104 interface), security and any applicable accessibility/DAST/SLO checks. In this slice there is no SLO endpoint (SLO3 would need the 100-vehicle, 10 msg/s, 5-minute workload and an `observed_at`-to-persisted measurement): those are `NOT_RUN` with a reason, and a baseline-only scope needs explicit PO/QA approval. This is **not** a full MVP qualification. Until `qualify.sh` has been run, promotion is blocked.

`promote.yml` (manual, from `main` only, `demo` environment with required reviewers, which a human must configure) checks that the run is a `ci.yml` push run on `main` for that SHA, downloads that run's manifest, and requires staging's `qualified.json` to name the same SHA, manifest hash and digest set (a newer qualified candidate therefore blocks promotion of an older one). Then it deploys the same digests to demo, with the same preflight, backup and recovery, and never performs fault injection there. The previous demo release stays running until the new one passes smoke.

## Observability

`app/compose.monitoring.yml` adds, to the environment's own project: Prometheus (7 days / 1 GB), Alertmanager, a blackbox probe of the frontend and `/api/v1/status`, Loki (7 days), Alloy (tails the project's container logs, read-only Docker socket) and Grafana (provisioned datasources and the *Work Wheels baseline* dashboard; loopback port, put authentication in front before exposing it). Metrics carry `application`, `environment` and `release` tags only: no tenant or user identifiers. The backend logs structured ECS JSON.

Signals: `telemetry_messages_total{result}` (existing), `telemetry_mqtt_subscribed` (1 while the broker accepted the subscription), JVM and HTTP server metrics, probe success. Alerts (`app/monitoring/alerts.yml`): `BackendDown`, `HealthProbeFailing`, `TelemetryBrokerDisconnected`, `TelemetryRejectedHigh`. Rules are unit-tested with `promtool test rules app/monitoring/alerts.test.yml`.

Alert routing: `app/deploy/render-alertmanager.sh <env-file> <out>` renders the Alertmanager config (e-mail) from `ALERT_*` variables and **fails when any is missing**: an environment without a human recipient and SMTP relay is not monitored. Probes run inside the environment; an external probe from outside the VM is a human-provisioned dependency. No SLO attainment, uptime or SLO6 window is claimed.

Controlled fault (staging only, never demo): stop the broker (`docker compose -p work-wheels-stage stop broker`), see `telemetry_mqtt_subscribed` fall to 0 and `TelemetryBrokerDisconnected` fire after 1 minute, correlate with the backend logs in Loki, start the broker, and see the alert resolve.

## Human-provisioned dependencies (HUMAN_BLOCKED)

VM with capacity for two environments plus monitoring; restricted self-hosted runners labelled `staging` and `demo`; GHCR pull access; DNS, TLS and reverse proxy; `/etc/work-wheels/{stage,demo}.env` and broker password files; repository variables `STAGING_ENABLED`, `STAGING_URL`, `DEMO_URL`; GitHub environments `staging` and `demo` with required reviewers (plan permitting); SMTP relay and alert recipient; Authentik demo identities; PO/QA approval of the baseline-only scope; reconciliation of ADR 0015. The `quality-passport` artifact (WW-104) and the `make smoke SMOKE_URL=...` delegation (WW-103) are integration dependencies.

## Evidence status

Repository-side only, on the branch head (no deployment): delivery-script tests (`app/deploy/test/run.sh`), Compose rendering, Prometheus rule tests and configuration checks, workflow lint, backend tests including the Prometheus scrape and seed integration tests. Real image digests, staging smoke, qualification, promotion, rollback drill and alert delivery are **not** done and are not claimed.

## DETI VM Self-Hosted Runner Setup & Activation (`WW-131`, TP07 Model)

> **Public-repository security warning:** Because `Amorim3000/work-wheels` is public, **never** run untrusted pull requests or arbitrary workflows on a persistent runner with Docker socket access. Keep `STAGING_ENABLED` and `DEMO_ENABLED` unset/false until you verify trusted-workflow isolation (GitHub branch/ref restrictions or isolated deployment infrastructure) and human environment reviewers.

### Required GitHub Variables, Environments & Permissions (no secrets committed)

| Setting | Scope | Purpose |
| --- | --- | --- |
| `STAGING_ENABLED` | Repo variable | Set to `true` **only** after the staging runner is isolated and verified. |
| `STAGING_URL` | Repo variable | Public HTTPS origin without path, credentials or trailing slash (e.g. `https://<deti-stage-host>`). |
| `DEMO_ENABLED` | Repo variable | Set to `true` **only** after demo environment reviewers and runner are configured. |
| `DEMO_URL` | Repo variable | Public HTTPS origin for the isolated demo environment. |
| Environment `staging` | GitHub Environment | Restricts deployment secrets/vars to `main` pushes. |
| Environment `demo` | GitHub Environment | Require **human reviewer approval** before promotion executes. |
| `K6_BEARER_TOKENS` | Repo/Env secret | Optional synthetic EMPLOYEE tokens for `load-test.yml` (`booking-flow` / `slo1-booking`, origin-restricted). |
| `K6_EMPLOYEE_TOKENS` | Repo/Env secret | Optional synthetic EMPLOYEE tokens for `load-test.yml` (`slo5-dashboards`: `GET /api/v1/me/mobility`). |
| `K6_CLIENT_MANAGER_TOKENS` | Repo/Env secret | Optional synthetic CLIENT_MANAGER tokens for `load-test.yml` (`slo5-dashboards`: `GET /api/v1/business-kpis`). |

### Host Provisioning Checklist (DETI VM `deti-tqs-05.ua.pt`)

1. **System prerequisites:** Docker + Compose v2, `jq`, `curl`, `flock`, `openssl`, `python3`, NTP clock sync (`timedatectl status`), ≥ 20 GiB free disk, outbound HTTPS (443) to `github.com`, `api.github.com`, `ghcr.io`, and `objects.githubusercontent.com` (no inbound SSH from Actions required).
2. **Firewall & TLS reverse proxy:** Expose only `80/443` publicly via reverse proxy (Caddy/Nginx with TLS) forwarding `STAGING_URL` → `127.0.0.1:3101` and `DEMO_URL` → `127.0.0.1:3102`. Keep ports `5432`, `1883`, `8080`, `8081`, `9000`, `1025`, `8025`, `9090`, `3100` unpublished. Protect Grafana (`127.0.0.1:3201` / `3202`) behind proxy authentication.
3. **Separate runner users, group & labels (never pass registration tokens inline in saved scripts/logs):**
   - Create two unprivileged users (`ww-stage`, `ww-demo`) plus a shared read-only metadata group (`ww-promote`):
     ```sh
     sudo groupadd -f ww-promote
     sudo useradd -m -s /bin/bash -G docker,ww-promote ww-stage
     sudo useradd -m -s /bin/bash -G docker,ww-promote ww-demo
     sudo install -d -o root     -g root       -m 0755 /var/lib/work-wheels /var/lib/work-wheels/handoff
     sudo install -d -o ww-stage -g ww-promote -m 2750 /var/lib/work-wheels/handoff/stage
     sudo install -d -o root     -g ww-promote -m 2770 /var/lib/work-wheels/shared
     sudo install -d -o ww-stage -g ww-stage   -m 0700 /var/lib/work-wheels/stage
     sudo install -d -o ww-demo  -g ww-demo    -m 0700 /var/lib/work-wheels/demo
     ```
   - Setgid (`2`) on `handoff/stage` (`2750`) and `shared` (`2770`) ensures files created by `ww-stage` and `ww-demo` inherit group `ww-promote` (readable `0640` by the peer runner, never world-readable and never exposing `0700` state or `0600` `.env` files).
   - Generate two registration tokens in GitHub UI (**Settings → Actions → Runners → New self-hosted runner**).
   - Register the **staging** runner as `ww-stage` with labels: `self-hosted,linux,deti-vm,staging` (`sudo ./svc.sh install ww-stage && sudo ./svc.sh start`).
   - Register the **demo** runner as `ww-demo` with labels: `self-hosted,linux,deti-vm,demo` (`sudo ./svc.sh install ww-demo && sudo ./svc.sh start`).
   - Verify runner labels in GitHub UI (**Settings → Actions → Runners**) or via `gh api repos/Amorim3000/work-wheels/actions/runners --jq '.runners[] | {name, status, labels: [.labels[].name]}'` (the local `.runner` dotfile does **not** store labels).
   - Removal: `sudo ./svc.sh stop && sudo ./svc.sh uninstall && ./config.sh remove` using a fresh removal token.
4. **Environment files & non-secret isolation metadata (outside Git, mode `0600`):**
   - Pre-create `/etc/work-wheels` (`0755`) and per-environment config directories owned by each runner user (`0700`) so each runner can traverse its own directory for `preflight.sh` and render Alertmanager config while keeping the other user completely out:
     ```sh
     sudo install -d -o root     -g root     -m 0755 /etc/work-wheels
     sudo install -d -o ww-stage -g ww-stage -m 0700 /etc/work-wheels/stage
     sudo install -d -o ww-demo  -g ww-demo  -m 0700 /etc/work-wheels/demo
     ```
   - Copy `app/deploy.env.example` to `/etc/work-wheels/stage.env` (owner `ww-stage:ww-stage`, `0600`) and `/etc/work-wheels/demo.env` (owner `ww-demo:ww-demo`, `0600`) with distinct secrets, single-quoted `'...'` around `AUTHENTIK_BOOTSTRAP_PASSWORD_HASH` (because PBKDF2 hashes contain `$`), ports, Stripe test keys (never placeholder `sk_test_replace-*`, never `WW_BILLING_STUB=true` on `demo`), and `WW_BROKER_PASSWD_FILE` paths (`/etc/work-wheels/stage/passwd`, `/etc/work-wheels/demo/passwd`).
   - Generate Mosquitto passwd files as root (keeps `passwd` at `0600` UID `1883:1883` inside the `0700` `ww-stage`/`ww-demo` directory):
     ```sh
     sudo app/deploy/broker-auth.sh /etc/work-wheels/stage.env /etc/work-wheels/stage/passwd
     sudo app/deploy/broker-auth.sh /etc/work-wheels/demo.env  /etc/work-wheels/demo/passwd
     ```
   - Export non-secret isolation metadata (ports + SHA-256 secret fingerprints, zero plaintext secrets) into `shared/` (`2770 root:ww-promote`) for cross-runner checks:
     ```sh
     sudo -u ww-stage app/deploy/export-env-meta.sh /etc/work-wheels/stage.env /var/lib/work-wheels/shared/stage.meta.json
     sudo -u ww-demo  app/deploy/export-env-meta.sh /etc/work-wheels/demo.env  /var/lib/work-wheels/shared/demo.meta.json
     ```
   - If `WW_MONITORING_ENABLED=true`, render Alertmanager config as the environment's runner user (never root):
     ```sh
     sudo -u ww-stage app/deploy/render-alertmanager.sh /etc/work-wheels/stage.env /etc/work-wheels/stage/alertmanager.yml
     ```
   - Run read-only host check (comparing against peer `.meta.json`, never peer `.env`; optionally pass a `gh api` runners JSON as 5th argument to check labels):
     ```sh
     sudo -u ww-stage app/deploy/vm-readiness.sh stage /etc/work-wheels/stage.env /var/lib/work-wheels/shared/demo.meta.json /home/ww-stage/actions-runner/.runner
     ```
   - *Single-environment fallback (PO decision, 21 Dec):* If only staging is provisioned to protect delivery timelines, omit `ww-demo` / `demo.env` and record promotion & handoff steps as `NOT_RUN`.
5. **Qualification, remote E2E, k6 adapter & SLOs:**
   - Remote smoke (checks JSON/HTML/OIDC + `/actuator/prometheus` not exposed): `app/deploy/smoke.sh "$STAGING_URL"`
   - Opt-in deployed Playwright journey (full booking→trip→deposit→return→cross-tenant→WW-89 check; resolves JUnit path absolutely). On a fresh seeded database where `DevSeeder` created `Rehabilitation` before vehicles were allocated, first enable a non-zero department quota as `rui.tavares` (`PUT /api/v1/departments/<dept-id>/quota` `{"quota": 10}`). Provide `WW_REMOTE_FOREIGN_HUB_ID` pointing to a **real hub UUID from another organization** to prove cross-tenant denial (when omitted, cross-tenant is reported `NOT_RUN`):
     ```sh
     WW_REMOTE_ALLOWED_ORIGINS="$STAGING_URL" WW_REMOTE_EXPECTED_SHA="<40-hex>" \
       WW_REMOTE_USER="<synthetic-user>" WW_REMOTE_PASSWORD="<synthetic-pass>" \
       WW_REMOTE_FOREIGN_HUB_ID="<real-foreign-org-hub-uuid>" \
       app/deploy/remote-e2e.sh "$STAGING_URL" /tmp/remote-candidate-junit.xml
     ```
   - Optional 3rd client org for `k6-booking-flow.js` `MIN_ORGS=3` (no token reuse):
     ```sh
     python3 app/deploy/prepare-load-fixture.py --dry-run
     WW_OPERATOR_TOKEN="<operator-token>" python3 app/deploy/prepare-load-fixture.py --base-url "$STAGING_URL" --check
     ```
   - k6 → adapter → strict SLO evaluator (capture the **real k6 exit code**, evaluate each normalized file individually, and pass a consolidated 8-SLO file to `--mode qualify`; SLO2 confirmed on `GET /api/v1/availability` by PO on 2026-12-21):
     ```sh
     # SLO1 (booking flow counters — preserve real exit code)
     set +e
     BASE_URL="$STAGING_URL" TOKENS="$K6_TOKENS" k6 run --summary-export=k6-slo1.json app/deploy/k6-slo1-booking.js
     rc_slo1=$?
     set -e
     python3 app/deploy/k6-adapter.py --summary k6-slo1.json --scenario slo1-booking \
       --sha "<40-hex>" --origin "$STAGING_URL" --environment reference --vus 50 --duration-s 300 \
       --exit-code "$rc_slo1" --out slo1-input.json
     python3 app/deploy/slo-runner.py --input slo1-input.json --mode exploratory --strict --out slo1-report.json

     # SLO5 (personal /api/v1/me/mobility as EMPLOYEE + /api/v1/business-kpis as CLIENT_MANAGER)
     set +e
     BASE_URL="$STAGING_URL" EMPLOYEE_TOKENS="$EMP_TOK" CLIENT_MANAGER_TOKENS="$CM_TOK" \
       k6 run --summary-export=k6-slo5.json app/deploy/k6-slo5-dashboards.js
     rc_slo5=$?
     set -e
     python3 app/deploy/k6-adapter.py --summary k6-slo5.json --scenario slo5-dashboards \
       --sha "<40-hex>" --origin "$STAGING_URL" --environment reference --vus 25 --duration-s 180 \
       --exit-code "$rc_slo5" --out slo5-input.json
     python3 app/deploy/slo-runner.py --input slo5-input.json --mode exploratory --strict --out slo5-report.json

     # Final release qualification over the consolidated 8-SLO payload:
     python3 app/deploy/slo-runner.py --input slo-all-input.json --mode qualify --out slo-report.json
     ```
   - Record staging qualification (`scope: "final"` requires `smoke`, `security`, `e2e` and `slo` all `PASS` with `evidence` and `executed_at`):
     ```sh
     WW_HANDOFF_DIR=/var/lib/work-wheels/handoff/stage app/deploy/qualify.sh stage release-manifest.json qualification.json
     ```
6. **Safe isolated database recovery (never `--clean` over a live DB):**
   When `deploy.sh` refuses automatic rollback because Flyway moved past the qualified version, restore into a **separate disposable recovery DB**, validate integrity and schema version, and cut over only under explicit human decision:
   ```sh
   DUMP=/var/lib/work-wheels/stage/backups/<verified>.dump
   RESTORE_PROJECT=work-wheels-restore-verify   # distinct from work-wheels-stage / work-wheels-demo
   # 1) Verify dump checksum/TOC first
   pg_restore --list "$DUMP" > /dev/null
   # 2) Start a fresh isolated PostgreSQL container (separate volume, no ports published)
   docker run -d --name "$RESTORE_PROJECT-db" -e POSTGRES_DB=workwheels_restore -e POSTGRES_USER=workwheels -e POSTGRES_PASSWORD="<disposable-pass>" postgres:18-alpine
   # 3) Wait until healthy, then restore into the FRESH empty database
   docker exec -i "$RESTORE_PROJECT-db" pg_restore -U workwheels -d workwheels_restore --exit-on-error --no-owner < "$DUMP"
   # 4) Verify Flyway schema version & row counts before any human cutover
   docker exec "$RESTORE_PROJECT-db" psql -U workwheels -d workwheels_restore -c "SELECT max(version::int), bool_and(success) FROM flyway_schema_history;"
   # 5) Clean up disposable verification container when finished (or promote under human maintenance window)
   docker rm -f "$RESTORE_PROJECT-db"
   ```
7. **Staging-only broker outage & recovery drill (never run on `demo`):**
   ```sh
   docker compose -p work-wheels-stage stop broker
   # Confirm TelemetryBrokerDisconnected fires in Prometheus/Alertmanager and Loki shows {service="backend"} reconnect attempts
   docker compose -p work-wheels-stage start broker
   # Confirm telemetry_mqtt_subscribed returns to 1 and TelemetryBrokerDisconnected resolves automatically
   ```
8. **Repository labels (separate from runner labels; human-executed only):**
   ```sh
   python3 .github/labels/sync.py --offline
   python3 .github/labels/sync.py          # read-only preview
   python3 .github/labels/sync.py --apply  # creates missing labels only; never edits/deletes
   ```

### Troubleshooting Checklist (Common VM Issues)

| Symptom | Likely cause | Check / Remediation |
| --- | --- | --- |
| `Permission denied` on `handoff/stage` or `*.meta.json` | User missing `ww-promote` group or missing setgid bit | Verify `id ww-demo`, `handoff/stage` is `2750` (`ww-stage:ww-promote`), `shared/` is `2770` (`root:ww-promote`), files are `0640` with group `ww-promote`; re-run `export-env-meta.sh`. |
| Runner stays offline / job queued | Service stopped or wrong labels | `sudo ./svc.sh status`; verify labels in GitHub UI (**Settings → Actions → Runners**) or `gh api repos/Amorim3000/work-wheels/actions/runners` (`.runner` does not store labels); check outbound HTTPS 443. |
| GHCR `unauthorized` on pull | Token lacks `packages: read` or expired | Confirm `delivery.yml`/`promote.yml` job `permissions: packages: read`; never persist personal tokens on host. |
| OIDC redirect mismatch / 400 | `WW_PUBLIC_URL` differs from proxy origin | Verify `WW_PUBLIC_URL` matches HTTPS origin with no trailing slash or path. |
| TLS / browser certificate warning | Proxy cert missing or expired | Check reverse proxy logs & cert renewal timer; verify port 443 forwards to `127.0.0.1:3101/3102`. |
| MQTT `TelemetryBrokerDisconnected` | Missing/unreadable passwd file or wrong UID | Re-run `broker-auth.sh`; ensure passwd file is `0600` owned by UID `1883`. |
| `Automatic rollback refused: V>want` | Failed release ran a newer Flyway migration | Do NOT downgrade images; use isolated recovery procedure in step 6 above. |
| `STRIPE_SECRET_KEY holds a placeholder` | Template value left in `.env` | Replace with real Stripe test key (`sk_test_*`) or remove for non-payment checks. |

### Ordered Operator Checklist (`H01–H06`)

- **H01:** Human review & merge WW-131 PR; confirm trusted `main` run builds 3 GHCR images by digest, Trivy scans, SBOMs, `release-manifest.json`, and explicit `NOT_RUN` staging status while disabled.
- **H02:** Verify public-repo trust boundary, VM capacity, isolated identities, environment reviewers (`demo`), DNS/TLS, firewall and outbound HTTPS; register runners only after isolation is confirmed.
- **H03:** Provision `/etc/work-wheels/{stage,demo}.env`, broker passwd files, Alertmanager config, synthetic data and test-mode Stripe key; run `vm-readiness.sh`; set `STAGING_ENABLED=true`.
- **H04:** Trigger trusted `main` push (or compliant rerun); confirm deployed digests match `release-manifest.json` and `smoke.sh` passes.
- **H05:** Execute `remote-e2e.sh`, 8-SLO checks (`slo-runner.py`), and isolated staging broker-outage/recovery drill; record evidence with `qualify.sh`.
- **H06:** Obtain human `demo` approval, run `promote.yml` for identical digests, verify public reachability for the lecturer, and hand links to QA and PO.
