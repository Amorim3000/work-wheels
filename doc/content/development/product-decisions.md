# Open product decisions as settings

Some behaviour was decided by an agent while the Product Owner has not yet confirmed it. Each of those decisions is a configuration setting with the chosen value as default, so changing the decision is a configuration change, not a code change. Every alternative is covered by an automated test, so flipping a setting is safe. Nothing here is an approval.

| Decision | Story | Setting (`work-wheels.maintenance.*`, or the environment variable in capitals) | Default (the agent's choice) | Alternative |
|---|---|---|---|---|
| D1: near deadline | WW-116 | `near-deadline-fraction` | `0.25` of the SLA window (confirmed by the owner) | any fraction above 0 and up to 1 |
| W26-D3: when a client is short of vehicles on the operator dashboard | WW-26 | `work-wheels.reporting.shortage-threshold` | `0`: highlighted when the client has no available vehicle | any count from 0 up: highlighted at or below it |

Where each decision is explained: `specs/WW-116-maintenance-tickets/spec.md`, `specs/WW-34-technician-tickets/spec.md` and `specs/WW-26-operator-dashboard/spec.md` (W26-D1 to W26-D12; W26-D1 reuses D1 above). Tests that pin them: `TicketServiceTest` (D1), `TechnicianTicketServiceTest`, `ShortagePolicyTest`.

Removed on 2026-12-10: the Product Owner decided D2, D8 and W116-F-23 on PR #84 (2026-12-07 and 2026-12-09), so `in-use-vehicle`, `stricter-repeat` and `enforce-category-severity` are no longer settings. The decided behaviour is in `specs/WW-116-maintenance-tickets/spec.md` and pinned by `TicketDecisionsTest`.

Removed on 2026-12-10: W34-D4 (`stale-reading`). The Product Owner decided on PR #105 (2026-12-09) that BR5 applies as written: a stale reading is unknown for operational decisions and its last value stays visible with its age. The staleness limit `telemetry-stale-after` (`PT50S`, five publish intervals of 10 s) is the BR5 technical parameter, not a decision.

Removed on 2026-12-10: W26-D4 (`work-wheels.reporting.available-requires-active`). The Product Owner decided on PR #107 (2026-12-09) that a shortage means operational fleet availability, not booking eligibility, so the state AVAILABLE is enough whatever the active flag.
