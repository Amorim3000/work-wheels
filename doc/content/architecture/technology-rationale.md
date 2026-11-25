# Technology rationale and MVP justification

This page explains what each technology does in Work Wheels and whether the MVP needs it. It supports the [architecture audit](audit.md). Requirement references (§4.1, §4.3, §5.4) point to the TQS 2026/27 assignment guidelines v2026-11-17. The verdicts were reviewed with the audit on 2026-11-23; the binding decisions are in the ADRs, and changes to accepted ADRs need a new ADR.

## Three kinds of data, three stores

The old diagram blurred these. They differ in who writes them, who reads them, whether they are tenant-scoped and how long they matter.

| Kind | Examples | Store | Written by | Read by | Tenant-scoped |
| --- | --- | --- | --- | --- | --- |
| **Operational state** | organizations, departments, hubs, vehicles, bookings, trips, tickets, charges, **latest** vehicle state | PostgreSQL | business modules | booking rules, dashboards | Yes (`organization_id`, ADR 0002) |
| **Telemetry history** | one reading per message: battery, hub, lock, fault codes over time | PostgreSQL table, optionally a TimescaleDB hypertable ([ADR 0005](decisions/0005-telemetry-history-store.md)) | `History adapter` | vehicle detail page, utilization and depletion reports (US07, US04) | Yes, through the vehicle's organization |
| **Application metrics** | API latency, error rate, telemetry lag, JVM and HTTP counters | Prometheus' own time-series store | Micrometer, scraped from Actuator | backoffice technical KPIs, SLO checks, Grafana | No: software behaviour, not business data |

Rules that follow: booking reads only the *latest* state, never history; no dashboard tool talks to the database; metrics never carry personal or tenant data.

## Role of each component

| Component | Role in the MVP | Required by | Status on `main` |
| --- | --- | --- | --- |
| **Spring Boot** (Java 21) | REST API, security, the eight business modules, adapters | Guidelines baseline rules | Status/health endpoint only |
| **React** | Web UI for end user, client manager, operator, technician | Baseline: a web UI is required | Placeholder page |
| **Authentik** | OIDC identity provider: registration, login, groups mapped to roles | §4.1 requires registration, authentication and roles, **not** a specific provider (the provider is listed as optional in §3.2) | Not on `main`; local unmerged commits |
| **PostgreSQL** | Operational state, latest vehicle state, exclusion constraint for overlapping bookings (ADR 0003) | Implied by §4.1 stories and ADR 0003 | Container runs; backend does not use it yet |
| **TimescaleDB** | PostgreSQL extension for time-series history; same instance | ADR 0005; user stories US07/US04 | Absent: image is `postgres:18-alpine` |
| **Mosquitto** | MQTT broker between simulator and platform | §4.4 asks for one integration interface (MQTT is the example) | Runs, anonymous, dev only; authenticated users on the VM ([ADR 0015](decisions/0015-vm-deployment-hardening.md)) |
| **Simulator** | Separate container publishing battery, hub, lock state and faults | §4.4 (mandatory, separate service) | Publish-only; 3 vehicles, one hub |
| **Prometheus** | Scrapes and stores application metrics | Source for the §4.1 *technology-facing metrics* | Absent |
| **Grafana** | Dashboards and alerts over Prometheus | D6, a **valued** practice | Absent |

## Are all of these justified for the MVP?

Counting containers the Compose stack would run: the core (backend, frontend, PostgreSQL, Mosquitto, simulator) is **5**. Authentik adds 3 (server, worker, its own PostgreSQL), Prometheus 1, Grafana 1. A separate TimescaleDB service (as the old diagram implied) would add 1 more. The team has three developers and five weekly iterations ([ADR 0001](decisions/0001-modular-monolith.md)).

| Technology | Verdict | Reason |
| --- | --- | --- |
| Spring Boot, React, PostgreSQL, simulator | **Keep** | Mandated or directly implied |
| Mosquitto + `TelemetrySource` port | **Keep** | Cheapest option that satisfies "one integration interface" and keeps the simulator replaceable (ADR 0006). One light container. Alternative: simulator POSTs to the API; fewer containers, but turns the simulator into a push client of our REST API and loses the broker the guidelines name. |
| TimescaleDB | **Keep, as an extension** | See below. |
| Authentik | **Keep for now, flag the risk** | See below. |
| Prometheus | **Keep as planned** | Needed to produce the required technical metrics with percentiles and windows. |
| Grafana | **Defer** | Not required by §4.1. D6 is valued, not expected. Add only after the in-app technical KPIs work. |

