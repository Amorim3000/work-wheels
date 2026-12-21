# Architecture-to-implementation gap register

> **Historical document:** This register captured the initial walking-skeleton gaps (I2/I3) and is preserved for historical traceability. For the current delivery state and merged features (`WW-28`, `WW-29`, `WW-30`, `WW-87`, `WW-88`, `WW-89`, `WW-90`, `WW-118`, `WW-131`), see `docs/evidence/final/README.md` and the per-feature specs under `specs/`.

The ADRs in the [register](decisions/index.md) are accepted, but architecture decisions and implemented capabilities are distinct. The table below helps reviewers see what the walking skeleton provides and what still needs coding and evidence.

| Decision / subsystem | Implemented in skeleton | Next proof required |
| --- | --- | --- |
| ADR 0001 — modular monolith | `fleet` and `telemetry` modules with ArchUnit rules (domain free of Spring/JPA, other modules only via `api`) | The other six modules and their boundary tests |
| ADR 0002 — multi-tenancy | `vehicle.organization_id` with client-manager isolation on the vehicle list and read (integration tests, two synthetic organizations) | Allocation of vehicles to organizations (US01) and isolation tests for the other tenant-owned entities |
| ADR 0016 — API conventions and tenant isolation | RFC 9457 `application/problem+json` with a stable `code` on every error; springdoc OpenAPI and Swagger UI (public by the 2026-11-27 amendment, internal helper routes hidden); PostgreSQL row-level security on `vehicle` and `vehicle_attribute` (V7) with a transaction-bound tenant scope, tested as a non-superuser role (`TenantIsolationIT`) | Row-level security policies for each new tenant-owned table; a caller-scoped telemetry read; app role provisioning in the VM deployment (ADR 0015); limits in the ADR addendum |
| ADR 0003 — booking consistency | No booking engine or persistence | PostgreSQL exclusion constraint and concurrent booking tests |
| ADR 0004 — Authentik, refined by ADR 0014 | Pinned local Authentik stack and blueprint; JWT resource server for machine clients; backend-for-frontend browser sign-in (confidential client, server-side tokens, session and CSRF cookies); memberships per subject and role in PostgreSQL with several roles per identity; a real Authentik token was used against the running stack (see `docs/reports/2026-11-19/ww-59/compose-e2e.md`) | Registration by organization e-mail domain (out of the MVP, product-owner decision of 2026-12-14, WW-85; the text of ADR 0014 waits for its amendment); disabling accounts and changing roles from the product; production-like deployment (HTTPS, real SMTP, secret management for `WW_OIDC_CLIENT_SECRET`) |
| ADR 0005 — telemetry history | MQTT consumer and PostgreSQL latest state ([WW-59](telemetry-contract.md)) | TimescaleDB history adapter (not implemented) |
| ADR 0006 — simulator/MQTT | Independent simulator, versioned schema v1, consumer behind a port, Mosquitto integration tests ([WW-59](telemetry-contract.md)) | Maintenance tickets from faults (US08); in-memory replay source if another team's simulator arrives |
| ADR 0013 — availability, faults, maintenance | `active` flag (new vehicles inactive, independent of state); blocking vs cosmetic fault codes, with unknown codes blocking (code table approved by the PO 2026-11-27, see [telemetry contract](telemetry-contract.md)) | "Inactive is never offered" and reassignment of bookings (WW-29, WW-30; activation and history delivered by WW-91, in review); tickets, SLA, reassignment, staleness, KPIs |
| ADR 0007, 0019, 0020 — department billing | No billing flow | Ledger and Stripe test-mode calls made directly when the payment story is developed (no `PaymentGateway` port, ADR 0019); trip activated only after an accepted deposit hold, `PAYMENT_REFUSED` and `PENDING` handling (ADR 0020); idempotent retry and timeout tests against a Stripe HTTP stub or test mode |
| Observability | No running monitoring stack | Prometheus/Grafana, alerts and test evidence |
| Deployment | Compose and CI scaffolding | Verified VM deployment pipeline and rollback strategy |

## Review expectations

Every implemented story should reference its [Jira issue and Xray Test](../development/traceability.md), relevant ADR(s) and evidence in the [QA checklist](../qa/index.md). Record build/run URLs and real results; do not treat a successful skeleton build as functionality acceptance.

## Architecture provenance

The architecture was merged on 16 November 2026 in [PR #22](https://github.com/Amorim3000/work-wheels/pull/22). The documentation restructure preserves its source ADRs and existing diagram assets; any future revisions should be visible in a separate review.
