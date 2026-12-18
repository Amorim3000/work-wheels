# EXP-I5-MAINT-01 — Session sheet (draft for QA signature)

- **Charter:** [charter.md](charter.md). Nuno Costa (QA) chose on 2026-12-17 to have the session run on this charter ("Executar a sessão exploratória"). Record his approval and signature below.
- **Tester:** Claude Code (Opus 5.5), directed by Nuno Costa. Under D18, an agent-found defect becomes a Jira bug only after a person reproduces it.
- **Commit tested:** `207b4f1fc4ac26533babb8f8ba2f68df2c1a54a3` (`main`). The worktree head `70f5ff7` adds only the charter.
- **Environment:** `make up ENV=e2e BASE_PROJECT=ww-exp5`, fresh volumes, synthetic seed, local only.
- **Time:** stack ready 11:29 UTC (setup about 2 min, not counted); probes 11:31–11:41 UTC; analysis to 11:50 UTC. About 20 minutes of the 45-minute budget.
- **Actions:** about 80 API calls through the seeded personas, and 6 MQTT messages. There were no manual browser actions beyond sign-in, so the UI-only risks were not explored (see Not covered).
- **Evidence:** `evidence/probes-api.spec.ts` and `evidence/probes-telemetry.spec.ts` (the probes as run); `evidence/observations.txt` (raw output, subjects masked).

## Results by charter risk

| Risk | What was done | Observed | Oracle | Result |
|---|---|---|---|---|
| R1 Ticket lifecycle | Assign to a non-technician; assign twice with the same (stale) version; resolve straight from ASSIGNED; start; resolve; resolve again; history | 422 `NOT_A_TECHNICIAN`; second identical assign → 200, version unchanged; ASSIGNED→RESOLVED → 409 `TICKET_TRANSITION_INVALID`; repeated resolve → 200 with `change: null`, history not duplicated; history lists OPENED, ASSIGNED, … with actor names | WW-116 FR-007; WW-35 AC3, AC4 | Conforms. See Q-01 on the repeated assign |
| R2 Technician view | Try to unassign a ticket that is in progress | 422 `technician must not be blank`: there is no unassign. The ticket stays IN_PROGRESS for the technician | WW-34 / WW-116 (no unassign operation specified) | Conforms. Reassigning to another technician was not tried (only one technician persona) |
| R3 Blocking and release | Two blocking tickets on one vehicle; resolve one, then the other. Cosmetic non-blocking ticket. Cosmetic category opened as blocking | After the first: MAINTENANCE; after the last: AVAILABLE. Cosmetic non-blocking: AVAILABLE. Cosmetic opened as blocking: MAINTENANCE | BR18, WW-35 AC2; WW-116 AC3; W116-F-25 (the operator may override the category's suggestion) | Conforms |
| R4 Telemetry tickets | MQTT: E10 ×2 at the same time, E10 later, E10 + C01, an older E30, then no faults | One BRAKES P1 blocking ticket, vehicle MAINTENANCE; C01 adds one COSMETIC_BODY P3 non-blocking ticket; the older E30 is ignored (no MOTOR ticket); after faults disappear the vehicle stays MAINTENANCE | WW-28 AC2–AC5, W28-D1 (proposal) | Conforms |
| R5 Dashboard consistency | Read the dashboard after the R1–R4 changes | States add up to the total (10/10, then 11/11); active + inactive = total; MAINTENANCE count equals the blocking cases created | WW-26 AC1, AC5 | Conforms |
| R6 Deadlines | P1, P2, P3 tickets; a stricter repeat (BR6 / D8) | 4 h, 24 h, 72 h from creation; the raise P2→P1 sets the deadline 4 h from the raise; a weaker repeat → `EXISTING`, unchanged | BR16; WW-116 D8 | Conforms |
| R7 Roles and tenants, errors | CLIENT_MANAGER, EMPLOYEE, TECHNICIAN on `/api/v1/tickets` and `/api/v1/dashboard/fleet`; unknown vehicle; missing priority; unknown category | All 403; 404 `VEHICLE_NOT_FOUND`; 422 with `fields` for priority and faultCategory; all `application/problem+json` | WW-116 FR / ADR 0016 | Conforms. Another organization's vehicle by id was not tried |
| R8 Accessibility | — | Not explored in this session (covered only by the automated axe checks in the e2e suite) | — | Not covered |

## Findings (candidates; a person must reproduce them before any Jira bug)

| ID | Observation | Steps | Expected | Severity (proposed) |
|---|---|---|---|---|
| F-01 | Responses to `POST /api/v1/tickets`, `PUT /api/v1/tickets/{id}/assignee` and `PUT /api/v1/technician/tickets/{id}/status` return `vehicleIdentifier`, `timeLeftSeconds` and `nearDeadline` as `null`. `GET /api/v1/tickets` fills them for the same ticket | Open a ticket through the API as `ines.duarte`, compare the response with the same ticket in `GET /api/v1/tickets` (`evidence/observations.txt`, R1 and BR6 lines) | The same representation in every response, or the contract says these fields are list-only | Low: the UI reloads the list after each action, so screens are not affected; an API client would see nulls |

## Questions (no outcome predicted)

- **Q-01 (WW-116 spec, owner Nuno):** the edge case "optimistic-lock conflict on assignment → 409" does not mention that a repeat of the same assignment with a stale version returns 200 unchanged. `TicketService.assign` does this on purpose (a retry, not a conflict). Should the spec state this exception? Proposed in #158 (spec text only).

## Not covered

Another organization's vehicle by id. The rest (stale screens in two tabs, reassignment between two technicians, keyboard, phone layout) was covered by the follow-up session [EXP-I5-MAINT-02](../EXP-I5-MAINT-02/SESSION.md).

## Signature

- Approved charter: Nuno Costa, 2026-12-17 (chosen in session, "Executar a sessão exploratória")
- Reviewed this sheet and the evidence: Nuno Costa, 2026-12-18
- F-01 reproduced by a person: Nuno Costa, 2026-12-18, reproduced on 207b4f1 (POST /api/v1/tickets returned vehicleIdentifier, timeLeftSeconds and nearDeadline as null. GET /api/v1/tickets returned "REPRO-F01-1797604497", 86399 and false for the same ticket)
