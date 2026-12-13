> Status: Draft / Pending independent approval. Approver: none. WW-88 side of the hand-off to WW-118 (overtime and overdue, assignee Nuno Carvalho Costa). Nothing here is agreed with Nuno: it is a developer-to-developer proposal. The interface texts live in WW-87 (branch `WW-87-start-use`, `specs/WW-87-start-use/contracts/`); this file only says what WW-88 implements and what it adds.

# Contract: hand-off between WW-88 (return) and WW-118 (overtime, overdue, recovery)

**Rule of the split** (Jira WW-88: "Overtime is in WW-118"; Jira WW-118: "Out of scope: return and deposit release (WW-88)"): WW-88 owns the return, the full-hub extension, the deposit **release request** and the trip transitions it causes. WW-118 owns the overtime amount (`OVERTIME` operation, P-1/P-2 in PR #80), the overdue detection job, the recovery ticket, and the capture on operator closure. The ledger and the Stripe client are WW-87's billing module; their contracts are referenced, never copied here.

## Who calls whom

| Direction | Call | Text in | When | Transaction |
| --- | --- | --- | --- | --- |
| booking → billing | `Settlement.onTripEnded(TripEndFacts)`, which calls `Deposits.requestRelease(tripId, TRIP_ENDED)` | WW-87 `billing-ledger-and-deposits.md` | once per completed return, inside the end transaction, after the trip row is `COMPLETED` | caller's (`MANDATORY`); `ledger_entry` is the **last lock**; no Stripe call |
| WW-118 job → booking | `TripReads.overdueCandidates(Instant now, int limit)` | WW-87 `trip-lifecycle.md` | scheduled, injected `Clock` | read-only |
| WW-118 job → booking | `TripLifecycle.markOverdue(UUID tripId, Instant at)` | same | delay reached `(F − 1) × booked duration` (BR25) | booking transaction: trip row only |
| WW-118 operator flow → booking | `TripLifecycle.closeAfterRecovery(UUID tripId, Instant at)` | same | operator closes after recovery | booking transaction: trip row only |
| billing → provider | release / overtime / capture execution | WW-87 | after commit, by billing's worker and reconciler | **no** transaction, no locks |

booking never calls WW-118 code directly; WW-118's job and operator flow call booking's `api` (if `WW-118` lives in `maintenance`, avoid a `booking <-> maintenance` module cycle by either hosting the overdue/recovery orchestrator in `booking` calling `MaintenanceApi` or using domain events, and enforce `!maintenance.. -> booking..` in `MaintenanceArchitectureTest`). Billing never reads booking tables or `booking.api` (it depends only on `organization.api.TenantContext` and the JDK `Clock`; no shared-kernel package exists, and a `BillingArchitectureTest` is planned in WW-87 to forbid billing → booking), so everything it needs is in `TripEndFacts`.

## What WW-88 does with `onTripEnded`

`TripEndFacts(tripId, organizationId, departmentId, plannedEnd, actualEnd, bookedDuration, fullHubExtensionGranted, wasOverdue)` and `onTripEnded` are defined in WW-87's billing file; the fields are WW-88's.

- **WW-88 delivers (I4 first slice):** the call, with the facts. `onTripEnded` delegates to `requestRelease(tripId, TRIP_ENDED)` (outcomes `QUEUED`, `ALREADY_QUEUED`, `NOTHING_HELD`). Nothing is inserted if the hold is `FAILED`, `CLOSED` or absent. **`NOTHING_HELD` at return is an anomaly** (WW-87 I-T1; under D-16 an active trip has an accepted hold): metric: the metric of WW-87's `Settlement.onTripEnded` (`workwheels.billing.release.nothing_held`), plus its alert; the return is not blocked (Q88-6).
- **WW-118 extends the same method** with the single `OVERTIME` intent computed from the facts (blocks after the grace, grace 10 min, +15 min when `fullHubExtensionGranted`, one operation per trip, department from `departmentId`, cap at the overdue threshold). Until WW-118 lands, a late return carries no charge: WW-88 can be accepted without WW-118. Nuno's agreement to the extension is pending.
- Whether overtime is captured from the deposit hold or charged separately (P-1 in PR #80; Jira WW-118 AC3) is open, Nuno and Afonso. Because the key is `trip + kind`, both options keep `UNIQUE(trip_id, kind)` valid.
- `wasOverdue = true` when the user returns an `OVERDUE` trip (Q88-3): WW-118 decides what happens to the recovery ticket and whether the deposit is still released (BR12 captures only on operator closure after recovery). Until decided, the proposal is: user return → release, recovery ticket closed by WW-118 through an event.
- Failure: a technical exception rolls the whole return back, the user retries, and the repeat is safe (`requestRelease` is idempotent). The method contains only database work and pure calculation, so that a WW-118 defect cannot block returns for long: contract test.

## `TripLifecycle` and `TripReads`: what WW-88 implements

Signatures, `TransitionOutcome {TRANSITIONED, UNCHANGED, NOT_ACTIVE}` (`UNCHANGED` = already in the target state) are in WW-87's `trip-lifecycle.md`; the `OverdueCandidate` record is `OverdueCandidate(tripId, organizationId, plannedEnd, bookedDuration, fullHubExtensionGrantedAt)` (five fields; the shape is pending Nuno, Q88-4) because the job must run under each row's organization. WW-88:

- implements `markOverdue` (`IN_PROGRESS → OVERDUE`) and `closeAfterRecovery` (`OVERDUE → RECOVERED`; department usage then excludes it, XD-19), conditional update on status, **trip row lock only**; a return that committed first wins and `markOverdue` answers `NOT_ACTIVE`; a return after `markOverdue` is still accepted (Q88-3, `OVERDUE → COMPLETED`, pending Nuno);
- implements `TripReads.overdueCandidates` (`IN_PROGRESS` with `planned_end < now`, index `(status, planned_end)`; WW-118 applies the factor F; the extension does not move the threshold, D-06) and adds `TripReads.historyOf(String subject, @Nullable Instant cursorActualStart, @Nullable UUID cursorTripId, int limit)` returning `TripHistoryPage` ordered by `actual_start DESC, id DESC` for WW-89 (owner subject only);
- does not touch the vehicle, the hub or the ledger in the two transitions.

**Scope pattern for WW-118's job (request to Nuno):** the listing runs in its own short read-only transaction in system scope (`TenantContext.system(() -> tx.execute(...))`, pattern of `JdbcMembershipService.inSystemScope`); each row is then processed in a new transaction opened under `TenantContext.call(Scope.of(row.organizationId()), …)`; the organization comes from the listed row, never from a payload; system scope is not authorization (XD-16).

**Gap (Q88-4):** after `closeAfterRecovery` the vehicle is still `IN_USE` with no hub and nothing in `fleet.api` moves it (`placeFromOperatorLocation` refuses `IN_USE`). Proposal for Nuno and Francisco: a fleet operation `recoverFromTrip(vehicleId)` that sets the vehicle to `MAINTENANCE` at the operator's location (`currentHub` null, D-05), called by WW-118's operator flow in its own transaction. WW-88 does not build it; nobody owns it yet.

## Lock order for the shared transitions

`booking → trip → vehicle → hub → ledger_entry`. `markOverdue` and `closeAfterRecovery` take only the trip row. A return and `markOverdue` therefore serialise on the trip row.

## Approval and contract tests

Approval: none; Nuno (WW-118), WW-87 developer, Francisco as reviewer. Planned contract tests: `markOverdue` twice → one transition and `UNCHANGED` (and one recovery ticket, WW-118 AC3 design); return versus `markOverdue` both orders; `onTripEnded` twice → one release row; facts carry the extension flag; `onTripEnded` with a failing provider stub does not fail; `NOTHING_HELD` does not block the return.
