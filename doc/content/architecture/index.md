# System architecture

The architecture of Work Wheels was designed in [WW-21](https://work-wheels-tqs.atlassian.net/browse/WW-21) and integrated into `main` through [architecture PR #22](https://github.com/Amorim3000/work-wheels/pull/22). This section publishes the **approved architecture**, not a claim that every component has been implemented.

![Work Wheels system architecture](architecture.png)

[Open the vector architecture diagram](architecture.svg)

## Architectural approach

**Modular monolith:** one Spring Boot application running business modules behind explicit `api` boundaries, with a separate React client and a replaceable telemetry simulator. Everything is designed to run in Docker Compose on the course VM.

The architectural source of truth is the [ADR register](decisions/index.md). All seven decisions are marked **Accepted** in the merged architecture. An accepted decision is not evidence that its implementation is complete.

## Main building blocks

| Component | Design responsibility |
| --- | --- |
| React web client | Role-based interface for the four personas |
| Authentik | OpenID Connect identity provider |
| Spring Boot API | REST endpoints, token checks and business modules |
| PostgreSQL / TimescaleDB | Operational state and telemetry history |
| Mosquitto + simulator | External telemetry messages through an MQTT adapter |
| Payment gateway | Replaceable billing adapter with a simulated implementation first |
| Prometheus + Grafana | Metrics and operational dashboards |

For the full contract, test approach and boundaries, see [components and module dependencies](components.md).

## Architecture decisions

The approved seven ADRs cover:

- [Modular monolith](decisions/0001-modular-monolith.md) and [multi-tenancy](decisions/0002-multi-tenancy.md)
- [Concurrent booking safety](decisions/0003-booking-consistency.md) and [OIDC with Authentik](decisions/0004-authentik.md)
- [TimescaleDB for history](decisions/0005-telemetry-history-store.md), [simulator integration via MQTT](decisions/0006-simulator-integration.md) and [department billing](decisions/0007-charges-billed-to-departments.md)

## Implemented versus designed

The initial walking skeleton provides a Spring Boot status/health endpoint, a React placeholder, a separate synthetic telemetry **publisher** and CI jobs. It does **not** implement the eight domain modules, PostgreSQL repositories, OIDC, the MQTT consumer, booking, billing or production monitoring yet. See the [implementation-gap register](implementation-gaps.md) and the [QA evidence](../qa/index.md).

## Source preservation

The original diagram is migrated without binary changes from `docs/architecture/`; all seven ADRs in this documentation are copied from the architecture merged to `main`, preserving their accepted statuses and decisions. The documentation restructure is tracked separately from the architecture work.
