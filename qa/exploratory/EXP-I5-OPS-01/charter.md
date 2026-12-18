# EXP-I5-OPS-01 — Charter

- **Session ID:** EXP-I5-OPS-01 · **Jira:** WW-128 (stabilization and exploratory testing) · Test Plan WW-130 (TP-I5)
- **Date:** 2026-12-16, first day of I5
- **Target:** `main` at `63b6adae5f3f0eab7bf884e13aa3aca5635a195f` (WW-26, WW-28, WW-34, WW-35, WW-105, WW-116, WW-117 merged)
- **QA owner:** Nuno Costa. The session was started on his instruction of 2026-12-16 ("faz tudo"); the charter was not reviewed separately before the run.
- **Tester:** Claude Code (Claude Opus 5.5). No interactive browser tool was available: exploration is done through the HTTP API with real tokens and through short Playwright probes, each written and run during the session.
- **Environment:** isolated local Docker Compose stack, own project `ww-exp5`, ports offset by 30 (app on :3030, backend on :8110), fresh volumes; synthetic dataset `synthetic-inventory-100-hubs` (seed 77) plus the development personas. Telemetry is published on the real MQTT topic `fleet/<vehicle>/telemetry` (contract v1).
- **Personas:** `ines.duarte` (Fleet Manager), `carlos.mendes` (Technician), `rui.tavares` (Client Manager), `marta.oliveira` (Employee).

## Mission

Explore the **seams between the operations stories**, which each have their own acceptance suites: the path from a telemetry fault or a manual report to a ticket, its assignment, the technician's work and resolution, and the fleet dashboard that summarizes all of it. Look for counts that disagree, vehicles left in the wrong state, duplicate or missing tickets, and information shown to the wrong role.

## Risks to investigate

1. **R1 Consistency across the lifecycle.** Dashboard counts (states, open, unassigned, near deadline) against the ticket lists and the vehicle states after each step: open (blocking and cosmetic), assign, start, resolve.
2. **R2 Automatic and manual tickets.** A telemetry fault opens a ticket (WW-28); a fleet manager then opens a manual ticket for the same vehicle and category (WW-116 BR6: at most one unresolved per vehicle and category).
3. **R3 Resolve while the fault persists.** The last blocking ticket is resolved while the latest telemetry still reports the fault (WW-35 US2.4: the vehicle stays in MAINTENANCE). Then the fault clears in telemetry: what releases the vehicle?
4. **R4 Fault after resolution.** The same fault is reported again after the ticket is resolved: a new ticket, or nothing?
5. **R5 Hub of record against telemetry hub.** The technician's "group by hub" uses the latest telemetry hub (WW-34 US1.3); the fleet uses the registered current hub (WW-105). What does each screen show when they differ?
6. **R6 Roles.** Client manager, employee and technician on the operator routes; a technician on a ticket that is not theirs.
7. **R7 Payload boundaries.** Status update with stale or missing version, unknown status, malformed ids.

## Limits (QA Manual §5.6)

30 minutes of exploration and at most 100 actions (one API call or one probe step counts as one action); stack setup time is logged apart. No code change, no shared or deployed environment, no approval or merge. A finding is a **candidate** until a person reproduces it (QA Manual D18).

## Oracles

Expected results come from the approved story specifications (`specs/WW-116-…`, `WW-28-…`, `WW-34-…`, `WW-35-…`, `WW-26-…`, `WW-105-hubs`), read before the implementation. **Independence limit:** the same agent wrote the oracles and ran the session; no separate test designer was used this time.
