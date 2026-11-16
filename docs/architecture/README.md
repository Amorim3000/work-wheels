# Architecture

Work Wheels is a fleet-as-a-service platform: an operator supplies light vehicles and managed services to institutional clients, whose staff book them for work trips ("service pools").

![Architecture](architecture.png)

Editable source: `architecture.svg`. **Status:** the history store (TimescaleDB) and Authentik are still *proposed*; see the ADRs.

## Reading the diagram

- Arrows follow the direction of the request; `(Pull)` means the target polls or scrapes.
- Green boxes are layers of our own code; everything outside the Spring Boot box is a separate container.
- Everything runs in Docker Compose on the department VM; CI/CD deploys it on every merge to `main`.

## Components

| Component | Responsibility | Tested with |
| --- | --- | --- |
| Web application (React) | Role-based UI for the four personas | Playwright (separate workflow) |
| Authentik | OIDC sign-in; groups become roles | Test tokens in unit and integration tests; real instance in E2E |
| Input layer | REST API, JWT validation (Spring Security) | Integration tests, Cucumber |
| Business logic | The eight modules below | Unit tests (pure Java), Cucumber |
| Telemetry layer | MQTT adapter, validation, vehicle state update, history writes | Integration tests with a Mosquitto container; scripted fake source |
| Ports and adapters | JPA repositories, `TelemetryHistory`, `PaymentGateway`, Micrometer | Testcontainers (same PostgreSQL image as production) |
| PostgreSQL | Source of truth: state, bookings, tickets, charges | Testcontainers |
| TimescaleDB | Telemetry history (analytics only, never read by booking) | Testcontainers |
| Mosquitto + simulator | Fleet telemetry, one integration interface | Fake `TelemetrySource` replaces both in tests |
| Payment gateway | Simulated first, Stripe test mode later | Fake that succeeds, fails or times out |
| Prometheus + Grafana | Technical metrics and SLO dashboards | Smoke check in CD |

## Modules

| Module | Owns | May call |
| --- | --- | --- |
| `iam` | Users, role mapping, tenant context | shared kernel |
| `organization` | Organization, department, hub, booking rules, quotas | `iam` |
| `fleet` | Vehicle, lifecycle, usage mode, latest telemetry state | `organization` |
| `telemetry` | Simulator adapter, history, analytics queries | `fleet` (via events) |
| `booking` | Search, booking, trips, quota enforcement | `fleet`, `organization`, `billing` |
| `maintenance` | Tickets, SLA, relocation | `fleet`, `booking`, `organization` |
| `billing` | Deposit and overtime charges | shared kernel |
| `reporting` | Read models for dashboards | public APIs only, read-only |

## Rules (enforced by an architecture test in CI)

1. A module exposes only its `api` package; everything else is package-private.
2. Dependencies follow the table above; to react to a later module, listen to its domain events.
3. Domain classes import no Spring, JPA or MQTT types.
4. Every query on a tenant-owned table filters by `organization_id`; only operator roles cross organizations.

## Decisions

[ADR index](../adr/): 0001 modular monolith, 0002 multi-tenancy, 0003 booking consistency, 0004 Authentik, 0005 telemetry history store, 0006 simulator integration, 0007 charges billed to departments. To add one, copy the shortest existing ADR and give it the next number.

Full design (domain model, state machines, critical flows, open questions): see the architecture document linked from the project wiki.
