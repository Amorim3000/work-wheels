# Delivery: gate, vulnerability policy and rollback

Workflow: the `delivery-*` jobs of `.github/workflows/ci.yml` (WW-77, D3/D4). Staging deploy is human-enabled (`STAGING_ENABLED`) and not yet provisioned.

## Dependency on the validation of `main`

Delivery is part of the **CI** workflow, not a separate one: `delivery-build` has `needs: quality-gate` and runs only on a push to `main`, so it starts only when every CI job (Sonar included) succeeded in the same run. It builds, scans and deploys `github.sha`, the commit that run validated, never a newer `main`. There is no `workflow_run` trigger (zizmor `dangerous-triggers`, HIGH: it runs with write permissions and secrets in the context of a workflow another event started) and no manual dispatch; to retry, re-run the failed delivery job from that run. A running `main` run is not cancelled by a newer push (`cancel-in-progress` is off for `main`), so a deploy is not interrupted halfway. GitHub keeps only one *pending* run per concurrency group, so with several quick pushes an older pending run can be replaced by the newest one: a skipped intermediate commit is never delivered, the newest validated one is.

## Vulnerability policy

Each image is scanned **by digest** after the push and before any deploy: Trivy, HIGH and CRITICAL **including findings without a fix** (no `ignore-unfixed`), exit 1 on a finding; same policy as the `Security scan` job. The deploy job needs the scan job. Per the [quality manual](../qa/quality-manual.md) §3.4, a finding is fixed or formally accepted before the next merge; a finding without a fix is accepted only by an entry in `.trivyignore.yaml` (reason, owner, expiry) added in a reviewed PR, which the image scans also read. The sha-tagged image exists in GHCR before the scan finishes, but only digests that passed the scan are deployed.

## Rollback

- Every deploy uses digests. After a successful smoke test the three digests are written to `/etc/work-wheels/last-good.env` on the VM.
- If pull, start, healthcheck or smoke fails, the job redeploys the digests in `last-good.env` and still ends **failed**, so a rolled-back release is never reported as delivered.
- Manual rollback: put older digests (see the job summary of an earlier run) in the environment and run the same `docker compose ... up -d --wait --no-build`.
- **Limit:** Flyway migrations are forward-only. Rolling back the backend image does not undo schema changes, so every migration must stay compatible with the previous release (add first, remove later). A migration that breaks the previous release needs a restore from backup, which is not provisioned yet.
- Not verified end to end: no staging VM exists, so the rollback step has only been linted (actionlint), not executed.

## ADR 0015 alignment (not met yet: staging is not operational)

The pipeline only builds, scans and deploys; the VM hardening of [ADR 0015](../architecture/decisions/0015-vm-deployment-hardening.md) is not in the compose overlay and has to exist before any real deployment:

- **Broker authentication:** `app/mosquitto/mosquitto.conf` still has `allow_anonymous true` (bound to `127.0.0.1`). ADR 0015 requires the `ww-telemetry-pub` / `ww-telemetry-sub` users with topic ACLs on the VM.
- **HTTPS entry point:** nginx TLS in front of the frontend port is human-provisioned (`WW_PUBLIC_URL`); the session cookie is `Secure` by default.
- **Secrets:** only in `/etc/work-wheels/staging.env` (mode 600) on the VM and in GitHub Secrets; the repository holds placeholders. The delivery jobs use the job `GITHUB_TOKEN` (`packages: write` only in `delivery-build`, `packages: read` elsewhere) and the runner logs out of GHCR at the end. `WW_SEED_ENABLED` and `WW_DEMO_DATA=demo` create demo personas: use the bare-install values on a shared host.
- **One PostgreSQL server for both databases** is not applied: the Authentik database stays a separate container.
