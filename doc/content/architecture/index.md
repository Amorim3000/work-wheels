# System architecture

The architecture of Work Wheels was designed in [WW-21](https://work-wheels-tqs.atlassian.net/browse/WW-21) and integrated into `main` through [architecture PR #22](https://github.com/Amorim3000/work-wheels/pull/22). This section publishes the **approved architecture**, not a claim that every component has been implemented.

![Work Wheels system architecture](architecture.png)

[Open the vector architecture diagram](architecture.svg) · The diagram was redrawn in [WW-54](https://work-wheels-tqs.atlassian.net/browse/WW-54): see the [audit](audit.md) for what was wrong and the [technology rationale](technology-rationale.md) for what each component does and whether the MVP needs it. Border styles show what exists on `main`, what is only designed and what is optional.

## Architectural approach

**Modular monolith:** one Spring Boot application running business modules behind explicit `api` boundaries, with a separate React client and a replaceable telemetry simulator. Everything is designed to run in Docker Compose on the course VM.

The architectural source of truth is the [ADR register](decisions/index.md). All seven decisions are marked **Accepted** in the merged architecture. An accepted decision is not evidence that its implementation is complete.

## Main building blocks

| Component | Design responsibility |
| --- | --- |
| React web client | Role-based interface for the four personas |
| Authentik | OpenID Connect identity provider |
| Spring Boot API | REST endpoints, token checks and business modules |
| PostgreSQL (TimescaleDB extension planned) | Operational state, latest vehicle state and telemetry history; one instance, no extra service |
| Mosquitto + simulator | External telemetry messages through an MQTT adapter |
| Payment integration (deferred) | Stripe test mode called directly by `billing` when the payment story is developed; no gateway port or simulated gateway ([ADR 0019](decisions/0019-defer-payment-integration.md)) |
| Prometheus (planned) | Application metrics for the technical KPIs; see [ADR 0008](decisions/0008-observability-scope.md) |
| Grafana (optional) | Dashboards over Prometheus only; a valued practice, not a core requirement |

For the full contract, test approach and boundaries, see [components and module dependencies](components.md).

## Architecture decisions

The approved seven ADRs cover:

- [Modular monolith](decisions/0001-modular-monolith.md) and [multi-tenancy](decisions/0002-multi-tenancy.md)
- [Concurrent booking safety](decisions/0003-booking-consistency.md) and [OIDC with Authentik](decisions/0004-authentik.md)
- [TimescaleDB for history](decisions/0005-telemetry-history-store.md), [simulator integration via MQTT](decisions/0006-simulator-integration.md) and [department billing](decisions/0007-charges-billed-to-departments.md), with the payment integration [deferred](decisions/0019-defer-payment-integration.md)

## Implemented versus designed

The initial walking skeleton provides a Spring Boot status/health endpoint, a React placeholder, a separate synthetic telemetry **publisher** and CI jobs. It does **not** implement the eight domain modules, PostgreSQL repositories, OIDC, the MQTT consumer, booking, billing or production monitoring yet. See the [implementation-gap register](implementation-gaps.md) and the [QA evidence](../qa/index.md).

## Source preservation

The diagram merged in PR #22 was replaced in WW-54 (see the [audit](audit.md); it remains in Git history). All seven ADRs in this documentation are copied from the architecture merged to `main`, preserving their accepted statuses and decisions. The documentation restructure is tracked separately from the architecture work.
