# Feature Specification: WW-77 Continuous delivery and representative data (P0-F)

**Jira:** WW-77 | **Branch:** WW-77-delivery-seed (stacked on WW-25-i2-core-integration, PR #43) | **Quality Manual:** D3, D4

## Scope
Repo-side work possible without a VM: delivery workflow, deployment compose overlay, idempotent synthetic data loader, README bookmarks.
Out of scope (blocked by a human): VM, credentials, self-hosted runner, network/DNS/TLS, secrets, observability.

## User stories and acceptance criteria

### 1. Images are built once, pushed by commit and scanned (verifiable now, on first run on `main`)
- **Given** a push to `main`, **When** the CI run on that commit passes its quality gate and the delivery jobs run, **Then** backend, frontend and simulator are built once with Buildx and pushed to GHCR tagged `sha-<commit>`, and their digests appear in the job summary.
- **Given** the pushed images, **When** the scan job runs, **Then** Trivy scans each by digest with the same settings as `image-scan.yml` (HIGH/CRITICAL, fixable) and the deploy job needs it to pass.
- Verifiable now: workflow passes actionlint, actions pinned to commit SHAs, least-privilege permissions. Full run: only after merge to `main` (the workflow triggers on push to `main`).

### 2. Staging deploy is by digest and skipped until enabled (verifiable now: skip; human-blocked: real deploy)
- **Given** `vars.STAGING_ENABLED` is not `true`, **When** the workflow runs, **Then** `deploy-staging` is skipped, not failed.
- **Given** `STAGING_ENABLED=true`, a runner labelled `staging` and `/etc/work-wheels/staging.env`, **When** the workflow runs, **Then** compose deploys the three images by digest and `make smoke SMOKE_URL=$STAGING_URL` passes. HUMAN-BLOCKED.

### 3. Deployment overlay (verifiable now)
- **Given** `app/compose.yml` and `app/compose.deploy.yml` plus the three `WW_*_IMAGE` digests, **When** `docker compose config` runs, **Then** it renders with no `build` section, images by digest, backend and frontend without `--profile app`.
- **Given** the backend starts, **Then** Flyway applies the migrations (existing behaviour). Secrets live in an env file outside Git; `app/deploy.env.example` holds placeholders only.

### 4. Representative synthetic data (verifiable now)
- **Given** an empty database and `WW_SYNTHETIC_DATA_ENABLED=true`, **When** the backend starts, **Then** 3 organizations, 6 departments and 100 vehicles (`bike-001`..`bike-100`, 4 hubs as vehicle attribute `hub_id`) exist.
- **Given** the dataset was loaded, **When** the loader runs again, **Then** row counts do not change (idempotent).
- **Given** the same seed, **Then** the generated dataset is identical; a different seed gives a different allocation.

### 5. Project bookmarks (verifiable now)
- **Given** the README, **Then** a "Project bookmarks" section lists the deployed URLs as clearly marked PENDING placeholders.

## Decisions and gaps
- Vehicle count is 100: simulator default is 3 (`FLEET_COUNT`, compose), SLO3 assumes 100 simulated vehicles, SLO2 and slo-and-load.md assume 60 vehicles. 100 covers both (60 is a subset). Conflict to be settled by the team in the Product Specification.
- Hubs: no hub domain or table exists; telemetry only carries a `hub_id` string. Not invented: hubs are only a vehicle attribute.
- Historical bookings (10 000 in the load-test assumption): no booking domain; not seeded.
- Loader is opt-in and independent of Authentik; `DevSeeder` (personas) is unchanged. Dataset reuses its fixed organization and department ids.
- Departments: the dev seed plus migration V4 give 5; one added ("Research Logistics", Universidade de Aveiro) to reach 6.
