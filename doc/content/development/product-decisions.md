# Open product decisions as settings

Some behaviour was decided by an agent while the Product Owner has not yet confirmed it. Each of those decisions is a configuration setting with the chosen value as default, so changing the decision is a configuration change, not a code change. Every alternative is covered by an automated test, so flipping a setting is safe. Nothing here is an approval.

| Decision | Story | Setting (`work-wheels.maintenance.*`, or the environment variable in capitals) | Default (the agent's choice) | Alternative |
|---|---|---|---|---|
| D1: near deadline | WW-116 | `near-deadline-fraction` | `0.25` of the SLA window (confirmed by the owner) | any fraction above 0 and up to 1 |
| W34-D4: a stale battery and location reading (BR5) | WW-34 | `stale-reading` (limit: `telemetry-stale-after`, default `PT50S`, five publish intervals) | `SHOW_FLAGGED`: the last value is shown, flagged stale with its age | `UNKNOWN`: a stale battery and location are shown as unknown (the strict reading of the baseline wording); fault codes are kept |

Where each decision is explained: `specs/WW-116-maintenance-tickets/spec.md` and `specs/WW-34-technician-tickets/spec.md`. Tests that pin them: `TicketServiceTest` (D1), `TechnicianTicketServiceTest` (both D4 alternatives).

Removed on 2026-12-10: the Product Owner decided D2, D8 and W116-F-23 on PR #84 (2026-12-07 and 2026-12-09), so `in-use-vehicle`, `stricter-repeat` and `enforce-category-severity` are no longer settings. The decided behaviour is in `specs/WW-116-maintenance-tickets/spec.md` and pinned by `TicketDecisionsTest`.
