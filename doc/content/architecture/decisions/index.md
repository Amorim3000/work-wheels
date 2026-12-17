# Architecture Decision Records

ADRs 0001 to 0007 were approved in the [WW-21 architecture](https://work-wheels-tqs.atlassian.net/browse/WW-21), merged into [`main` via PR #22](https://github.com/Amorim3000/work-wheels/pull/22); later ADRs are dated in their own status line. This index preserves the decision **status from the merged source**.

| ADR | Decision | Status |
| --- | --- | --- |
| [0001](0001-modular-monolith.md) | Modular monolith with explicit backend boundaries | Accepted |
| [0002](0002-multi-tenancy.md) | Shared-schema multi-tenancy with tenant isolation | Accepted |
| [0003](0003-booking-consistency.md) | Database-backed overlapping-booking and quota protection | Accepted |
| [0004](0004-authentik.md) | Authentik OIDC identity provider | Accepted |
| [0005](0005-telemetry-history-store.md) | TimescaleDB history, PostgreSQL latest state | Accepted |
| [0006](0006-simulator-integration.md) | Separate simulator, MQTT and `TelemetrySource` port | Accepted |
| [0007](0007-charges-billed-to-departments.md) | Department-billed sandbox payments | Accepted (`PaymentGateway` port superseded in part by [0019](0019-defer-payment-integration.md)) |
| [0008](0008-observability-scope.md) | Observability scope: Prometheus for required metrics, Grafana optional | **Accepted** |
| [0009](0009-charge-ledger-scope.md) | Charge ledger scope; refines 0007, not B2B invoicing | **Accepted** |
| [0010](0010-booking-request-and-vehicle-assignment.md) | Booking by hub, type, start and duration; the system assigns the vehicle; timing rules | **Accepted** |
| [0011](0011-hub-capacity-and-returns.md) | Hub capacity as a hard limit, margin and full-hub returns | **Accepted** |
| [0012](0012-deposit-overtime-and-overdue-trips.md) | Deposit at trip start, overtime blocks and overdue trips; refines 0007 and 0009 | **Accepted** |
| [0013](0013-vehicle-availability-faults-and-maintenance.md) | Active flag, fault severity, telemetry checks, SLA hours and KPI formulas | **Accepted** |
| [0014](0014-browser-sign-in-and-account-provisioning.md) | Backend-for-frontend sign-in, controlled registration and separate roles; refines 0004 | **Accepted** |
| [0015](0015-vm-deployment-hardening.md) | nginx with HTTPS, authenticated broker, one PostgreSQL server | **Accepted** |
| [0016](0016-api-conventions-and-tenant-isolation.md) | Problem Details errors, OpenAPI and a tenant-isolation safety net; refines 0002 | **Accepted** (amended 2026-11-27: public OpenAPI and Swagger UI) |
| [0017](0017-mvp-scope-extensions-and-quality-targets.md) | Extensions after the MVP core, roadmap as forecast, agreed SLOs, accessibility checks | **Accepted** |
| [0018](0018-authentication-topology-and-session.md) | Authentication topology, identity keys and session policy; supplements 0004 | **Superseded** by [0014](0014-browser-sign-in-and-account-provisioning.md) (2026-11-27; historical record retained) |
| [0019](0019-defer-payment-integration.md) | No payment integration for now; Stripe directly when built, an interface only for a concrete need; supersedes in part 0007 | **Accepted** (2026-12-01, D-01, WW-107) |
| [0020](0020-trip-start-waits-for-deposit-hold.md) | The trip starts only after the deposit hold is accepted; refused and timed-out holds; idempotency key per trip and kind; refines 0007, 0012 and 0019 | **Accepted** (2026-12-01, D-03, D-08, D-16, WW-107) |

## How to interpret these decisions

- **Accepted** means the team selected this architecture; it does **not** mean the code, infrastructure or tests exist.
- Open questions and defaults stated inside an ADR remain open; do not silently turn them into shipped features.
- Changes to an architectural decision require an explicit new ADR or a documented superseding decision; do not edit historical reasons to match the implementation after the fact.
- Implementation evidence is tracked in the [gap register](../implementation-gaps.md) and the [QA manual](../../qa/index.md).

ADRs 0008 and 0009 come from the [WW-54 audit](../audit.md) and were accepted on 2026-11-23; they reverse no earlier decision.

ADRs 0010 to 0017 record the product owner's decisions from the review of the [product specification](../../requirements/product-specification.md) (WW-53) on 2026-11-24 and 2026-11-25. They refine 0002, 0003, 0004, 0007 and 0009 and confirm 0005; each refined ADR links to its refinement.

ADR 0019 records open product decision D-01 of I4 ([WW-107](https://work-wheels-tqs.atlassian.net/browse/WW-107)) on 2026-12-01; it supersedes only the `PaymentGateway` port of 0007. ADR 0020 records D-03, D-08 and D-16 of the same issue. The other I4 decisions are functional and are recorded in the [I4 product decisions](../../requirements/product-decisions-i4.md); ADRs 0010, 0011, 0012 and 0013 link to the ones that clarify them.

The structure and diagrams are maintained in the MkDocs source under `doc/content/architecture/`. The `docs/` folder is reserved for TQS submission reports.
