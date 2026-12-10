# Open product decisions as settings

Some behaviour was decided by an agent while the Product Owner has not yet confirmed it. Each of those decisions is a configuration setting with the chosen value as default, so changing the decision is a configuration change, not a code change. Every alternative is covered by an automated test, so flipping a setting is safe. Nothing here is an approval.

| Decision | Story | Setting (`work-wheels.maintenance.*`, or the environment variable in capitals) | Default (the agent's choice) | Alternative |
|---|---|---|---|---|
| D1: near deadline | WW-116 | `near-deadline-fraction` | `0.25` of the SLA window (confirmed by the owner) | any fraction above 0 and up to 1 |
| W34-D4: a stale battery reading | WW-34 | `telemetry-stale-after` | `PT50S` (five publish intervals); an older reading is shown with its last value, flagged with its age | see the WW-34 spec for the alternative of showing it as unknown |
| W26-D3: when a client is short of vehicles on the operator dashboard | WW-26 | `work-wheels.reporting.shortage-threshold` | `0`: highlighted when the client has no available vehicle | any count from 0 up: highlighted at or below it |
| W26-D4: does an inactive available vehicle serve its client (shortage) | WW-26 | `work-wheels.reporting.available-requires-active` | `false`: the state AVAILABLE is enough, because activation (WW-91) does not exist yet and every vehicle is inactive | `true`: only an active vehicle counts (ADR 0013); to be set when WW-91 lands |

Where each decision is explained: `specs/WW-116-maintenance-tickets/spec.md`, `specs/WW-34-technician-tickets/spec.md` and `specs/WW-26-operator-dashboard/spec.md` (W26-D1 to W26-D12; W26-D1 reuses D1 above). Tests that pin them: `TicketServiceTest` (D1), `TechnicianTicketServiceTest`, `ShortagePolicyTest`, `DashboardActiveRuleIT`.

Removed on 2026-12-10: the Product Owner decided D2, D8 and W116-F-23 on PR #84 (2026-12-07 and 2026-12-09), so `in-use-vehicle`, `stricter-repeat` and `enforce-category-severity` are no longer settings. The decided behaviour is in `specs/WW-116-maintenance-tickets/spec.md` and pinned by `TicketDecisionsTest`.
