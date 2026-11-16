# Architecture

Work Wheels uses a Spring Boot **modular monolith**, a React web frontend, PostgreSQL, a telemetry simulator communicating over MQTT and an abstract payment gateway. The diagram and ADRs were created in the architecture branch `WW-21-develop-inicial-arquitecture`.

![System architecture](architecture.png)

[View editable SVG](architecture.svg)

## Modules and boundaries

| Module | Responsibility |
| --- | --- |
| `iam` | Identities, claims and tenant context |
| `organization` | Institutional clients, departments, hubs and quota rules |
| `fleet` | Vehicles, state and latest telemetry |
| `telemetry` | Simulator adapter, history and analytics |
| `booking` | Search, bookings, trips and consistency |
| `maintenance` | Tickets, SLAs and relocation |
| `billing` | Deposits and overtime charges |
| `reporting` | Read-only KPI models |

Domain logic cannot import web, JPA or MQTT components. Dependency boundaries will be enforced through ArchUnit once these modules have actual code.

## Decision status

**Accepted:** [modular monolith](decisions/0001-modular-monolith.md), [shared-schema tenancy](decisions/0002-multi-tenancy.md), [MQTT simulator port](decisions/0006-simulator-integration.md), [department charges](decisions/0007-charges-billed-to-departments.md).

**Proposed:** [booking consistency](decisions/0003-booking-consistency.md), [Authentik](decisions/0004-authentik.md), [telemetry history store](decisions/0005-telemetry-history-store.md). Do not treat these proposals as production configuration.

## Walking skeleton

The first implementation includes a status REST endpoint, a static web shell and an independent MQTT publisher. Persistence, OIDC, telemetry ingestion, billing, booking and dashboards remain future stories.
