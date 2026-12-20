# Feature Specification: WW-118 — Overtime charges and overdue trips

**Feature branch:** `WW-118-overtime-overdue`
**Created:** 2026-12-17 | **Updated:** 2026-12-19 (dependencies checked against `main` at `2691e726`, after #162, #174 and #154 merged; earlier: PO decisions of 17 Dec, Francisco's technical review and source check of 18 Dec) | **Status:** Draft for approval (not approved); PO decisions Q-01, Q-07 and Q-11 of 19 Dec applied; formal approval and the independent review of the oracles (D16) still pending | **Assignee:** Nuno Costa | **Oracle reviewer:** Afonso Amorim (Jira: "Test oracles reviewed by Afonso", QA Manual D16)
**Input:** [WW-118](https://work-wheels-tqs.atlassian.net/browse/WW-118) (read 2026-12-17, last updated 2026-12-16): description, acceptance criteria and *Implementation details*. Decisions: [ADR 0012](../../doc/content/architecture/decisions/0012-deposit-overtime-and-overdue-trips.md), [I4 product decisions](../../doc/content/requirements/product-decisions-i4.md) D-06, D-08, P-1, P-2, R-2, R-3, R-4. Defaults: `organization.api.RuleDefaults` (on `main` since #111). Hand-off contracts written by the WW-87/WW-88 developer, **on `main` since #162 (19 Dec)**: [`trip-lifecycle.md`](../WW-87-start-use/contracts/trip-lifecycle.md), [`billing-ledger-and-deposits.md`](../WW-87-start-use/contracts/billing-ledger-and-deposits.md) and [`ww118-handoff.md`](../WW-88-end-use/contracts/ww118-handoff.md). Their open points are the questions below (Q-01, Q-07 to Q-10); the code on `main` still differs from this spec in the four points listed under "Still open on `main`".

Drafted by Claude Code at Nuno's request ("Começa", 2026-12-17). It needs human approval of this spec and its plan before `/speckit-implement` (QA Manual §2.3, D01/D05/D16). It is a **critical feature** (Jira label `critical-feature`), so it also needs a test design by someone other than the implementer: Afonso reviews the oracles below.

**Scope.** WW-118 adds three things:
- the **overtime amount** of a late trip: one `OVERTIME` ledger operation per trip, computed at its end;
- the **overdue transition** of a trip that runs very late: the charge stops growing, the operator is alerted and a recovery ticket opens;
- the **operator's closure** of an overdue trip after recovering the vehicle: the deposit is captured or, for a fault recovery, released.

**Not in scope:**
- the return itself, the full-hub extension and the deposit release at return (WW-88);
- showing charges (WW-89);
- push or e-mail notifications (ADR 0017);
- remote shutdown, which is never done (ADR 0012);
- an invoice to the client (BR15).

**Depends on (state on 2026-12-19, `main` at `2691e726`):**
- WW-87 and WW-88: the trip aggregate, `TripReads`, `TripLifecycle`, `Settlement.onTripEnded`, the ledger and Stripe client, on `main` since #162 (with #174).
- WW-30: bookings, on `main` since #123.
- WW-32: the fault report, on `main` since #128.
- WW-28: the GPS position, `stationaryFor` and `stationaryProofAt` (`telemetry.api.LatestTelemetry`), on `main` since #154.

WW-116 (tickets) is on `main`. Every code dependency is now on `main`; implementation waits only for the approvals and the independent test design.

## Terms

| Term | Meaning (source) |
|---|---|
| Planned end `E` | `trip.planned_end` = the booking's end (WW-87 `trip-lifecycle.md`) |
| Booked duration `D` | booking end − booking start (BR25) |
| Grace `G` | 10 min (`RuleDefaults.OVERTIME_GRACE`, BR13), plus 15 min once per trip if a full hub was met **before the overdue threshold** (D-06, P-2b, R-2) |
| Overdue threshold `T` | `E + (F − 1) × D`, `F = 2` (`RuleDefaults.OVERDUE_FACTOR`, BR25). A full-hub extension never moves it (D-06) |
| Charge end `C` | the earliest of: the actual end (return, or the instant the operator closes the trip), `T` (the cap, R-2), and the fault-stop instant `S` when it exists (R-4, below) |
| Blocks | started 15-minute blocks after the grace: `ceil(max(0, C − (E + G)) / 15 min)` (P-2a) |
| Overtime amount | blocks × 200 cents (`RuleDefaults.OVERTIME_RATE_CENTS_PER_15_MIN`), EUR, billed to the trip's department (ADR 0007, BR15) |
| Fault-stop instant `S` | `max(faultReportedAt, positionSince) + 1 min`: the instant the readings first prove that the vehicle stayed at one GPS position for one minute after the fault reported during the trip (WW-32). It is `LatestTelemetry.stationaryProofAt(1 min, faultReportedAt)` from WW-28. It is never backdated to the start of the stationary period (PO, Q-05, 2026-12-17). It exists only with valid GPS evidence (a fresh reading with a fix, no gap longer than the BR5 limit, W28-D5). Once reached it is **persisted on the trip**, so a later movement cannot undo it. It does not exist when the fault or the proof is missing |

## User scenarios & testing

### US1 — The overtime charge of a late return (P1)

A user returns late; one overtime charge is recorded for the department, computed once, and never duplicated.

**Independent test:** a pure function with a fixed `Clock` (unit and jqwik), plus `Settlement.onTripEnded` against the ledger with a Stripe HTTP stub that succeeds, refuses and times out.

1. *(Jira AC1)* **Given** a 60-minute booking (`T = E + 60 min`) with the normal 10-minute grace, **When** it ends at `E + 10 min`, `E + 11 min` or `E + 26 min`, **Then** it costs 0, 1 block (€2) or 2 blocks (€4).
2. *(Jira AC1, D-06)* **Given** a 60-minute booking whose trip met a full hub, **When** it ends at `E + 25 min` or `E + 26 min`, **Then** it costs 0 or 1 block.
3. *(Jira AC1, P-2b)* **Given** a 60-minute booking whose user reaches the full hub at `E + 18 min`, after the normal grace has passed but before `T`, **When** the trip ends at `E + 25 min`, **Then** it costs 0.
4. *(Jira AC2, P-1, D-08)* **Given** a late trip, **When** it ends, **Then** exactly one `OVERTIME` ledger operation exists for it, with key `trip:<id>:OVERTIME`, written in the end transaction **before** any Stripe call. A trip with 0 blocks has **no** `OVERTIME` row: the ledger refuses an amount ≤ 0, and WW-89 reads "no charge".
5. *(Jira AC2, SLO7)* **Given** 100 forced retries and timeouts of the end and of the Stripe call, **Then** there are 0 duplicate operations.

### US2 — The cap and the overdue transition (P1)

A trip that runs very late becomes overdue: the charge stops growing, the operator is alerted in the app and a recovery ticket opens. The vehicle is never shut down remotely.

**Independent test:** the job with an injected `Clock`, run twice; the database and maintenance tickets are checked afterwards.

1. *(Jira AC3, R-2)* **Given** a 30-minute booking, **When** the trip ends 90 minutes late, **Then** it costs €4, not €12: `C = T = E + 30 min`, and 20 minutes after the grace make 2 blocks.
2. *(Jira AC3, BR25)* **Given** an `IN_PROGRESS` trip whose delay reaches `(F − 1) × D`, **When** the overdue job runs, **Then** the trip becomes `OVERDUE`, one recovery ticket is opened for its vehicle, and the operator sees it in the app.
3. *(Jira Design)* **Given** the job runs twice, or two instances run at once, **Then** there is one `OVERDUE` transition and one recovery ticket.
4. *(R-2)* **Given** an `OVERDUE` trip, **When** the user meets a full hub, **Then** the charge and `T` do not change.
5. *(Jira AC5)* **Given** any of the above, **Then** no command is ever sent to the vehicle.

### US3 — The operator closes an overdue trip (P1)

**Independent test:** API as a fleet manager on an `OVERDUE` trip, with the ledger and the Stripe stub checked.

1. *(Jira AC4, BR12, ADR 0012)* **Given** an `OVERDUE` trip whose vehicle the operator recovered, **When** the operator closes it, **Then** the trip becomes `RECOVERED`, the deposit is **captured** (`DEPOSIT_CAPTURE`, not released), and one `OVERTIME` operation at the cap is recorded.
2. *(D-08)* **Given** the closure is repeated or retried, **Then** there is still one capture and one overtime operation.
3. **Given** a user other than a fleet manager of the operator, **When** they try to close it, **Then** 403, and nothing changes.

### US4 — Fault recovery: no overtime while stopped, deposit released (P2)

From R-4 (decided 2026-12-14). It needs WW-32 (fault report) and WW-28 (GPS position).

1. *(R-4, Q-05)* **Given** a fault reported at `E + 20 min` and readings at one GPS position from `E + 5 min` to `E + 22 min`, **Then** `S = E + 21 min` (the minute counts from the report, not from the arrival), no overtime accrues from `S`, and overtime accrued before `S` is kept.
2. *(R-4, Q-05)* **Given** a fault reported at `E + 20 min` and a vehicle that arrives at one position at `E + 30 min` and stays, **Then** `S = E + 31 min`.
3. *(R-4)* **Given** a reported fault and a vehicle still moving, or readings with a gap longer than the BR5 limit, **Then** no `S` exists and overtime accrues as usual.
4. *(R-4)* **Given** `S` was reached and persisted, **When** the vehicle later moves, **Then** `S` does not change.
5. *(Q-05)* **Given** a fault recovery, **When** the operator closes the trip **and confirms that the reported fault caused the recovery**, **Then** the deposit is **released** (`DEPOSIT_RELEASE`), not captured.
6. *(Q-05)* **Given** a reported fault, **When** the operator closes the trip **without** confirming it caused the recovery, **Then** the deposit is **captured** under BR12. A fault report alone never exempts an unreturned vehicle.

## Edge cases

- **Exact boundaries** (PO, Q-02, 2026-12-17). The delay is measured at `Instant` precision. Ending exactly at `E + G` costs 0; any positive delay beyond it, even 1 millisecond, starts one block. Tests cover the exact boundary and a sub-second delay.
- **Booked duration ≤ grace** (for example, 10 minutes with `G` = 10): `T ≤ E + G`, so the trip can become overdue without ever costing overtime. The formula gives 0; no special case is needed.
- **Early return** (`C < E`): 0 blocks.
- **A user returns an `OVERDUE` trip** (PO, Q-03, 2026-12-17): allowed. The charge is the capped amount, the deposit is **released**, and the open recovery ticket is closed automatically, with the return recorded in the ticket history.
- **Overdue job versus a return in the same second:** they serialise on the trip row. The return wins if it commits first, and `markOverdue` answers `NOT_ACTIVE`. If `markOverdue` wins, the return is still accepted from `OVERDUE`.
- **Provider failure at the capture or the overtime charge:** the ledger row stays and the WW-87 worker or reconciler retries with the same key. The closure itself succeeds.
- **Capture and release are exclusive.** A trip gets one deposit outcome: `DEPOSIT_CAPTURE` or `DEPOSIT_RELEASE`, never both. Per-kind idempotency keys alone do not enforce this (Francisco, review of #159, point 3), so the trip records its deposit outcome and the second request for the other kind is refused.
- **No GPS position** (simulator without GPS, or an old reading): the fault-stop moment `S` does not exist and overtime accrues as usual. This is the safe side for the operator; R-4 asks for the GPS condition.

## Requirements

- **FR-001** Overtime is a pure function `amount(E, D, actualEnd or closure, extensionAt?, S?)`, with the defaults of `RuleDefaults`, in `billing.domain`. It has no Spring, JPA or clock of its own (AGENTS.md).
- **FR-002** `Settlement.onTripEnded` records at most one `OVERTIME` intent per trip, in the end transaction (`MANDATORY`), only when the amount > 0. Key `trip:<id>:OVERTIME` (D-08). The Stripe call is made after commit by the WW-87 worker, never inside the transaction.
- **FR-003** The extension counts only if it was granted **strictly before** `T` (R-2). An extension granted at `T` or later changes nothing: the charge is already capped at `T` and the grace stays 10 minutes. `TripEndFacts` carries the **instant** of the extension (`fullHubExtensionAt`), not a boolean (Q-01, decided by the PO on 19 Dec, #175).
- **FR-004** An overdue job runs every minute with an injected `Clock`. It lists candidates in system scope (`TripReads.overdueCandidates`) and processes each row in its own transaction under that row's organization scope, the pattern requested in `ww118-handoff.md`. For each candidate whose delay is ≥ `(F − 1) × D`, it calls `TripLifecycle.markOverdue`. A `TRANSITIONED` outcome opens one `RECOVERY` ticket; `UNCHANGED` and `NOT_ACTIVE` do nothing. The candidate query applies the real threshold (`now ≥ T`) **in SQL, before any limit**, and pages through all of them, so a long list of not-yet-overdue trips cannot starve the real ones (Francisco, point 5; the query in #162 limits to 200 rows first). Lock order: trip row, then vehicle row, then ticket (Francisco, point 5).
- **FR-004a** The same job also evaluates `S` for each active or overdue trip with a fault reported during the trip, through `LatestTelemetry.stationaryProofAt`, and persists it on the trip once (`overtime_stopped_at`), in the trip row's transaction. A persisted `S` is never changed or cleared. `S` is also evaluated at the user's return and at the operator's closure, so a trip that ends before the next job run is not charged past a proof that already exists (PO decision on W118-F-07 in the review of #181, 20 Dec).
- **FR-005** The recovery ticket is opened by the system actor (like the WW-28 telemetry tickets): kind `RECOVERY`, **P1, blocking, SLA 4 hours from ticket creation** (PO, Q-04, 2026-12-17; global defaults, client-configurable recovery SLAs are deferred). The SLA is separate from the trip's overdue threshold (BR25). The ticket names the trip and is correlated to it by trip id, so a later trip on the same vehicle never touches it. At most one unresolved `RECOVERY` ticket exists per vehicle, using the existing per-vehicle-and-category uniqueness of WW-116.
- **FR-006** Closure of an `OVERDUE` trip by a fleet manager. In one transaction, it applies `TripLifecycle.closeAfterRecovery`, which **records the closing instant as the trip's actual end** (the version on `main` at `2691e726` still keeps the previous, normally null, `actualEnd`: Francisco, point 3), and records the `OVERTIME` intent (`C` = the earliest of the closing instant, `T` and `S`), plus exactly one deposit outcome: `DEPOSIT_CAPTURE` for an unreturned vehicle or `DEPOSIT_RELEASE` for a confirmed fault recovery (FR-007). Capture goes through its own settlement operation: `Settlement.onTripEnded` requests a release and is not reused for a capture. It is idempotent, and a stale retry cannot act on a later trip of the same vehicle.
- **FR-007** A fault recovery needs **both** a fault reported by the trip's user during the trip (WW-32) **and the operator's confirmation, at closure, that this fault caused the recovery** (PO, Q-05 option B, 2026-12-17). Confirmed: the deposit is released. Not confirmed, or no fault: the deposit is captured under BR12. The overtime stop `S` (R-4) does not depend on this confirmation: it follows from the fault report and the GPS proof alone, and is never retroactive.
- **FR-008** The in-app operator alert for an overdue trip is the recovery ticket itself: it appears in the fleet ticket list and in the dashboard's ticket panel (WW-26 AC4). No separate alert channel (PO, Q-06, 2026-12-17).
- **FR-009** The vehicle is never commanded remotely (no such operation exists, and none is added).
- **FR-010** The vehicle after recovery (gap Q88-4): the closure calls a new `fleet.api.VehicleHubs.recoverFromTrip(UUID vehicleId)`, implemented by `VehiclePlacementService` (technical agreement from Francisco, fleet owner, 18 Dec, under these conditions):
  - it moves the vehicle from `IN_USE` to `MAINTENANCE` at the operator's location, with no current hub and no relocation destination;
  - it keeps the organization allocation and the active flag;
  - it runs in the caller's transaction (`MANDATORY`), in tenant scope, under the vehicle row lock;
  - it refuses incompatible states and vehicles of another organization;
  - it is idempotent and records exactly one `TRIP_ENDED` lifecycle transition (for WW-90); the retry guard is at the trip boundary, so a stale request cannot affect a later trip;
  - resolving the recovery ticket does not release the vehicle from maintenance by itself;
  - the reassignment of future bookings from R-4 is kept and not duplicated with WW-32.

**Key entities:** `OvertimePolicy` (the pure function), `LedgerEntry` (`OVERTIME`, `DEPOSIT_CAPTURE`, existing in WW-87), `OverdueCandidate` (WW-88), a `RECOVERY` ticket (WW-116).

## Success criteria

- **SC-001** Every example in US1 to US4 holds in unit, integration and acceptance tests, with the oracle values reviewed by Afonso.
- **SC-002** A jqwik property over random `E`, `D`, end, extension instant and `S`: amount = `ceil(max(0, min(end, T, S) − (E + G)) / 15 min) × 200`, never negative, never more than the cap at `T`, and monotonic in the end time. Examples pin the exact grace boundary and a sub-second delay (Q-02).
- **SC-003** PIT mutation score on `billing.domain` at the project threshold (Jira).
- **SC-004** 100 forced retries and timeouts give 0 duplicate operations (SLO7, P-5).
- **SC-005** Running the overdue job twice gives one transition and one ticket (concurrency test with two threads).
- **SC-006** With more than 200 active trips that are not overdue yet, an overdue trip is still found in the same run (no starvation).
- **SC-007** No trip ever has both a `DEPOSIT_CAPTURE` and a `DEPOSIT_RELEASE` operation.

## Proposed Xray Tests

WW-122 is the umbrella. These per-criterion Tests are **to be created by Nuno**; no key is assumed here:

- AT-US26-AC1: grace and blocks;
- AT-US26-AC2: one operation, idempotent;
- AT-US26-AC3: cap and overdue;
- AT-US26-AC4: capture on closure;
- AT-US26-AC5: never shut down;
- AT-US26-R4: fault recovery.

Tags: `@REQ_WW-118`, plus one `@TEST_` per scenario once the keys exist.

## Review questions (owner named; no outcome assumed)

| Id | Question | Owner | Outcome or proposal |
|---|---|---|---|
| Q-01 | `TripEndFacts.fullHubExtensionGranted` is a boolean. R-2 needs to know whether it was granted before `T` | Afonso (WW-88) | `Instant fullHubExtensionAt`. Francisco (18 Dec): a technical consequence of Appendix C.1 D-06/P-2/R-2/R-3 (an extension after `T` must not raise the frozen charge, which a boolean cannot tell), not a new business parameter. Still to be applied in WW-88 (#162) by Afonso. Francisco (19 Dec, [#175 comment](https://github.com/Amorim3000/work-wheels/pull/175#issuecomment-7870214876)) repeats it: coordinate the interface change with the WW-88 owner and test the boundary (extension granted just before and just after `T`) **Decided 19 Dec (PO, #175):** replace the boolean with `Instant fullHubExtensionAt`, so the moment the value freezes is respected. |
| Q-02 | Is the delay measured to the second, or rounded to whole minutes? | PO | **Decided (A), 17 Dec:** `Instant` precision; exactly at the end of grace costs nothing |
| Q-03 | Q88-3: the user returns an `OVERDUE` trip | PO, Afonso | **Decided (A), 17 Dec:** allowed; capped overtime; deposit released; recovery ticket closed automatically and recorded in its history |
| Q-04 | Priority and deadline of the recovery ticket | PO | **Decided (A), 17 Dec:** P1, blocking, 4 h from ticket creation; global defaults in the MVP |
| Q-05 | How the closure knows it is a fault recovery (release) rather than an unreturned vehicle (capture) | PO | **Decided (B), 17 Dec:** the operator confirms at closure; the overtime stop keeps the R-4 rule without backdating |
| Q-06 | Where the operator sees the overdue alert (also W28-D3) | PO | **Decided (A), 17 Dec:** the recovery ticket in the ticket list and the dashboard ticket panel |
| Q-07 | Q88-4: the vehicle after `closeAfterRecovery` stays `IN_USE` with no hub | Francisco (fleet), Afonso; PO for the state after a recovery without a fault (Product Specification check below) | **Technical agreement from Francisco, 18 Dec**, with the conditions in FR-010, repeated on 19 Dec (#175): apply the overdue threshold before limiting or paging, keep tenant isolation and the transaction and lock order. Afonso still to confirm for WW-88 **Decided 19 Dec (PO, #175):** `VehicleHubs.recoverFromTrip` with the FR-010 safeguards (`IN_USE` → `MAINTENANCE`, no hub, organization and `active` kept, transaction and lock order, tenant isolation, idempotency). |
| Q-08 | P-1 open point in `ww118-handoff.md`: is overtime captured from the deposit hold or charged as its own operation? | Nuno, Afonso | **Answered (18 Dec, Francisco's source check; repeated 19 Dec in #175, adding that overtime already accrued is kept when R-4 stops it and that capture and release stay mutually exclusive):** its own `OVERTIME` operation, billed to the department (ADR 0007); the hold stays only the deposit. Product Specification §3.2.6 BR12–BR14 and Appendix C.1 D-08 define separate hold, release, capture and overtime operations; the PO accepted separate overtime in WW-87 Q-14 ([#125 comment](https://github.com/Amorim3000/work-wheels/pull/125#issuecomment-7697322367)) |
| Q-09 | Module placement of the overdue job without a `booking ↔ maintenance` cycle | Nuno, Afonso | Plan decision: the job lives in `booking.application` and opens the ticket through a new `MaintenanceApi.openRecoveryTicket`. Francisco supports it (19 Dec, #175, technical recommendation); **Confirmed by Afonso in the review of #181 (20 Dec).** |
| Q-10 | The shape of `OverdueCandidate` and `TransitionOutcome` (WW-87/88, now on `main`) | Nuno | Proposal: accept both, with the candidate query fixed as in FR-004. Francisco supports both (19 Dec, #175, technical recommendation); **confirmed by Afonso in the review of #181 (20 Dec)** |
| Q-11 | Product Specification §3.2.6 ("Full-hub extensions and short-duration cap interaction remain open") and Appendix B ("define cap for very short bookings") leave the cap of a very short booking open. The edge case above (booked duration ≤ grace: overdue with no overtime) is this spec's reading, not a PO decision | PO (Afonso) | Proposal: keep the formula (no special case); the PO confirms or sets a minimum cap **Decided 19 Dec (PO, #175):** keep the formula, no special case and no minimum cap. `OVERDUE` is independent of the overtime charge, so a trip can be `OVERDUE` with `OVERTIME = €0` when the threshold is reached before the grace ends. |

**Findings from #162 to fix there, not here** (Francisco, review of #159, 18 Dec): `closeAfterRecovery` must set the closing instant as `actualEnd`; capture and release must be exclusive per trip; the overdue candidate query must not limit before the threshold; `TripEndFacts` must carry the extension instant. These are owned by Afonso (WW-87/88).

**Still open on `main` at `2691e726`** (code read on 19 Dec, after #162 and #174 merged):
- `Trip.closeAfterRecovery()` copies the previous `actualEnd`; `TripLifecycle.closeAfterRecovery(UUID)` takes no closing instant.
- `JdbcTripRepository.findOverdue` selects `status='IN_PROGRESS' AND planned_end<now ORDER BY planned_end,id LIMIT 200`, so the overdue threshold is applied after the limit (SC-006 starvation).
- `billing.api.TripEndFacts` still has `boolean fullHubExtensionGranted`. The instant already exists inside booking: `TripFacts.fullHubExtensionAt` and `OverdueCandidate.fullHubExtensionGrantedAt`.
- `DEPOSIT_CAPTURE` is declared in `EntryKind` but never written, so capture/release exclusivity is still to build (WW-118 slice 3, SC-007).

## Product Specification check (19 Dec)

Checked against the [Product Specification](https://docs.google.com/document/d/18p4Uql2_2QI4oAJW3QtpVEb1s9XcJhCKSQe9QsCZ5wk/edit) (read 19 Dec): §3.2.1 table 3.1, §3.2.6 BR12–BR15 and BR25 with its example, §3.3.2, table 3.8, Appendix B and Appendix C.1 (D-04/R-4, D-06/P-1/P-2/R-2/R-3, D-08).

**Matches:** the defaults (grace 10 min, €2 per started 15 min, `F = 2`, deposit €10); blocks counted from the effective grace end, 25 min with the full-hub extension, once per trip and not after the threshold (D-06, US1.2, US1.3); the §3.2.6 example (60-min booking: 0 at +10 min, one block at +11 and +18 min, overdue at +60 min); R-2 (€4, not €12, US2.1); one `OVERTIME` operation per trip with the key trip + kind (BR14, D-08); the charge billed to the department (BR15); a frozen threshold that later extensions cannot move (BR25); capture on the closure of an unreturned vehicle and release on a valid return (BR12); the R-4 stop after one stationary minute, keeping earlier overtime; no remote shutdown (BR25). The BR13 warnings belong to WW-88 (its US5), not here.

**Differences, each for the PO:**
1. **Fault recovery needs the operator's confirmation (FR-007).** The Product Specification says to release the deposit on "operator closure of a reported-fault recovery" (BR12, D-04/R-4) and does not mention a confirmation. The PO added it on 17 Dec (Q-05 B), after the 16 Dec text. This spec follows the later decision; the PO should update BR12 and R-4 in the Product Specification (AGENTS.md: record the contradiction).
2. **The vehicle after an overdue recovery without a fault (FR-010, Q-07; decided by the PO on 19 Dec: `MAINTENANCE`, no hub).** The Product Specification sends the vehicle to maintenance after a recovery only for a blocking fault (table 3.8, D-04). For an unreturned vehicle without a fault it says nothing, and §3.3.3 says exceptional transitions are "not silently defined by the first implementation" (Appendix B). Francisco's agreement is technical; the state itself (`MAINTENANCE` at the operator's location) needs the PO (Q-07).
3. **The cap of very short bookings** (Appendix B): decided by the PO on 19 Dec, keep the formula, no minimum cap (Q-11).

## Assumptions

- `RuleDefaults` holds the grace, the rate and `F`; they are not editable per organization in WW-23 (RQ-05/RQ-09, pending PO). If they become editable, the function receives them as parameters and nothing else changes.
- Amounts are sandbox values with no monetary effect (ADR 0012).
- The WW-87/88 interfaces named here may still change before they reach `main`. This spec cites them as proposals, and the plan pins them once they are merged.
