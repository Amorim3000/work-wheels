# EXP-I5-MAINT-01 — Charter

- **Session ID:** EXP-I5-MAINT-01 · **Jira:** WW-128 (stabilization and exploratory testing), stories WW-116, WW-34, WW-35, WW-26, WW-28; plan TP-I5 (WW-130)
- **Status:** draft written by Claude Code (Opus 5.5) for Nuno Costa (QA). Approved by Nuno Costa on 2026-12-17 and executed on 2026-12-17 (see [SESSION.md](SESSION.md)). Nothing below is a result.
- **Target:** `main` at `207b4f1fc4ac26533babb8f8ba2f68df2c1a54a3` (re-check with `git rev-parse HEAD` before starting; record the commit actually tested)
- **Tester:** Nuno Costa, or Claude Code directed by him after he approves this charter. Any defect an agent finds is reproduced by a person before it becomes a Jira bug (QA Manual D18).
- **Environment:** isolated local stack, `make up ENV=e2e BASE_PROJECT=ww-exp5`; synthetic seed only; removed with `make reset ENV=e2e BASE_PROJECT=ww-exp5` afterwards. No shared or deployed environment.
- **Personas:** `ines.duarte` (Fleet Manager), `carlos.mendes` (Technician), `rui.tavares` / `sofia.lima` (Client Managers), `marta.oliveira` (Employee), `platform.admin`. Password: `make creds ENV=e2e`.

## Mission

Explore the maintenance flow end to end on `main` (open → assign → work → resolve a ticket; the technician's list; the operator dashboard; tickets opened by telemetry), looking for states that disagree between screens, refusals that are not explained, stale data after a change in another session, and tenant or role leaks.

## Risks to investigate

1. **Ticket lifecycle across screens (WW-116, WW-35):** a ticket changed in one tab while the list or the detail is open in another; resolve twice; resolve after reassignment; the vehicle state shown on Fleet, Tickets and the dashboard after each step.
2. **Technician view (WW-34):** a technician sees only their own tickets, ordered as specified; a ticket reassigned away while open; a resolved ticket disappearing; direct URL to another technician's ticket.
3. **Blocking and release (WW-35, BR18):** a vehicle with two blocking tickets is released only when the last one is resolved; a cosmetic ticket never blocks; the Blocking badge and the vehicle state agree.
4. **Telemetry-opened tickets (WW-28):** with the simulator (`FAULT_AT`, `FAULT_CODE`), a fault opens exactly one ticket with the expected priority (W28-D1, proposal) and blocks the vehicle; repeated faults do not add tickets; a resolved ticket with the fault still reported keeps the vehicle restricted.
5. **Dashboard consistency (WW-26):** counts by state add up to the total; after each step in 1–4 the dashboard agrees with the Fleet list after a refresh; filters and the ticket panel wording (W26-D9).
6. **Deadlines (BR16):** the deadline and the "time left" agree with the priority; near-deadline highlighting uses text, not colour only.
7. **Roles and tenants:** Client Managers and Employees cannot reach maintenance screens or their APIs; another organization's vehicle cannot be ticketed by id; refusals are `problem+json`.
8. **Accessibility basics:** labels and accessible names of the ticket table (the "P1 Blocking" cell name is now part of the e2e tests), focus after actions, status messages announced.

## Out of scope

Bookings, trips, overtime and charges (not on `main`); hubs and relocation (open PRs); GPS position (PR #154).

## Limits (QA Manual §5.6)

45 minutes of exploration, 150 browser actions; stop at the first limit, environment failure or policy violation. Stack setup time is logged separately. No code change, no approval or merge, no PASS without execution, no Xray result recorded by an agent.

## Oracles

Expected results come from the stories' acceptance criteria, `specs/WW-116-maintenance-tickets/`, `specs/WW-34-technician-tickets/`, `specs/WW-35-resolve-tickets/`, `specs/WW-26-operator-dashboard/`, `specs/WW-28-telemetry-faults/spec.md` and ADR 0013, not from the implementation. Where they do not fix an outcome, the session records the question instead of predicting a result.

## Output

`SESSION.md` in this folder: commit tested, timeline, every step with its observed result, findings (each with reproduction steps and evidence), questions for the PO. Findings become Jira bugs only after a person reproduces them. The session is evidence only once Nuno signs it.
