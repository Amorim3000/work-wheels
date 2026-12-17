# Feature Specification: WW-118 — Overtime charges and overdue trips

**Feature branch:** `WW-118-overtime-overdue`
**Created:** 2026-12-17 | **Status:** Draft for approval (not approved) | **Assignee:** Nuno Costa | **Oracle reviewer:** Afonso Amorim (Jira: "Test oracles reviewed by Afonso", QA Manual D16)
**Input:** [WW-118](https://work-wheels-tqs.atlassian.net/browse/WW-118) (read 2026-12-17, last updated 2026-12-16): description, acceptance criteria and *Implementation details*. Decisions: [ADR 0012](../../doc/content/architecture/decisions/0012-deposit-overtime-and-overdue-trips.md), [I4 product decisions](../../doc/content/requirements/product-decisions-i4.md) D-06, D-08, P-1, P-2, R-2, R-3, R-4. Defaults: `organization.api.RuleDefaults` (on `main` since #111). Hand-off proposals written by the WW-87/WW-88 developer, **not on `main`, not agreed yet**: branch `WW-87-88-implementation`, `specs/WW-87-start-use/contracts/trip-lifecycle.md`, `billing-ledger-and-deposits.md` and `specs/WW-88-end-use/contracts/ww118-handoff.md`.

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

**Depends on (not on `main` on 2026-12-17):**
- WW-87 and WW-88: the trip aggregate, `TripReads`, `TripLifecycle`, `Settlement.onTripEnded`, the ledger and Stripe client. All of these are on branch `WW-87-88-implementation`, with no PR yet.
- WW-30: bookings, in PR #123.
- WW-32: the fault report (PR #128).
- WW-28: the GPS position and `stationaryFor` (PR #154).

WW-116 (tickets) is on `main`. Implementation can start only after WW-87/88 reach `main`. This spec can be approved before that.

## Terms

| Term | Meaning (source) |
|---|---|
| Planned end `E` | `trip.planned_end` = the booking's end (WW-87 `trip-lifecycle.md`) |
| Booked duration `D` | booking end − booking start (BR25) |
| Grace `G` | 10 min (`RuleDefaults.OVERTIME_GRACE`, BR13), plus 15 min once per trip if a full hub was met **before the overdue threshold** (D-06, P-2b, R-2) |
| Overdue threshold `T` | `E + (F − 1) × D`, `F = 2` (`RuleDefaults.OVERDUE_FACTOR`, BR25). A full-hub extension never moves it (D-06) |
| Charge end `C` | the earliest of: the actual end (return, or the operator's closure), `T` (the cap, R-2), and, for a fault recovery, the moment overtime stopped (R-4, below) |
| Blocks | started 15-minute blocks after the grace: `ceil(max(0, C − (E + G)) / 15 min)` (P-2a) |
| Overtime amount | blocks × 200 cents (`RuleDefaults.OVERTIME_RATE_CENTS_PER_15_MIN`), EUR, billed to the trip's department (ADR 0007, BR15) |
| Fault-stop moment `S` | the later of (a) the fault reported for the trip's vehicle during the trip (WW-32) and (b) the start of the first period of ≥ 1 min at the same GPS position after it (WW-28 `positionSince`) (R-4). It does not exist when either is missing |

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

1. *(R-4)* **Given** a reported fault and a vehicle at the same GPS position for ≥ 1 minute, **Then** no overtime accrues from `S`, and overtime accrued before `S` is kept.
2. *(R-4)* **Given** a reported fault and a vehicle still moving, **Then** overtime accrues as usual.
3. *(R-4)* **Given** a fault recovery, **When** the operator closes the trip, **Then** the deposit is **released** (`DEPOSIT_RELEASE`), not captured.

## Edge cases

- **Exact boundaries.** The delay is measured at `Instant` precision. Ending exactly at `E + G` costs 0; ending 1 second later is one started block. (The Jira examples use whole minutes; Q-02.)
- **Booked duration ≤ grace** (for example, 10 minutes with `G` = 10): `T ≤ E + G`, so the trip can become overdue without ever costing overtime. The formula gives 0; no special case is needed.
- **Early return** (`C < E`): 0 blocks.
- **A user returns an `OVERDUE` trip** (Q88-3, allowed by WW-88): the charge is the capped amount; the deposit is **released** (the user returned it; BR12 captures only on operator closure); the open recovery ticket is closed automatically, with a note in its history. *Proposal, Q-03.*
- **Overdue job versus a return in the same second:** they serialise on the trip row. The return wins if it commits first, and `markOverdue` answers `NOT_ACTIVE`. If `markOverdue` wins, the return is still accepted from `OVERDUE`.
- **Provider failure at the capture or the overtime charge:** the ledger row stays and the WW-87 worker or reconciler retries with the same key. The closure itself succeeds.
- **No GPS position** (simulator without GPS, or an old reading): the fault-stop moment `S` does not exist and overtime accrues as usual. This is the safe side for the operator; R-4 asks for the GPS condition.

## Requirements

- **FR-001** Overtime is a pure function `amount(E, D, actualEnd or closure, extensionAt?, S?)`, with the defaults of `RuleDefaults`, in `billing.domain`. It has no Spring, JPA or clock of its own (AGENTS.md).
- **FR-002** `Settlement.onTripEnded` records at most one `OVERTIME` intent per trip, in the end transaction (`MANDATORY`), only when the amount > 0. Key `trip:<id>:OVERTIME` (D-08). The Stripe call is made after commit by the WW-87 worker, never inside the transaction.
- **FR-003** The extension counts only if it was granted before `T` (R-2). `TripEndFacts` must carry the **moment** of the extension, not only a boolean (Q-01).
- **FR-004** An overdue job runs every minute with an injected `Clock`. It lists candidates in system scope (`TripReads.overdueCandidates`) and processes each row in its own transaction under that row's organization scope, the pattern requested in `ww118-handoff.md`. For each candidate whose delay is ≥ `(F − 1) × D`, it calls `TripLifecycle.markOverdue`. A `TRANSITIONED` outcome opens one `RECOVERY` ticket; `UNCHANGED` and `NOT_ACTIVE` do nothing.
- **FR-005** The recovery ticket is opened by the system actor (like the WW-28 telemetry tickets): kind `RECOVERY`, blocking, the trip's vehicle, and a description naming the trip. At most one unresolved `RECOVERY` ticket exists per vehicle, using the existing per-vehicle-and-category uniqueness of WW-116. Priority: Q-04.
- **FR-006** Closure of an `OVERDUE` trip by a fleet manager. In one transaction, it applies `TripLifecycle.closeAfterRecovery` and records the `OVERTIME` intent at the cap, plus `DEPOSIT_CAPTURE` for an unreturned vehicle or `DEPOSIT_RELEASE` for a fault recovery (R-4). It is idempotent.
- **FR-007** A fault recovery is a trip whose vehicle has a fault reported by the trip's user during the trip (WW-32). The closure decides capture or release from that fact, not from operator input. *Proposal, Q-05.*
- **FR-008** The in-app operator alert for an overdue trip is the recovery ticket itself: it appears in the fleet ticket list and in the dashboard's ticket panel (WW-26 AC4). No separate alert channel. *Proposal, Q-06; related to W28-D3.*
- **FR-009** The vehicle is never commanded remotely (no such operation exists, and none is added).
- **FR-010** The vehicle after recovery (gap Q88-4): the closure moves the vehicle to `MAINTENANCE` at the operator's location, through a new `fleet.api` operation. *Proposal, Q-07.*

**Key entities:** `OvertimePolicy` (the pure function), `LedgerEntry` (`OVERTIME`, `DEPOSIT_CAPTURE`, existing in WW-87), `OverdueCandidate` (WW-88), a `RECOVERY` ticket (WW-116).

## Success criteria

- **SC-001** Every example in US1 to US4 holds in unit, integration and acceptance tests, with the oracle values reviewed by Afonso.
- **SC-002** A jqwik property over random `E`, `D`, end, extension and `S`: amount = `ceil(max(0, min(end, T, S) − (E + G)) / 15 min) × 200`, never negative, never more than the cap at `T`, and monotonic in the end time.
- **SC-003** PIT mutation score on `billing.domain` at the project threshold (Jira).
- **SC-004** 100 forced retries and timeouts give 0 duplicate operations (SLO7, P-5).
- **SC-005** Running the overdue job twice gives one transition and one ticket (concurrency test with two threads).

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

| Id | Question | Owner | Proposal |
|---|---|---|---|
| Q-01 | `TripEndFacts.fullHubExtensionGranted` is a boolean. R-2 needs to know whether it was granted before `T` | Afonso (WW-88) | Replace it with `Instant fullHubExtensionAt` (already in `TripFacts`) |
| Q-02 | Is the delay measured to the second, or rounded to whole minutes? | PO | To the `Instant` (any second past the grace starts a block) |
| Q-03 | Q88-3: the user returns an `OVERDUE` trip | PO, Afonso | Capped overtime; deposit released; recovery ticket closed automatically |
| Q-04 | Priority and deadline of the recovery ticket | PO | P1 (4 h), blocking |
| Q-05 | How the closure knows it is a fault recovery (release) rather than an unreturned vehicle (capture) | PO | From a fault report by the trip's user during the trip (WW-32), not operator input |
| Q-06 | Where the operator sees the overdue alert (also W28-D3) | PO | The recovery ticket in the ticket list and the dashboard ticket panel |
| Q-07 | Q88-4: the vehicle after `closeAfterRecovery` stays `IN_USE` with no hub | Francisco (fleet), Afonso | New `fleet.api` operation `recoverFromTrip(vehicleId)` → `MAINTENANCE` at the operator's location (D-05) |
| Q-08 | P-1 open point in `ww118-handoff.md`: is overtime captured from the deposit hold or charged as its own operation? | Nuno, Afonso | Its own `OVERTIME` operation, billed to the department (ADR 0007). The hold stays only the deposit |
| Q-09 | Module placement of the overdue job without a `booking ↔ maintenance` cycle | Nuno, Afonso | Plan decision: the job lives in `booking.application` and opens the ticket through a new `MaintenanceApi.openRecoveryTicket` |
| Q-10 | The shape of `OverdueCandidate` and `TransitionOutcome` (both pending Nuno in WW-87/88) | Nuno | Accept both as proposed |

## Assumptions

- `RuleDefaults` holds the grace, the rate and `F`; they are not editable per organization in WW-23 (RQ-05/RQ-09, pending PO). If they become editable, the function receives them as parameters and nothing else changes.
- Amounts are sandbox values with no monetary effect (ADR 0012).
- The WW-87/88 interfaces named here may still change before they reach `main`. This spec cites them as proposals, and the plan pins them once they are merged.
