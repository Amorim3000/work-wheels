# Architecture-to-implementation gap register

The seven ADRs are **accepted**, but architecture decisions and implemented capabilities are distinct. The table below helps reviewers see what the walking skeleton provides and what still needs coding and evidence.

| Decision / subsystem | Implemented in skeleton | Next proof required |
| --- | --- | --- |
| ADR 0001 — modular monolith | Spring Boot application and status controller only | Eight modules with dependency boundaries; ArchUnit tests |
| ADR 0002 — multi-tenancy | No tenant-owned persistence | Two-organization isolation integration tests |
| ADR 0003 — booking consistency | No booking engine or persistence | PostgreSQL exclusion constraint and concurrent booking tests |
| ADR 0004 — Authentik | No OIDC integration | Pinned Authentik stack, blueprint, API access-control tests |
| ADR 0005 — telemetry history | Only simulator publishing exists | MQTT consumer, PostgreSQL latest state, TimescaleDB adapter |
| ADR 0006 — simulator/MQTT | Independent MQTT simulator and local broker configuration | Versioned schema, consumer, fake source, integration tests |
| ADR 0007 — department billing | No billing flow | Payment gateway port, idempotent sandbox charge tests |
| Observability | No running monitoring stack | Prometheus/Grafana, alerts and test evidence |
| Deployment | Compose and CI scaffolding | Verified VM deployment pipeline and rollback strategy |

## Review expectations

Every implemented story should reference its [Jira issue and Xray Test](../development/traceability.md), relevant ADR(s) and evidence in the [QA checklist](../qa/index.md). Record build/run URLs and real results; do not treat a successful skeleton build as functionality acceptance.

## Architecture provenance

The architecture was merged on 16 November 2026 in [PR #22](https://github.com/Amorim3000/work-wheels/pull/22). The documentation restructure preserves its source ADRs and existing diagram assets; any future revisions should be visible in a separate review.
