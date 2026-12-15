# Feature Specification: WW-35 — Start and resolve maintenance tickets

**Feature branch:** `WW-35-update-and-resolve-maintenance-tickets` (stacked on `WW-34-Technician-ticket-list`, which contains WW-116; WW-35 depends on WW-34)
**Created:** 2026-12-07 | **Status:** Draft for approval | **Reviewer:** Nuno Costa
**Input:** [WW-35](https://work-wheels-tqs.atlassian.net/browse/WW-35) acceptance criteria as pasted by the owner on 2026-12-07; [US15](../../doc/content/requirements/user-stories/us15.md); the [product baseline](../../doc/content/requirements/product-baseline.md) (BR17, BR18; ADR 0013, ADR 0016); decision D-11 (no offline support), which supersedes US15 AC3 and the offline part of AC6. Feeds the KPI story WW-90 (time to resolve). Xray: umbrella Test [WW-50](https://work-wheels-tqs.atlassian.net/browse/WW-50), to be split per criterion.

**Scope.** The technician assigned to a ticket starts work on it and resolves it from the phone. Every change of a ticket (opening, assignment, escalation, start, resolution) is kept in an append-only history with its time and its author. Resolving a blocking ticket returns the vehicle to available when nothing else blocks it (BR18). **Out of scope:** offline queueing (D-11), reopening a resolved ticket, releasing a vehicle later when a reported fault clears (see W35-D10), creating tickets from telemetry (WW-28), the KPI itself (WW-90).

## Acceptance criteria (Jira WW-35, verbatim in substance)
1. **AC1** Setting an assigned ticket to in progress records the time and the technician.
2. **AC2** Resolving it records the time and the technician. The vehicle becomes available only if no other blocking ticket or active blocking fault remains and it is not retired; an inactive vehicle stays inactive. Test fixture: two blockers, so that resolving one keeps the vehicle in maintenance.
3. **AC3** Invalid transitions, or changes by someone else, are refused and the history is left untouched.
4. **AC4** A retried update does not duplicate history entries.
5. **AC5** The ticket history shows every change with time and user.

## User scenarios & testing

### US1 — Start work (P1, AC1)
1. Given a ticket `ASSIGNED` to me, when I set it to in progress with its current version, then it is `IN_PROGRESS` and the history gains one `IN_PROGRESS` entry with the server time (injected `Clock`) and my subject.

### US2 — Resolve (P1, AC2)
1. Given a ticket `IN_PROGRESS` and assigned to me, when I resolve it, then it is `RESOLVED` and the history gains one `RESOLVED` entry with the time and my subject.
2. Given a blocking ticket on a vehicle in `MAINTENANCE` with no other blocker, when it is resolved, then the vehicle is `AVAILABLE`.
3. Given two unresolved blocking tickets on one vehicle, when one is resolved, then the vehicle stays in `MAINTENANCE`; when the second is resolved, it is `AVAILABLE`.
4. Given the vehicle's latest telemetry reports a blocking fault code (or a code not in the catalogue, D-12), when the last blocking ticket is resolved, then the vehicle stays in `MAINTENANCE`.
5. Given an inactive vehicle, when its last blocking ticket is resolved, then it is `AVAILABLE` and still inactive (so not offered, ADR 0013). Given a `RETIRED` vehicle (or one `IN_USE` under decision D2), its state is not changed.
6. Given a non-blocking (cosmetic) ticket, when it is resolved, then the vehicle state is not changed.

### US3 — Refusals (P1, AC3)
1. Resolving an `OPEN`, `ASSIGNED` (default setting) or a resolved ticket, or starting a ticket that is in progress or resolved with a different target, is refused with 409 `TICKET_TRANSITION_INVALID` and `currentStatus`; nothing is written.
2. A ticket assigned to another technician, an unassigned ticket and an unknown id answer the same 404 `TICKET_NOT_FOUND` (W34-D2) and nothing is written.
3. Other roles receive 403, no token 401; the technician is always the token subject.
4. A stale version for a different change is 409 `TICKET_VERSION_CONFLICT` with `currentVersion`; nothing is written.

### US4 — Retry (P1, AC4)
1. Given my request to start or resolve took effect but the answer was lost, when the same request is sent again (even with the old version), then the answer is 200 with the current ticket and the history has no second entry. A repeated resolve also says what happened to the vehicle, derived from its current state (review L7). Two identical requests sent at the same time also leave one entry.

### US5 — History (P1, AC5)
1. Given a ticket that was opened, assigned, started and resolved, when the assigned technician or a fleet manager reads its history, then every change is listed in the order of the ticket's versions (the order the changes were committed; review L4), each with its type, the status before and after, the time and the user (display name when the directory knows it, else the subject).

## Requirements
- **FR-001:** `PUT /api/v1/technician/tickets/{id}/status` with `{"status": "IN_PROGRESS" | "RESOLVED", "version": n}`; answer 200 with the ticket, the `change` that was recorded (or `null` for a repeat) and, after a resolution (also a repeated one), `vehicleRelease` (`RELEASED`, `KEPT_BY_TICKET`, `KEPT_BY_FAULT`, `NOT_IN_MAINTENANCE`, `NOT_BLOCKING`, `RELEASE_UNCERTAIN`) with the vehicle's `vehicleState` and `vehicleActive`. `RELEASE_UNCERTAIN` (review M2): the resolution is committed, but the check after the commit (fault re-check, putting the vehicle back, reading it) failed; the failure is logged and the screen asks the technician to check the vehicle. A missing or negative `version` is 422 `VALIDATION_FAILED` (the project's validation status).
- **FR-002:** `GET /api/v1/technician/tickets/{id}/history` (assigned technician only, else 404) and `GET /api/v1/tickets/{id}/history` (fleet manager). Routes go into the default-deny table with their HEAD rules; only GET/POST/PUT are allowed cross-origin, so no PATCH.
- **FR-003:** History is a table `ticket_event`, append-only (a trigger refuses UPDATE and DELETE), one row per change that produced a new ticket version, unique on `(ticket_id, ticket_version)`, written in the same transaction as the change. Row-level security ENABLE + FORCE, the row follows its ticket (ADR 0016, BR17).
- **FR-004:** `fleet.api.FleetApi.releaseFromMaintenance(vehicleId)` moves `MAINTENANCE` to `AVAILABLE` and nothing else; it never changes the active flag. Existing fleet operations are unchanged.
- **FR-005:** Domain transitions are pure methods of `Ticket` with the actor and the time; no Spring/JPA in the domain; `maintenance` uses only the `api` packages of `fleet`, `telemetry` and `organization`. Errors are Problem Details with stable codes.
- **FR-006:** "Start work" is also offered on the ticket card in the list for an assigned ticket (change of 2026-12-08, from the manual pass: opening the details only to start was unintuitive); it is hidden while that ticket's details are open (they have the same button), it sends the version the list showed, a refusal is shown above the list, and the card shows "In progress" afterwards. "Resolve" stays in the detail panel. The technician's detail panel offers "Start work" and "Resolve" for the allowed transition, marks the button aria-disabled while the request runs (it keeps the focus and ignores a second tap), explains every stable error code in the technician's terms, reloads the ticket in place after a conflict (the list after a missing ticket), moves the focus to the outcome or the refusal (review L2), and lists the history. No offline queue. Phone-sized viewport, axe scan.

