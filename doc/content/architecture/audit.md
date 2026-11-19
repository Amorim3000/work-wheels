# Architecture audit (WW-54)

**Date:** 2026-11-19 · **Scope:** the diagram, `components.md`, the seven ADRs and `app/compose.yml` as merged in [PR #22](https://github.com/Amorim3000/work-wheels/pull/22) and [PR #23](https://github.com/Amorim3000/work-wheels/pull/23), checked against the TQS 2026/27 assignment guidelines **v2026-11-17** (§4 scope and §5 practices).

**Evidence base:** `origin/main` at `8d9e19f`. Four local, unpushed commits on `WW-21-ci-mkdocs` add Authentik and an OIDC resource server; they are **not** on `main` and are marked *unmerged* in the diagram. Nothing here is a claim that a component works: status comes from files that exist.

**Limitation on the guidelines.** The v2026-11-17 text was read from a local copy of the `.docx`. Compared with v2026-11-03, only the wording of AI4 and §6.2 changed; §4 (MVP scope) and §5 (practices) are identical. Section numbers below refer to this document.

No accepted ADR was edited. Findings that need a decision become **Proposed** ADRs ([0008](decisions/0008-observability-scope.md), [0009](decisions/0009-charge-ledger-scope.md)) for human acceptance.

## Findings

Severity: **High** = would mislead a reviewer or break a rule; **Medium** = wrong or missing information; **Low** = presentation.

| ID | Sev. | Finding | Evidence | Impact | Resolution |
| --- | --- | --- | --- | --- | --- |
| F1 | Medium | Arrow semantics are inconsistent. The legend says arrows follow the request, but REST, JDBC, SQL and HTTPS are double-headed. "Subscribe" points from broker to adapter (data direction) while "Publish" points from initiator to broker. Inside the simulator the arrow runs from "MQTT Client" to "Generate Vehicle Telemetry". | Old `architecture.svg` paths | Nobody can tell who opens a connection, which hurts firewall rules, port design and test design. | Redrawn: every arrow starts at the initiator and none is double-headed; subscription is labelled. |
| F2 | High | TimescaleDB is drawn as its own database service. ADR 0005 says there is *no extra service* (an extension of the PostgreSQL image). Compose runs `postgres:18-alpine`, where the extension is absent. | ADR 0005 table; `app/compose.yml` | Wrong container count and operations cost; false impression that history storage exists. | Diagram shows one PostgreSQL instance with a planned history table. ADR 0005 stands. See [technology rationale](technology-rationale.md#timescaledb). |
| F3 | High | Grafana queries TimescaleDB directly ("SQL Query (Pull)"). | Old diagram | Bypasses the `reporting` module and the `organization_id` filter of [ADR 0002](decisions/0002-multi-tenancy.md); a dashboard credential could read every client's telemetry. | Grafana is optional and reads Prometheus only. Business KPIs come from the `reporting` module ([ADR 0008](decisions/0008-observability-scope.md)). |
| F4 | High | Prometheus and Grafana appear as normal components but no ADR covers them, `app/compose.yml` has no such service, and `pom.xml` has only the Actuator starter (no Prometheus registry). Required technical metrics (§4.1) and valued observability (D6) are mixed. | `compose.yml`; `pom.xml`; QA register | Reviewer may count D6 as done; the required metrics have no owner. | Marked planned/optional; decision proposed in ADR 0008. |
| F5 | Medium | "Personas" is drawn as a system component linked to the web client with a double arrow. Personas are documentation, not a runtime element. | Old diagram | Mixes people with software; hides that one persona (Inês) holds two roles (operator and platform admin). | Replaced by people drawn outside the system boundary. |
| F6 | Medium | Telemetry is drawn as a layer outside the business modules; the business box lists seven modules plus "Domain Events" while `components.md` defines eight modules. The telemetry steps (adapter → validation → state updater → history writer) have no arrows between them, and only the history writer emits "events". | Old diagram; `components.md` | Ambiguous ownership of the latest-state write. | `telemetry` is a module; ports and adapters are at the edge. Internal steps are described in text, not as fake arrows. |
| F7 | Medium | Missing from the diagram: hubs, trips (start/end of use), the frontend container, Authentik worker and database, fault/lock event topics (ADR 0006), a system boundary and any status legend. | Old diagram; guidelines §4.1 | The mandatory hub and trip operations had no visible home. | Added: hubs belong to `organization`, trips to `booking`. |
| F8 | Medium | The payment gateway is drawn as an external HTTPS service next to the databases, although ADR 0007 starts with a *simulated* gateway. | ADR 0007 | Suggests an integration that does not exist. | Simulated adapter is in-process; Stripe test mode is a dotted, optional second adapter. |
| F9 | High | The diagram shows a "Deploy" arrow into the Spring Boot box and states that all services run in Compose on the VM. CD is not implemented and no VM deployment is verified. The Sonar gate is configured in workflow but not enforced (`SONAR_TOKEN` absent). | `ci.yml`; QA register (D4, Q2) | Unsupported deployment claim. | Boundary labelled "target topology"; CD and Sonar marked not implemented. |
| F10 | High | The whole diagram looks implemented. On `main` only the following exist: a status/health endpoint, a React placeholder, a PostgreSQL container the backend does not use, an anonymous Mosquitto broker and a publish-only simulator. | `compose.yml`; `StatusController.java`; `simulator.py` | Violates "do not invent implemented features". | Evidence-based legend (on main / planned / optional / unmerged local). |
| F11 | Medium | Possible module cycle: `components.md` lists `telemetry → fleet (via events)` while `fleet` owns the latest vehicle state that telemetry events update. | `components.md` | If `fleet` imports telemetry event types, ArchUnit would see a cycle. | **Proposal, not applied:** event types live in the shared kernel; `telemetry` calls `fleet.api` only to resolve a vehicle. Needs human review before touching the dependency table. |
| F12 | Low | Hubs live in `organization`, yet "how many vehicles each hub holds" (§4.1) needs occupancy from `fleet`, and end of use at a hub needs `booking` to check capacity. Ownership of that check is undefined. | `components.md`; guidelines §4.1 | Rule may be implemented in two places. | Open question, listed in the specification (hub capacity rule). |
| F13 | Low | The ADR 0005 text contains typos ("InfluxBD", "handable"); ADR 0006 and ADR 0007 keep open questions (simulator trip trigger, deposit timing). | ADRs | Cosmetic and open items. | Not edited because the ADRs are accepted; listed for the authors. |
| F14 | Low | The original PNG (5280×2300) and SVG are unreadable at page width and the stacked-shadow style carries no meaning; labels overlap lines. | Rendered PNG | Poor legibility in MkDocs and the PDF. | Redrawn at 2200×1330, labels on white pills, rendered PNG checked visually. |

## What was verified to be consistent

- Eight modules, the `api`-only rule and the multi-tenant `organization_id` rule agree between `components.md`, ADR 0001, ADR 0002 and `AGENTS.md`.
- Telemetry flows through one `TelemetrySource` port, as required by guidelines §4.4 and ADR 0006. The simulator publishes `schema_version`, `vehicle_id`, `observed_at`, `battery_percent`, `hub_id`, `locked` and `fault_codes` on `fleet/{vehicle_id}/telemetry` with QoS 1.
- Simulated payments and "charges billed to the department" are **not** B2B invoicing, which is out of scope (§4.3). The ADR does not say so explicitly; [ADR 0009](decisions/0009-charge-ledger-scope.md) proposes the wording.

## Decisions pending a human

1. Accept, amend or reject ADR 0008 (observability scope) and ADR 0009 (charge ledger scope).
2. Decide whether to enable the TimescaleDB extension now (image swap) or when the history writer is implemented.
3. Confirm the telemetry/fleet event ownership (F11) and where the hub capacity rule is enforced (F12).
4. Confirm that Authentik stays despite being optional (see [technology rationale](technology-rationale.md#authentik)).
