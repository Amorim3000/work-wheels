# Components, modules and boundaries

This page expands the [system architecture](index.md) approved in [WW-21](https://work-wheels-tqs.atlassian.net/browse/WW-21). The table describes the **intended architecture**; the test columns are planned coverage, not proof of execution.

## Reading the diagram

- Every arrow starts at the component that initiates the call; none is double-headed. A subscription is drawn from subscriber to broker and labelled.
- Border style shows status: solid green = present on `main`; dashed = designed, not implemented; dotted blue = optional or valued extension; solid orange = only in unmerged local commits.
- Components outside Spring Boot run in separate containers; the intended deployment target is the department VM, but no VM deployment is verified.
- Hubs are owned by `organization`; trips (start and end of use) by `booking`.

## Components and test strategy

| Component | Architectural responsibility | Intended verification |
| --- | --- | --- |
| React web application | Role-based UI for the four personas | Playwright, separate E2E workflow |
| Authentik | OIDC sign-in and group-to-role mapping | Test tokens in backend tests; real instance in E2E |
| Spring Boot input layer | REST API and Spring Security JWT verification | API integration tests, Cucumber |
| Business modules | Rules and workflows within eight modules | Unit tests, Cucumber |
| Telemetry adapter | MQTT validation, state updates and history writes | Mosquitto container tests, scripted fake source |
| Persistence adapters | JPA, `TelemetryHistory` | Testcontainers (production-compatible image) |
| PostgreSQL | Tenants, bookings, tickets, charges and latest state | Repository/integration tests |
| TimescaleDB (extension of the PostgreSQL instance) | Historical telemetry and analytics | Integration tests on the same image |
| Mosquitto + simulator | Replaceable telemetry producer and broker | Fake `TelemetrySource` for domain tests |
| Payment integration (deferred, [ADR 0019](decisions/0019-defer-payment-integration.md)) | Stripe test mode, called directly by `billing` when the payment story is developed | Stripe HTTP stub or test mode: success, failure and timeout |
| Prometheus (planned) | Technical metrics (API latency, error rate, telemetry lag) | Deployed smoke checks |
| Grafana (optional) | Dashboards over Prometheus; no database access | Deployed smoke checks |

## Eight backend modules

| Module | Owns | Allowed dependencies |
| --- | --- | --- |
| `iam` | Users, role mappings, tenant context | Shared kernel |
| `organization` | Organizations, departments, hubs, booking rules and quotas | `iam` |
| `fleet` | Vehicles, lifecycle, usage mode and latest telemetry state | `organization` |
| `telemetry` | Simulator adapter, history and analytics | `fleet` (`api` package) |
| `booking` | Availability, bookings, trips and quota enforcement | `fleet`, `organization`, `billing` |
| `maintenance` | Tickets, SLAs, relocation | `fleet`, `booking`, `organization` |
| `billing` | Deposits and overtime charges | Shared kernel |
| `reporting` | Dashboard read models | Public module APIs only; read-only |

## Enforced rules when domain modules exist

1. Modules expose only their `api` packages; internal implementation packages do not become cross-module dependencies.
2. Dependencies follow the table. To react to events from a module that must not be imported directly, use domain events.
3. Domain classes import no Spring, JPA or MQTT types.
4. Tenant-owned database access filters by `organization_id`; only operator roles have cross-organization access.
5. The architecture requires ArchUnit tests and two-tenant repository integration tests. Implemented today for `fleet` and `telemetry`: `ArchitectureTest`, `TelemetryArchitectureTest` and `TenantIsolationIT` (two synthetic organizations). The other modules get theirs with their own stories; do not mark a module's boundary or tenant check green before it exists.

Audit F11 (decided 2026-11-23): `telemetry` calls `fleet.api` directly; `fleet` never imports telemetry types, so the dependency stays one-way.

The original architecture's component and dependency model is preserved here. See [ADR 0001](decisions/0001-modular-monolith.md) and [ADR 0002](decisions/0002-multi-tenancy.md) for the authoritative rationale.