## Decisions (agent choices, to be confirmed by the Product Owner; none is an approval)
- **W35-D1 One PUT route for both transitions:** `PUT .../status` with the target status and the expected version. PUT because the request is idempotent by nature and CORS allows only GET, POST and PUT.
- **W35-D2 Idempotency without an offline queue (D-11):** a request whose target status the ticket already has, while it is still the caller's, is a repeat: 200 with the current ticket, no history entry, whatever version it carries. US15 AC3 and the offline part of AC6 are superseded by D-11; AC4 is met by this rule and by the unique `(ticket_id, ticket_version)` key, which makes a duplicate entry impossible even under a race.
- **W35-D3 Allowed transitions (decided by the Product Owner on 2026-12-09, PR #106):** `ASSIGNED -> IN_PROGRESS -> RESOLVED` is mandatory (Specification §3.3.3) and shared by every ticket kind, so WW-33 relocation can rely on it. There is no shortcut from `ASSIGNED` to `RESOLVED`; the `resolve-from-assigned` setting was removed on 2026-12-10. No reopening. Decision D5 of WW-116 still applies: a ticket in progress cannot be reassigned.
- **W35-D4 What the history holds:** event types `OPENED`, `ASSIGNED`, `ESCALATED`, `IN_PROGRESS`, `RESOLVED`; each row has the status before and after, the actor, the server time, and the assignee, priority and blocking flag after the change. Tickets that existed before this migration get an `OPENED` row from their creation time and author (their priority and blocking flag only when the ticket never changed); their earlier assignments had no recorded time and are not invented. Time to resolve for WW-90 is the `RESOLVED` row's time minus the ticket's creation time.
- **W35-D5 When resolving releases the vehicle (BR18):** only a **blocking** ticket's resolution tries it, and only `MAINTENANCE -> AVAILABLE`, when no other unresolved blocking ticket and no active blocking fault remain. Any other state (`RETIRED`, `IN_USE`, `RESERVED`, `AVAILABLE`) is left alone. The active flag is never touched: an inactive vehicle becomes available but stays inactive and is not offered (ADR 0013: the flag is independent of the state).
- **W35-D6 Active blocking fault:** a code in the vehicle's latest telemetry reading whose catalogue category blocks; an unlisted code blocks (D-12, fail-safe); the latest reading counts **whatever its age** (decided by the Product Owner on 2026-12-09, PR #106: missing or stale telemetry is not proof that a fault is gone, and activating a vehicle never removes a maintenance restriction). The `release-fault-reading` setting and its `FRESH_ONLY` alternative were removed on 2026-12-10. A vehicle that never reported has no telemetry fault, so the technician's resolution of its last blocking ticket is the confirmation of the repair. **To confirm with the Product Owner:** whether "proper confirmation that the fault was fixed" also requires a fresh reading without the fault for a vehicle whose fault came from telemetry (the stricter reading would keep such a vehicle in maintenance until it reports again).
- **W35-D7 Battery is not a release condition:** US15 AC7 lists an "unsafe battery level" among the restrictions, while the baseline BR18 says "low battery alone keeps Available but not offered (BR4)". The baseline wins here; pending Product Owner confirmation.
- **W35-D8 Concurrency:** the resolution, its history row and the vehicle release are one database transaction that holds a per-vehicle lock (a PostgreSQL advisory transaction lock); every ticket insert and update of that vehicle takes the same lock. So a blocking ticket opened or escalated at the same moment is either seen by the check, or written after the release, and then blocks the released vehicle itself (WW-116 `applyBlock`). The fleet locks the vehicle row (`SELECT ... FOR UPDATE`) for the move, so it cannot lose an optimistic race and needs no retry loop. Telemetry ingestion is not under this lock (telemetry owns it): after the commit the fault check is repeated and a blocking fault reported meanwhile puts the vehicle back in maintenance with the guarded move, which leaves a vehicle whose trip started since the release alone (WW-107 D-04; review of PR #106, fixed on 2026-12-10), and a repeated resolve does the same check again. A window remains; it is an **accepted risk awaiting the Product Owner** (review M3), recorded in `doc/content/development/product-decisions.md`:
  1. The resolution transaction R holds the vehicle lock and reads the latest telemetry: no blocking fault.
  2. Telemetry ingestion T (one transaction, `TelemetryService.ingest`) upserts a reading with a blocking fault, not yet committed.
  3. T calls `markUnderMaintenance`, which reads the vehicle row without a lock, sees `MAINTENANCE` (R has not committed) and does nothing.
  4. R releases the vehicle (`AVAILABLE`) and commits.
  5. The post-commit re-check of R reads the latest telemetry; T has not committed, so it still sees no fault.
  6. T commits. The vehicle is `AVAILABLE` with a blocking fault and nothing moves it back until the next reading with that fault (the simulator publishes every 10 s, and each repeat of the fault marks it again) or a repeated resolve.

  Proposed fix (not made here, it changes telemetry): telemetry takes the vehicle row lock (`SELECT ... FOR UPDATE`, as `releaseFromMaintenance` does) in the same transaction as the upsert and the mark, and the release locks the vehicle row before it reads the telemetry. Then step 3 waits for R and sees `AVAILABLE`, or R waits for T and sees the fault.
- **W35-D9 Who reads the history:** the assigned technician (route of FR-002, 404 otherwise) and the fleet manager. Names come from the existing `PersonDirectory` port; the subject is shown when the name is unknown.
- **W35-D10 A vehicle kept by a fault:** if the last ticket is resolved while a blocking fault is still reported, the vehicle stays in maintenance and nothing releases it later automatically; the answer says so (`KEPT_BY_FAULT`). Who releases it (telemetry story WW-28, or the operator lifecycle FR-O3) is an open question for the Product Owner.
- **W35-D11 Someone else's ticket is a 404** (as W34-D2); history untouched.

## Success criteria
- **SC-001:** Unit tests with a fixed `Clock` pin every transition, the repeat rule, both values of each setting, and the release conditions (BR18 in the names).
- **SC-002:** Integration tests over HTTP and PostgreSQL: the two-blocker fixture, inactive and retired vehicles, an active fault, retry without a duplicate entry, the role matrix, history for technician and operator, row-level security of `ticket_event` with two organizations, append-only, and a concurrency test in which a blocking ticket is opened while another is resolved.
- **SC-003:** Gherkin `features/maintenance/ticket-resolution.feature`, `@REQ_WW-35` on the feature and one `@TEST_` per scenario with the key of its criterion's Test (AT-US15-AC1 to AC5 = WW-159 to WW-163; umbrella WW-50). Playwright at 390 x 844 with axe, and rows in the authorization matrix.

## Edge cases
- The ticket is reassigned while the technician has it open: the next change answers 404 and the screen reloads the list.
- The operator escalates the ticket (D8) while the technician resolves it: both take the vehicle lock; the loser of the version race gets 409 and reloads.
- Telemetry for the vehicle never arrived: no fault blocks the release.
- The vehicle was retired while the ticket was open: the ticket is resolved, the vehicle stays retired (`NOT_IN_MAINTENANCE`).
- Data erasure (review L7): `ticket_event` is append-only, and the trigger also refuses a DELETE, so the history cannot be deleted together with its ticket. Rows hold subjects (`actor_subject`, `assignee_subject`), not names. A personal-data erasure request or the removal of a ticket needs a migration-level procedure (disable the trigger in a controlled change, or pseudonymise the subjects); none exists yet. Open for the Product Owner and the data protection owner.
