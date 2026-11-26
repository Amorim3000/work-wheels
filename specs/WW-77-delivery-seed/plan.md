# Plan: WW-77

- `fleet.api.FleetApi.registerIfAbsent` (idempotent by identifier) implemented in `VehicleService`; `Vehicle.allocatedTo` in the pure domain. Other modules still reach fleet only via `fleet.api` (ArchitectureTest).
- `organization.SyntheticDataset`: pure, deterministic (seeded `java.util.Random`). `organization.SyntheticDataLoader`: `ApplicationRunner`, `work-wheels.seed.synthetic.enabled`; `INSERT ... ON CONFLICT DO NOTHING` for organizations and departments, `registerIfAbsent` for vehicles.
- `delivery-*` jobs in `.github/workflows/ci.yml` (no separate workflow, no `workflow_run`: zizmor dangerous-triggers): delivery-build (`needs: quality-gate`, main push only; 3 Buildx builds, digests as outputs and summary) -> delivery-scan (matrix, Trivy by digest, no ignore-unfixed, `.trivyignore.yaml`) -> delivery-staging (self-hosted `staging`, gated by `vars.STAGING_ENABLED`, compose by digest, `make smoke SMOKE_URL`).
- `app/compose.deploy.yml` overlay (`!reset` build and profiles), `app/deploy.env.example`, Makefile `SMOKE_URL`.
- Verification: `make test`, `make integration` (Testcontainers), actionlint, `docker compose config`.
