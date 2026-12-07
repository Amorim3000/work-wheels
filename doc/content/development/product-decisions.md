# Open product decisions as settings

Some behaviour was decided by an agent while the Product Owner has not yet confirmed it. Each of those decisions is a configuration setting with the chosen value as default, so changing the decision is a configuration change, not a code change. Every alternative is covered by an automated test, so flipping a setting is safe. Nothing here is an approval.

| Decision | Story | Setting (`work-wheels.maintenance.*`, or the environment variable in capitals) | Default (the agent's choice) | Alternative |
|---|---|---|---|---|
| D2: a blocking ticket on a vehicle that is on a trip | WW-116 | `in-use-vehicle` (`WORK_WHEELS_MAINTENANCE_IN_USE_VEHICLE`) | `KEEP_TRIP`: the trip continues and the vehicle goes to maintenance afterwards (WW-107 D-04) | `MOVE_NOW`: the vehicle goes to maintenance at once |
| D8: a repeated request for the same vehicle and category that is stricter | WW-116 | `stricter-repeat` | `ESCALATE`: the existing ticket is raised to the stricter priority and blocking flag | `KEEP_EXISTING`: the first request wins, the ticket is returned unchanged |
| W116-F-23: the severity of a blocking category (brakes, battery, motor, safety, unknown) | WW-116 | `enforce-category-severity` | `false`: the form pre-checks Blocking, the operator chooses (as the owner decided in the PR review) | `true`: the server makes a repair in a blocking category block, whatever the flag says |
| D1: near deadline | WW-116 | `near-deadline-fraction` | `0.25` of the SLA window (confirmed by the owner) | any fraction above 0 and up to 1 |
| W34-D4: a stale battery reading | WW-34 | `telemetry-stale-after` | `PT50S` (five publish intervals); an older reading is shown with its last value, flagged with its age | see the WW-34 spec for the alternative of showing it as unknown |
| W26-D3: when a client is short of vehicles on the operator dashboard | WW-26 | `work-wheels.reporting.shortage-threshold` | `0`: highlighted when the client has no available vehicle | any count from 0 up: highlighted at or below it |
| W26-D4: does an inactive available vehicle serve its client (shortage) | WW-26 | `work-wheels.reporting.available-requires-active` | `false`: the state AVAILABLE is enough, because activation (WW-91) does not exist yet and every vehicle is inactive | `true`: only an active vehicle counts (ADR 0013); to be set when WW-91 lands |

Where each decision is explained: `specs/WW-116-maintenance-tickets/spec.md`, `specs/WW-34-technician-tickets/spec.md` and `specs/WW-26-operator-dashboard/spec.md` (W26-D1 to W26-D12; W26-D1 reuses D1 above). Tests that pin them: `TicketPolicyTest`, `MaintenancePropertiesTest`, `TechnicianTicketServiceTest`, `ShortagePolicyTest`, `DashboardActiveRuleIT`.
