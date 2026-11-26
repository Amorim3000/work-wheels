# Delivery: gate, vulnerability policy and rollback

Workflow: `.github/workflows/delivery.yml` (WW-77, D3/D4). Staging deploy is human-enabled (`STAGING_ENABLED`) and not yet provisioned.

## Dependency on the validation of `main`

Delivery runs on `workflow_run` of the **CI** workflow for `main`. The `gate` job refuses to continue unless CI concluded `success` on that exact commit, and every later job builds, scans and deploys that commit (`needs.gate.outputs.sha`), never a newer `main`. A manual run is accepted only from `main` and only if CI already succeeded on its commit.

## Vulnerability policy

Each image is scanned **by digest** after the push and before any deploy: Trivy, HIGH and CRITICAL with a fix available (`ignore-unfixed`), exit 1 on a finding. The deploy job needs the scan job. Per the [quality manual](../qa/quality-manual.md) §3.4, a finding is fixed or formally accepted before the next merge; there is no ignore file, so an accepted risk needs a human decision recorded in the PR before one is added. The sha-tagged image exists in GHCR before the scan finishes, but only digests that passed the scan are deployed.

## Rollback

- Every deploy uses digests. After a successful smoke test the three digests are written to `/etc/work-wheels/last-good.env` on the VM.
- If pull, start, healthcheck or smoke fails, the job redeploys the digests in `last-good.env` and still ends **failed**, so a rolled-back release is never reported as delivered.
- Manual rollback: put older digests (see the job summary of an earlier run) in the environment and run the same `docker compose ... up -d --wait --no-build`.
- **Limit:** Flyway migrations are forward-only. Rolling back the backend image does not undo schema changes, so every migration must stay compatible with the previous release (add first, remove later). A migration that breaks the previous release needs a restore from backup, which is not provisioned yet.
- Not verified end to end: no staging VM exists, so the rollback step has only been linted (actionlint), not executed.
