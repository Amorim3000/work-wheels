# EXP-I3-WW25-01 — Charter (draft for QA approval)

- **Session ID:** EXP-I3-WW25-01 · **Jira:** WW-151 (task), WW-152 (Xray Test), story WW-25, plan WW-100
- **Date:** 2026-12-07, I3 closeout work after the planned I3 end (no backdating)
- **Target:** PR #79 head `cec487f1a7b31c3e484d3bd9c738b1f7a3085f87` (merge of `main` into `WW-25-register-and-edit-vehicles`)
- **Tester:** Claude Code (Claude Opus 5.5) directed by Francisco Correia (QA); subagents for test design, exploration and reproduction
- **Environment:** isolated local Docker Compose stack from the worktree, own project `ww-qa79`, own ports (offset), fresh volumes; PostgreSQL, Authentik, backend, frontend, Mailpit, Mosquitto, simulator. No shared or deployed environment.
- **Personas (synthetic seed):** `ines.duarte` (Fleet Manager), `rui.tavares` (Client Manager, Hospital da Ria), `sofia.lima` (Client Manager), `marta.oliveira`/`carlos.mendes`/`tiago.reis` (other roles), `platform.admin`
- **Fixtures:** vehicles registered through the UI/API; states and `active` flag not reachable through the API set by test-only SQL on the isolated DB (or a real E10 telemetry fault for MAINTENANCE); method recorded per finding.

## Mission
Explore registration, editing and listing of vehicles in the PR #79 screens against the approved WW-25 AC1–AC8 and H1–H15, looking for interrupted journeys, inconsistent feedback, stale state, multi-session conflicts and tenant leaks.

## Risks to investigate
1. Persistence: register/edit/reload; identifier immutability; type lock; retired vehicles.
2. Boundaries and validation: identifier format/case/spaces, model length, attribute keys/values/20-entry limit, duplicate identifiers (case variants).
3. Concurrency: two sessions editing the same vehicle (stale version), double submit, parallel register of the same identifier.
4. Interruptions: in-flight save then switching editor (PR Q2), reload/back during edit, drafts.
5. Network failures: vehicles/organizations requests failing vs genuinely empty (PR Q3).
6. Activation vs operational state: "Offered to clients" label for active vehicles in MAINTENANCE/RESERVED (PR Q1).
7. Role/tenant isolation: Client Manager sees only own organization; other roles denied; direct URL/API access.
8. Accessibility basics: labels, focus, error announcement.
9. Xray: WW-132 vs WW-100 association; WW-152 type/plan (PR Q4) — readback only.

## Limits (QA Manual §5.6)
30 minutes of browser exploration, 100 browser actions, explicit token budget; stop at the first limit, environment failure or policy violation. Stack setup time logged separately. No code changes to the PR, no production access, no approval/merge, no PASS without execution.

## Oracles
Expected results derived independently (subagent sees only the contract, Jira AC text, us05.md and this charter — not the implementation or PR description).
