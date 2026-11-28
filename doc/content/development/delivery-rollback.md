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

- **Trust.** `delivery.yml` has only a `workflow_call` trigger. It checks that the caller is a push to `main`, that `source_sha`, run id and attempt equal the calling run, then downloads the `quality-passport` artifact of the same run and verifies it with `app/deploy/verify-passport.sh` (repository, SHA, run, attempt, push to main, `eligibility.merge`, every merge-required check `PASS` or explicit `N/A` with a reason). A missing or failing Passport means no image is built. There is no `workflow_run` trigger, no manual ref and no pull-request path (zizmor `dangerous-triggers`). A `main` run is never cancelled by a newer push; GitHub keeps one *pending* run per concurrency group, so an older pending run can be replaced by the newest validated one.
- **Build once.** Each of backend, frontend and simulator is built once with Buildx, pushed to GHCR with the discovery tag `sha-<commit>`, with its native SBOM and provenance attached. Deployment never uses the tag: only digests.
- **Scan by digest.** Trivy, HIGH and CRITICAL **including findings without a fix**; an accepted exception exists only as an entry in `.trivyignore.yaml` (reason, owner, expiry) added in a reviewed PR. An SPDX SBOM per image is stored as an artifact. A failed scan fails the job and no manifest is written. `image-scan.yml` remains the preventive PR/weekly scan and is not release evidence.
- **Manifest.** `release-manifest.json` (schema 1) holds repository, `source_sha`, validation run, `flyway_latest`, the three `image@digest` pairs and the scan result. `app/deploy/validate-manifest.sh` rejects a tag instead of a digest, an image outside `ghcr.io/<owner>/work-wheels-<service>`, a missing service, a failed scan and a wrong SHA, and prints the manifest's SHA-256, which the qualification record binds to.
- **Attestations.** GitHub artifact attestations are not claimed: they need a plan this private repository may not have. Provenance is the Buildx provenance plus the digest and run links above.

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

`WW_SYNTHETIC_DATA_ENABLED=true` loads profile `synthetic-inventory-100` at backend start: 3 organisations, 6 departments, 4 hub labels (a vehicle attribute: no hub entity exists) and 100 vehicles (`bike-001`…), deterministic for seed 77, idempotent. It never overwrites: an organisation or department id holding other content (including a different default flag), a vehicle owned by another organisation, or an existing vehicle whose type or attributes differ, aborts the start. Each organisation gets exactly one V8 default department (Fleet Operations, Mobility & Facilities, Campus Mobility: the same defaults as the development seed, which shares these ids), so invited users have a department to land in and the two seeds can run against one database in either order. The startup log prints the manifest (counts and SHA-256 of the generated vehicles). Run one backend instance when seeding (the overlay runs one). Off by default; never enable it on a real data set.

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