### TimescaleDB

- **What it is:** an extension that turns a PostgreSQL table into a hypertable (time partitioning, compression, continuous aggregates). It is not a separate server.
- **Is it needed?** At the expected volume (a handful of vehicles, one message per 10 s in the simulator) plain PostgreSQL would cope; Timescale features are not needed for correctness. The decision in ADR 0005 is nevertheless cheap: an image swap, not a service, and the `TelemetryHistory` port keeps the engine replaceable.
- **Feasibility check (2026-11-19):** Docker Hub lists `timescale/timescaledb:2.32.1-pg18`, so the PostgreSQL 18 line used in Compose has a matching image. Testcontainers compatibility has **not** been tested.
- **Recommendation:** keep ADR 0005 unchanged. Do not claim TimescaleDB until the image is swapped in Compose *and* the Testcontainers tests use it ([ADR 0003](decisions/0003-booking-consistency.md) already requires production-identical images). If that integration costs more than it returns, a plain history table behind the same port is a valid fallback, but that would need a superseding ADR.

### Authentik

- **Optional versus required:** the assignment requires registration, authentication and role-based access; it lists the identity provider as optional. [ADR 0004](decisions/0004-authentik.md) is a team decision, not a course requirement.
- **Cost:** three containers, blueprint maintenance, a second PostgreSQL, and a login flow the E2E tests must drive.
- **Alternatives:** own JWT issuing with Spring Security (rejected in ADR 0004: owns credential storage and registration); Keycloak (comparable footprint, no advantage found); a fixed test issuer for tests only (already how unit and integration tests work).
- **Recommendation:** keep. The cost is partly spent (blueprint and token tests exist in local commits), and registration plus roles come without custom credential code. **Unverified:** VM sizing for the three containers has not been measured; check it before the deployment story. If the VM cannot host the stack, ADR 0004 must be reopened by a new ADR.

### Prometheus versus Grafana versus TimescaleDB

They answer different questions and must not be merged.

| | Question answered | Data | Tenant data? |
| --- | --- | --- | --- |
| TimescaleDB | *What did this vehicle report over time?* | per-vehicle readings | Yes |
| Prometheus | *How is the software behaving?* (latency, error rate, telemetry lag) | numeric samples of the application | No |
| Grafana | *Show me that* | reads Prometheus only | No |

## Decision matrix: how technical KPIs reach the backoffice

§4.1 requires the client backoffice to show API latency, error rate and telemetry lag. Options:

| Option | Containers added | Percentiles over a window | Survives restart | Effort | Verdict |
| --- | --- | --- | --- | --- | --- |
| A. Micrometer in-memory registry, own endpoint | 0 | Hand-built | No | Medium, reinvents a TSDB | Reject |
| B. Prometheus scrapes Actuator; `reporting` queries the Prometheus HTTP API | 1 | Native (histograms, `rate`) | Yes | Low | **Recommended** |
| C. B plus Grafana embedded or linked | 2 | Native | Yes | Low plus dashboard work | Valued extension (D6) |
| D. Grafana reading PostgreSQL/TimescaleDB | 1 | Not for software metrics | n/a | Low | Reject: bypasses tenancy (audit F3) |

Option B is the decision recorded in [ADR 0008](decisions/0008-observability-scope.md). Business KPIs (utilization, availability against the SLA, uses per day, time to repair) are computed by the `reporting` module from PostgreSQL read models, not from Prometheus.

## Payments: simulated charges versus B2B invoicing

- **In scope (§4.1):** deposit and overtime charge, processed by a sandbox or simulated gateway; the user dashboard shows the user's uses and charges.
- **Out of scope (§4.3):** invoicing the institutional client; real payments.
- [ADR 0007](decisions/0007-charges-billed-to-departments.md) records each charge against the user's *department*. That is **attribution** inside a ledger, not an invoice, statement or collection from the client. The ADR leaves two points open (deposit timing, what the user dashboard shows), which [ADR 0009](decisions/0009-charge-ledger-scope.md) proposes to settle.

## Evidence

Files inspected: `app/compose.yml`, `app/backend/pom.xml`, `StatusController.java`, `app/simulator/simulator.py`, `app/mosquitto/mosquitto.conf`, `.github/workflows/ci.yml`, `doc/content/qa/index.md`, the seven ADRs. External check: Docker Hub tag list of `timescale/timescaledb` on 2026-11-19. No component was started or load-tested for this page.
