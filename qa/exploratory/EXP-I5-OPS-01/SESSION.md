# EXP-I5-OPS-01: exploratory session on the operations seams (main `63b6ada`)

| | |
|---|---|
| Session | EXP-I5-OPS-01, run on 2026-12-16 (first day of I5), 16:07–16:10 UTC of API exploration plus two Playwright probe runs |
| Jira | [WW-128](https://work-wheels-tqs.atlassian.net/browse/WW-128) (stabilization and exploratory testing); Test Plan WW-130 (TP-I5) |
| Target | `main` at `63b6adae5f3f0eab7bf884e13aa3aca5635a195f` |
| QA owner | Nuno Costa. Started on his instruction; [charter](charter.md) not reviewed separately before the run |
| Tester | Claude Code (Claude Opus 5.5). API calls with real Authentik tokens, telemetry on the real MQTT topic, one Playwright probe. No interactive browser |
| Environment | Isolated Compose project `ww-exp5` (app :3030), fresh volumes, synthetic dataset seed 77 (3 organizations, 4 hubs, 100 vehicles) plus the development personas. Volumes kept after the run for reproduction |
| Budget | 75 of 100 actions ([actions.log](evidence/actions.log): one line per API call, MQTT message or probe run); well within 30 minutes |
| Status | Executed. **Candidates only:** each finding must be reproduced by a person before any fix (QA Manual D18). Dispositions are blank on purpose |

## Summary

The operations stories hold together on the main paths:
- **R1:** dashboard counts follow every step (open, assign, start, resolve);
- **R2:** a manual ticket for a vehicle and category that already has a telemetry ticket returns the existing one;
- **R4:** a fault that keeps being reported after resolution opens a new ticket;
- **R6:** every non-operator role gets 403 on the operator routes, and a technician gets the same 404 for someone else's ticket or an unknown id;
- **R7:** the status update refuses skipped transitions, stale or future versions, unknown statuses and malformed input with stable codes.

There are two candidates at the seams between stories, plus three low-severity observations.

| # | Area | What was observed | Expected (oracle) | Proposed classification (human decision pending) |
|---|---|---|---|---|
| F1 | R3, WW-35 × WW-28 × WW-91 | Fault E30 on `bike-040` → ticket → resolved while the fault was still reported (`KEPT_BY_FAULT`) → the vehicle then reported **no fault**. It stayed `MAINTENANCE` with **0 unresolved tickets**, and the dashboard showed "MAINTENANCE 1, open 0" with nothing pointing at it. The only way out on `main` was a dummy ticket: a new blocking ticket, resolved with clean telemetry, gave `RELEASED`. | W35-D10 (PO, 2026-12-14; recorded in PR #136, **not yet on `main`**): nothing releases the vehicle automatically; the Fleet Manager releases it through the lifecycle operation of **WW-91** (FR-O3, PR #114, not on `main`). The WW-28 spec says the vehicle "never sits in maintenance without a ticket", which holds only while the fault keeps being reported. | **Dependency risk, not a WW-35 defect.** Until WW-91 lands, a fixed vehicle can only be freed with a fake ticket. Proposal: WW-91's release before v1.0, or a documented interim procedure; the operator also has no list of vehicles kept by a fault. |
| F2 | R5, WW-34 × WW-105 | The technician list and detail show the **telemetry** hub label. On a phone, "Group by hub" puts `bike-010` under **"Unknown location (last seen at hub-001, 2 min ago)"** ([screenshot](evidence/f2-technician-group-by-hub-phone.png)). The fleet knows its hub of record: **Hospital - Main Entrance** (`currentHubId …a01`). The simulator sends `hub-001` for every vehicle. | WW-105 spec, Developer contract with WW-34 (PR #105, FR-021): "`currentHub` is the official location … WW-34's technician list switches to it, and the telemetry `hub_id` is shown only as the last reported location." `fleet.api` already offers it (`VehicleHubs.placement`, T036); `maintenance` does not use it. The WW-105 handoff still says "WW-34 still has to be told". | **Bug candidate (WW-34 follow-up, medium).** A technician is told a location is unknown, or shown a label that is not a hub, while the official location is known. |
| O-1 | R2 | `POST /api/v1/tickets` answering `outcome: EXISTING` (and the assign and status answers) has `vehicleIdentifier`, `timeLeftSeconds` and `nearDeadline` set to `null`; the list has them for the same ticket. | Not fixed by the specs (shape of the write answers). | Low: consistency of the representation. |
| O-2 | R7 | `PUT /api/v1/tickets//assignee` (empty id) with a valid token answers **401 Unauthorized**. | 400 or 404; 401 suggests a sign-in problem. | Low: probably the request firewall's response to `//`; confusing when diagnosing. |
| O-3 | R7 | Status update with body `{}` answers 422 listing only `version`; the missing `status` is not reported. | ADR 0016: a 422 lists **all** violations. | Low. |

Also noticed during setup (not a session finding): a ticket opened from telemetry took up to about 6 s to appear (outbox), which is consistent with an asynchronous outbox.

## Steps and evidence

All calls are in [evidence/actions.log](evidence/actions.log), with time, persona, method, path, status and the start of each body.

1. **Baseline.** 100 vehicles `AVAILABLE`, 0 tickets, one technician (Carlos Mendes).
2. **R2.**
   - E10 on `bike-010` → ticket P1 BRAKES blocking, `OPEN`; the vehicle is `MAINTENANCE`.
   - Manual `POST` (REPAIR, P3, non-blocking, BRAKES) → `200`, `outcome: EXISTING`, same id. Still 1 unresolved.
3. **R1.**
   - Before the assignment the dashboard showed open 1, unassigned 1.
   - After it showed open 1, unassigned 0; the vehicle states stayed at AVAILABLE 99, MAINTENANCE 1.
   - The technician list showed the ticket.
4. **R3.**
   - Start → resolve with E10 still reported → `vehicleRelease: KEPT_BY_FAULT`, dashboard open 0, vehicle `MAINTENANCE`.
   - Order fault → clean reading → resolve on `bike-030` → `RELEASED`.
   - Order fault → resolve → clean reading on `bike-040` → still `MAINTENANCE`, 0 unresolved (**F1**).
   - Dummy blocking ticket on `bike-040`, resolved → `RELEASED`.
5. **R4.** E10 again on `bike-010` after resolution → a new `OPEN` ticket (1 resolved, 1 open).
6. **R5.** `GET /api/v1/vehicles/{bike-010}` → `currentHubId …a01` (Hospital - Main Entrance). The technician list returned `hub: "hub-001"`. The probe [repro/f2-technician-hub.probe.ts](evidence/repro/f2-technician-hub.probe.ts) at 390×844 showed "Unknown location (last seen at hub-001…)" (**F2**).
7. **R6.** 15 role checks (403), plus a technician on an unassigned ticket and on an unknown id: the same `404 TICKET_NOT_FOUND`.
8. **R7.**
   - Responses: skip to RESOLVED 409; stale and future version 409; missing version 422; unknown or lower-case status 422; status OPEN 422; `{}` 422 (**O-3**); malformed JSON 400; malformed id 404.
   - The empty-id path gave 401 (**O-2**).

## Not covered

- Booking and quota under concurrency, and trips and charges: these are the two sessions WW-128 requires. They wait for WW-30/WW-23 on `main`.
- Concurrency at the seams (two fleet managers assigning at once, telemetry arriving during a resolution).
- Near-deadline counts (no ticket was near its deadline; that needs a clock or a short SLA).
- Hubs UI and relocation (WW-33 is not on `main`), and the client manager's screens.
- Accessibility beyond the one phone screenshot.

## How to reproduce (for the person confirming, D18)

From this worktree:
1. `docker compose -p ww-exp5 -f app/compose.yml -f <override with WORK_WHEELS_SEED_SYNTHETIC_ENABLED=true> --env-file app/.env --profile app up -d --wait`. The volumes still hold the session's data.
2. **F1:** publish a blocking code for a vehicle on `fleet/<id>/telemetry`, assign the ticket, start it and resolve it, then publish the same vehicle with `fault_codes: []`. The vehicle stays `MAINTENANCE` and there is no unresolved ticket.
3. **F2:** sign in as `carlos.mendes` on a phone-sized window, open the technician area, tick "Group by hub" and compare with the vehicle's hub in the Fleet area.

## QA dispositions

*To be written by the QA owner after reproduction. Not filled in by the agent.*

| Finding | QA decision | Resolution status | What happens next |
|---|---|---|---|
| F1 | | | |
| F2 | | | |
| O-1–O-3 | | | |
