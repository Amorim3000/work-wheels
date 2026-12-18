> Status: Draft / Pending independent approval. Approver: none. Only genuinely open items. Existing ids are reused (D-xx, P-x in PR #80; XD-xx, E-x in PR #102); `Q88-n` is new and local to this story.

# Review questions: WW-88

## For the product owner (note: Afonso Amorim holds the PO role in several records, so an independent confirmation is needed: decisions recorded in Jira WW-107 comments 10120/10121, no separate PO approval artifact)

### XD-05 — Exceptional hub capacity for returns (decided)
**Resolved in PR #126:** reject exceptional capacity; the physical limit remains hard.
- Options: reject (hard limit, BR24 redirects) / accept a third tier only returns may use.
- Example: hub 12 of 12 normal, physical 20: accepted into 13 of 17, or sent elsewhere with 15 extra minutes.
- Recommendation (PR #102): reject for I4. **This spec builds nothing exceptional.** Consequence if accepted: ADR 0011 changes, `admitVehicle` and `parkAtReturn` get a second limit, WW-105/WW-23 change too.

### XD-22 — Early return and quota (decided)
- Example: 10:00–11:00 booking returned at 10:20. Free at 10:20 (booking range shrinks) or keep until 11:00.
- PO decision (2026-12-17): free the counted quota at the actual end; late or overdue never extends. FR-016 writes `quota_end` only (`quota_end := least(quota_end, actual_end)`); `blocked_until` never shrinks, so the vehicle stays blocked until the planned end plus buffer. WW-30 owns the shared predicate; WW-24 reports the same counted interval. See `decisions.md`.

### XD-19 — Recovered trips in department usage (decided)
**Resolved in PR #115:** exclude recovered trips from department usage.
Recommendation: exclude. The completed-trip read excludes them already.

### PR #80 review questions Q2, Q3 (BR25 vs Jira WW-118 AC3) — overdue cap and a second full hub (decided)
**Resolved in PR #126:** keep the overdue cap, grant at most one extension per trip, and do not move an already-frozen threshold/charge or grant another extension at a later full hub.
Example: 30-minute booking returned 90 minutes late with a full-hub extension met after the overdue threshold. Owner: PO with Nuno. WW-88 only stores the extension once and passes the flag; it does not compute the cap.

### D-04 gaps (D-04 vs ADR 0013, BR6, BR18) / PR #80 Q4 (existing, open)
Unsafe vehicle that cannot reach a hub; whether delay caused by the fault is charged. WW-88 has no special path: the trip ends normally at a hub. Owner: PO.

### Q88-1 — Time zone for "return by HH:MM"
**Value resolved in PR #126:** the first warning shows the planned end; the warning at the end of grace shows the end of grace (ADR 0012). The PR answer does not specify the time zone; this remains an independent QA oracle question.
- Options: (A) the planned end; (B) the end of the grace, `plannedEnd + grace (+15 if extended)`.
- Evidence: ADR 0012 says "at the end ('return by HH:MM', the end of the grace)"; Jira AC6 says "again at the end ('return by HH:MM')"; BR13 says "at the end ('return by HH:MM')".
- Example: planned end 10:00, grace 10: the first warning shows 10:00 and the final warning shows 10:10. Confirm the display time zone with QA. Consequence: AC6 display oracle. Owner: QA.

### Q88-3 — User returns a trip that is already OVERDUE
**Resolved in PR #126:** accept the return and release the deposit; WW-118 closes the recovery from `wasOverdue`.
- Options: allow and release the deposit / allow but keep the deposit / refuse until the operator closes.
- Example: overdue at 12:00, user parks at a hub at 12:30 before any technician moves.
- Recommendation: allow (the vehicle is back); deposit follows BR12 (captured only when the operator closes after recovery, so a user return releases); WW-118 closes the recovery ticket on the `wasOverdue` fact. Consequence: `OVERDUE → COMPLETED` exists; WW-118 AC4 wording. Owner: PO with Nuno.

### Q88-11 — Free extension on purpose, and `returnBy` after the grace
**Resolved in PR #126:** accept the one-time, at-most-15-minute extension risk and retain P-2b's `plannedEnd + grace + 15 min` return-by rule.
Two questions for the PO. (1) The 15 free minutes are granted by merely calling `end` at a hub the employee can see is full: bounded to once per trip, but a free lever against overtime. Option: grant it only when the trip is inside the grace window or within N minutes of `plannedEnd`; metric: extensions per employee. (2) P-2b gives `returnBy = plannedEnd + grace + 15`, already in the past if the employee is late, so the extension is worthless then; the other reading runs 15 minutes from the refusal. Recommendation: keep the recorded P-2b reading and decide (1) with the PO. Owner: PO.

### Q88-9 — Are the 15-minute overtime reminders part of WW-88?
**Resolved in PR #126 (2026-12-17), Option A:** in-app reminders every 15 minutes while overtime runs (BR13, ADR 0012); no push or e-mail in the MVP. Implemented on PR #162.
BR13 lists them and the Jira requirements say "BR13 (warnings only)", but AC6 names two warnings. Recommendation: read-derived `OVERTIME_RUNNING` flag now, the 15-minute repetition is a UI interval; no AC added. Owner: QA / Afonso.

## For Nuno (WW-118, maintenance, telemetry)

### Hand-off contract (Jira WW-88 "Overtime is in WW-118"; P-1 in PR #80)
Proposal in `contracts/ww118-handoff.md`, texts in WW-87: one in-transaction call `Settlement.onTripEnded(facts)` that delegates to `requestRelease(tripId, TRIP_ENDED)`, and booking hooks `markOverdue`, `closeAfterRecovery`, `overdueCandidates` (outcomes `TRANSITIONED`, `UNCHANGED`, `NOT_ACTIVE`) called by WW-118. Also for Nuno: `OverdueCandidate` carries `organizationId` (five fields) for his job (system-scope listing, per-row scope); `OVERDUE → COMPLETED` (Q88-3). Open: overtime captured from the hold or a separate charge (P-1). Owner: Afonso with Nuno.

### Q88-4 — Vehicle after recovery
After `closeAfterRecovery` the vehicle stays `IN_USE` with no hub and nothing in `fleet.api` moves it. Proposal: `recoverFromTrip(vehicleId)` → `MAINTENANCE` at the operator's location, then normal placement. Owner: Nuno and Francisco (fleet).

### Q88-5 — Does a blocking fault code in telemetry (no ticket yet) count as blocked at return?
**Resolved in PR #126:** yes; a blocking fault code blocks return before the ticket exists.
- Options: ticket only / ticket or any blocking code in the latest reading, any age / only fresh readings.
- Example: fault code arrives at 09:58, outbox opens the ticket at 10:01, user returns at 10:00.
- Recommendation: ticket or any blocking code (unknown codes block); a stale old fault may cause an unnecessary maintenance visit, which is recoverable. Consequence: BR18 reading; Nuno's ticket outbox must still produce the ticket. Owner: Nuno and Francisco.

## For Francisco (fleet, WW-105, XD register)

### Q88-12 — Occupancy of a vehicle in relocation transit
Occupancy counts vehicles whose current hub is the hub (D-05). A vehicle in WW-33 transit has no current hub, so it is not counted at its destination; the last-place race between a return and a relocation completion depends on this. Confirm with WW-33/WW-105. Owner: Francisco.

### Q88-7 — Shape of `parkAtReturn` and who changes the vehicle state
WW-105's draft (`vehicle-current-hub.md:41-42`) says lifecycle state changes stay with the caller; this spec puts the state change in the same fleet call (`ReturnResult parkAtReturn(UUID vehicleId, UUID hubId, boolean blocked)`, entry A3b of WW-30's `required-api-additions.md`), for atomicity. Requested: Francisco changes that WW-105 line. Example: crash between "hub written" and "state written". Alternative: two calls. Recommendation: one call. Needs his yes as fleet interface owner. Also: new history cause `TRIP_ENDED`; `VehicleWithdrawn(BLOCKED)` published by this call.

### Q88-8 — Table 4.4 versus existing contracts
Table 4.4 [OFF] lets booking depend on fleet, organization and billing, and maintenance depend on booking. Existing code asks booking to call `MaintenanceApi` (javadoc names WW-88) and to implement `maintenance.api.VehicleBookingsQuery`; reading telemetry needs `telemetry.api`. Recommendation: keep the code contracts, update Table 4.4 (owner PO / document owner). Alternative: a fleet-declared port implemented by maintenance (cannot cover telemetry).

### XD-17 text
End trip row says "trip → vehicle → hub"; the end also locks the booking first and writes the ledger last: `booking → trip → vehicle → hub → ledger_entry`. Request to the register editor (Francisco) and Afonso; nobody edits the register from this spec.

### Q88-10 — Alternatives tie-break
This spec: distance (whole metres), then name, then id (as WW-105 proposes). Id alone would also be deterministic. Trivial; pick one. Owner: Afonso / Francisco.

## For Afonso (engineering)

### Q88-2 — Repeat end with a different hub after completion
200 with the stored result, or 409 `TRIP_COMPLETED_AT_OTHER_HUB`. Example: first call parked at A, retry sends B. Recommendation: 409.

### Q88-6 — No hold at return; release failure policy
`requestRelease` answers `NOTHING_HELD` (hold `FAILED`, `CLOSED` or absent): return succeeds, no release row, alert metric (a defect under D-16, WW-87 I-T1). Release failures are retried by billing (WW-87) with the same key; the retry bounds and the alert after N attempts belong to WW-87. "Retried exactly once" in the brief is read as: a failed attempt is retried and the net effect is one release; confirm this reading.

### Cross-story contracts to confirm (branch + path of each sibling spec in `handoff.md`)
- WW-87: the `trip_and_ledger` migration contains `actual_end`, `end_hub_id`, `full_hub_extension_at`, the FK `(end_hub_id, organization_id) → hub` and the two CHECKs (ARCH-23); `GET /trips/{id}` route and base view are WW-87's; `requestRelease`, `Settlement`, `TripEndFacts`, `TripReads`, `TripLifecycle` texts live there; release execution after commit.
- WW-30: `booking.quota_end`, `reassignBooking` and the sweep; A3b, A4, A6 in `required-api-additions.md`. The booking clock is WW-87's.
- WW-24: add `tripId` to `CompletedTrip`; adapter reads `booking.api`.
- WW-89 / WW-90: reads described in `contracts/completed-trip-facts.md`.

## Contradictions found in the sources

| What | Where | Resolver |
| --- | --- | --- |
| AC1 "deposit released" vs WW-118 AC4 "deposit kept" on overdue closure | Jira WW-88 / WW-118 | resolved by Q88-3, PR #126: user return releases; operator closure after recovery captures |
| WW-95 title says "overtime charge", body says WW-122 | Jira | QA |
| WW-95 item 3 is a rationale, not a test; AC4 and AC6 uncovered | Jira | QA (split) |
| AC2 "sees the nearest hub with space" vs D-07 "a free place always exists" | Jira / PR #80 | compatible (stale read); noted |
| Table 4.4 vs `MaintenanceApi` contract | Spec vs code | Q88-8 |
| ADR 0012 "return by = end of grace" vs AC6 wording | ADR vs Jira | resolved by Q88-1, PR #126; independent QA still confirms display time zone |
| Malformed `hubId`: 404 here (WW-105 precedent), 422 in WW-29 and WW-30 | specs | PO/QA with the owners of `rest-bookings.md` |
| Product Specification App. B (no alternative hub with space: open) vs D-07 / Jira WW-88 ("BR23 guarantees a free place") | spec vs PR #80 | PO |
| 404 for other-organization ids (XD-14, ADR 0016) vs 403 in some existing codes | ADR vs code | Francisco; this spec uses 404 |
| Trip states `STARTING` and `START_FAILED` answering 404 `TRIP_NOT_FOUND` at return: in no requirement; the two AC4 rows are `@pending_afonso` | design (WW-87 attempt states) | Afonso with the WW-87 developer; recommendation: keep 404 once WW-87 fixes the trip states |
| WW-95 umbrella: 40 scenarios tagged `@TEST_WW-95`, 38 share one placeholder; scenario-to-Test mapping lost (TD-20) | test design | QA (split into the five Tests of `test-design/README.md` finding 1) |
