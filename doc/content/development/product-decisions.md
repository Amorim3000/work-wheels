# Open product decisions as settings

Some behaviour was decided by an agent while the Product Owner has not yet confirmed it. Each of those decisions is a configuration setting with the chosen value as default, so changing the decision is a configuration change, not a code change. Every alternative is covered by an automated test, so flipping a setting is safe. Nothing here is an approval.

| Decision | Story | Setting (`work-wheels.maintenance.*`, or the environment variable in capitals) | Default (the agent's choice) | Alternative |
|---|---|---|---|---|
| D1: near deadline | WW-116 | `near-deadline-fraction` | `0.25` of the SLA window (confirmed by the owner) | any fraction above 0 and up to 1 |
| W26-D3: when a client is short of vehicles on the operator dashboard | WW-26 | `work-wheels.reporting.shortage-threshold` | `0`: highlighted when the client has no available vehicle | any count from 0 up: highlighted at or below it |

## Accepted risks awaiting the Product Owner

Not settings: behaviour that is known, tested where it can be, and left as it is until the Product Owner decides. Nothing here is an approval.

| Risk | Story | What can happen | Proposed fix |
|---|---|---|---|
| W35-D8 (review M3): telemetry and the release of a vehicle | WW-35 | A blocking fault whose telemetry transaction commits after the release has read the telemetry, and whose `markUnderMaintenance` read the vehicle before the release committed, leaves the vehicle `AVAILABLE` with a blocking fault until the next reading with that fault or a repeated resolve. The exact sequence is in `specs/WW-35-resolve-tickets/spec.md` (W35-D8). | Telemetry locks the vehicle row (`SELECT ... FOR UPDATE`) in the same transaction as the upsert and the mark; the release locks the vehicle row before it reads the telemetry. This changes the telemetry module, so it is not made in WW-35. |

Where each decision is explained: `specs/WW-116-maintenance-tickets/spec.md`, `specs/WW-34-technician-tickets/spec.md` and `specs/WW-35-resolve-tickets/spec.md`. Tests that pin them: `TicketServiceTest` (D1), `TechnicianTicketServiceTest`.

Removed on 2026-12-10: the Product Owner decided D2, D8 and W116-F-23 on PR #84 (2026-12-07 and 2026-12-09), so `in-use-vehicle`, `stricter-repeat` and `enforce-category-severity` are no longer settings. The decided behaviour is in `specs/WW-116-maintenance-tickets/spec.md` and pinned by `TicketDecisionsTest`.

Removed on 2026-12-10: W34-D4 (`stale-reading`). The Product Owner decided on PR #105 (2026-12-09) that BR5 applies as written: a stale reading is unknown for operational decisions and its last value stays visible with its age. The staleness limit `telemetry-stale-after` (`PT50S`, five publish intervals of 10 s) is the BR5 technical parameter, not a decision.

Removed on 2026-12-10: W35-D3 (`resolve-from-assigned`) and W35-D6 (`release-fault-reading`). The Product Owner decided on PR #106 (2026-12-09) that `ASSIGNED -> IN_PROGRESS -> RESOLVED` is mandatory and that a vehicle leaves maintenance only with no unresolved blocking ticket and proper confirmation that the fault was fixed; stale or missing telemetry is not that proof. `TicketWorkServiceTest` and `TicketTransitionTest` pin the decided behaviour.

Removed on 2026-12-10: W26-D4 (`work-wheels.reporting.available-requires-active`). The Product Owner decided on PR #107 (2026-12-09) that a shortage means operational fleet availability, not booking eligibility, so the state AVAILABLE is enough whatever the active flag.

WW-26 decisions are explained in `specs/WW-26-operator-dashboard/spec.md` (W26-D1 to W26-D12) and pinned by `ShortagePolicyTest`.
