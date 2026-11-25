# 0008. Observability scope for the MVP

**Status:** Accepted · 2026-11-23 (proposed 2026-11-19). It adds a decision the accepted ADRs do not cover; it does not supersede ADR 0001–0007.

**Context.** The merged diagram showed Prometheus and Grafana without any ADR, and with Grafana querying the telemetry store directly. The guidelines require the client backoffice to show *technology-facing metrics* (API latency, error rate, telemetry lag) (§4.1, expected), and list observability dashboards and alerts on SLOs as a *valued* practice (D6). Business KPIs are a separate requirement.

**Decision.**
- The backend exposes metrics through Actuator and Micrometer with a Prometheus registry. Telemetry lag is a Micrometer timer measured between `observed_at` and the state update.
- One Prometheus container scrapes the backend. The `reporting` module queries its HTTP API to show technical metrics in the client backoffice. SLO thresholds in the Product Specification are checked by k6 and read from the same metrics.
- Business KPIs (utilization, availability against the SLA, uses per day, time to repair) are computed from PostgreSQL read models by the `reporting` module, scoped by `organization_id`.
- Grafana is **optional** and addressed only after the above works. It may read Prometheus. No dashboard tool receives PostgreSQL or TimescaleDB credentials.

**Consequences.**
- One extra container (Prometheus). Grafana adds a second only if the team chooses D6. *Since [ADR 0017](0017-mvp-scope-extensions-and-quality-targets.md) (2026-11-25), D6 and the other extensions are planned after the MVP core.*
- Metrics carry no tenant or personal data.
- Technical KPIs depend on Prometheus availability; the backoffice must show "unavailable" instead of zero.
- Work not done by this proposal: `micrometer-registry-prometheus` dependency, Prometheus service and scrape config in `app/compose.yml`, alert rules.

**Rejected.**
- *In-memory metrics behind a custom endpoint:* no history across restarts, percentiles and windows to be hand-built.
- *Grafana on the telemetry database:* bypasses the tenant filter of [ADR 0002](0002-multi-tenancy.md) and the `reporting` module.
