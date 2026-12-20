# Implementation Plan: WW-118 — Overtime charges and overdue trips

**Spec:** [spec.md](spec.md) | **Status:** Draft for approval (not approved); PO decisions of 19 Dec (Q-01 `fullHubExtensionAt`, Q-07 `VehicleHubs.recoverFromTrip`, Q-11 no minimum cap) applied to the spec | **Written:** 2026-12-18, against the code of #162 at `f0273984`. **Rechecked:** 2026-12-19 against `main` at `2691e726` (#162, #174 and #154 merged): every interface in the table below is unchanged.

Drafted by Claude Code at Nuno's request, so the plan is ready when the spec is approved. Implementation starts only after:
- human approval of the spec and of this plan (QA Manual §2.3);
- the independent test design (critical feature, D16).

#162 (WW-87/88) and #154 (WW-28) are on `main`. Every interface named below was read at `f0273984` and read again on `main` at `2691e726`; none changed.

## Approach

Three slices, each with its own tests, in this order:
1. **Overtime amount at the end of a trip** (US1, US2.1). This is a pure function plus a ledger intent in the WW-88 end transaction.
2. **Overdue job and recovery ticket** (US2.2–US2.5, FR-004a). This also persists the fault-stop instant `S`.
3. **Closure by the operator** (US3, US4.5–US4.6). This covers the capture or release decision and the vehicle after recovery.

Slice 1 is useful on its own, because WW-89 can show the charge. If time runs short, slices 2 and 3 are the parts the PO can defer.

## What exists on `main` and what changes

| Element (module) | On `main` (`2691e726`) | Change for WW-118 | Owner of the change |
|---|---|---|---|
| `billing.api.TripEndFacts` | `boolean fullHubExtensionGranted`, `boolean wasOverdue` | replace the boolean with `Instant fullHubExtensionAt` (nullable). Add `Instant overdueThreshold` and `Instant overtimeStoppedAt` (nullable) | Afonso for the record, as Q-01 asks; WW-118 adds the two fields |
| `billing.api.Settlement` | `ReleaseOutcome onTripEnded(TripEndFacts)` (release only) | `onTripEnded` also records the `OVERTIME` intent when the amount is above 0. New method `onTripRecovered(TripRecoveryFacts)` that records `OVERTIME` plus exactly one of `DEPOSIT_CAPTURE` or `DEPOSIT_RELEASE` | WW-118 |
| `billing.domain.EntryKind` | `DEPOSIT_HOLD`, `DEPOSIT_RELEASE`, `DEPOSIT_CAPTURE`, `OVERTIME` | none: the kinds already exist | — |
| `billing.application.Reconciler` | retries holds and releases after commit | also executes `OVERTIME` (a charge) and `DEPOSIT_CAPTURE` (a capture of the existing PaymentIntent), with keys `trip:<id>:OVERTIME` and `trip:<id>:DEPOSIT_CAPTURE` | WW-118 |
| `booking.api.TripLifecycle` | `markOverdue(UUID)`, `closeAfterRecovery(UUID)` returning `TransitionOutcome` | `closeAfterRecovery(UUID tripId, Instant closedAt, boolean faultConfirmed)`. It sets `actualEnd = closedAt` (Francisco, point 3) | WW-118, agreed with Afonso |
| `booking.api.TripReads.overdueCandidates()` | `TripQueryService`, limits to 200 rows before the threshold | the threshold `now >= plannedEnd + (F − 1) × D` is applied in SQL, then paged (FR-004, SC-006) | WW-118 |
| `booking.domain.Trip` | `markOverdue()`, `closeAfterRecovery()` | `recordOvertimeStop(Instant s)`, set once (FR-004a). `closeAfterRecovery(closedAt)` | WW-118 |
| `fleet.api.VehicleHubs` | no recovery operation | `recoverFromTrip(UUID vehicleId)`, implemented by `VehiclePlacementService` with the conditions of FR-010 | WW-118, agreed with Francisco (Q-07) |
| `maintenance.api.MaintenanceApi` | `hasUnresolvedBlockingTicket` | `openRecoveryTicket(UUID vehicleId, UUID tripId)` (system actor, P1, blocking, 4 h). `closeRecoveryTicketOnReturn(UUID tripId)` (Q-03). `firstFaultReportedBy(UUID vehicleId, String subject, Instant from)` returning `Optional<Instant>`, read from the `REPAIR` tickets that the WW-32 fault report opens, whose `created_by` is the reporter | WW-118 |
| `telemetry.api.LatestTelemetry.stationaryProofAt` | on `main` (#154) | used as is | — |

## Data

One migration, `V30__overdue_recovery.sql` (merge order agreed in the review of 20 Dec: V28 is WW-90 #179, V29 is WW-28 #180, V30 is this story #181):
- `trip.overtime_stopped_at timestamptz NULL`, written once (FR-004a).
- Exclusive deposit outcome: a partial unique index `uq_ledger_deposit_outcome` on `ledger_entry (trip_id)` for `DEPOSIT_RELEASE` and `DEPOSIT_CAPTURE`, so the ledger refuses a second outcome of the other kind (SC-007, Francisco's point 3). It replaced the first draft's `trip.deposit_outcome` column; the PO confirmed it on 20 Dec (W118-F-05).
- `ticket_report`: a user's fault report deduplicated into another reporter's unresolved ticket, so R-4 and Q-05 still see that this user reported the fault (review of #181, 20 Dec).
- `maintenance_ticket.trip_id uuid NULL` with a unique partial index on unresolved `RECOVERY` tickets per trip. This correlates the ticket to the trip (FR-005). The existing per-vehicle-and-category uniqueness of WW-116 still applies.
- RLS: the new columns inherit the policies of their tables; `ticket_report` follows its ticket, like `ticket_event`.

## Module boundaries and lock order

- The overtime function `OvertimePolicy` lives in `billing.domain`: pure, no Spring, JPA or clock (FR-001). Its parameters come from `organization.api.RuleDefaults`.
- The overdue job `OverdueJob` lives in `booking.application` (Q-09). It calls `MaintenanceApi.openRecoveryTicket`, and `telemetry.api.LatestTelemetryQuery` for `S`. There is no maintenance → booking dependency, so there is no cycle. This is checked by the existing ArchUnit rules.
- Lock order in every transaction that touches several rows: trip, then vehicle, then ticket, then ledger (FR-004). The job processes one candidate per transaction, under that candidate's organization scope.
- Provider calls (charge, capture, release) never run inside a transaction. The reconciler executes them after commit, as in WW-87.

## API

- `POST /api/v1/trips/{id}/recovery` (fleet manager of the operator organization). Body `{ "faultConfirmed": boolean }`.
  - 200 with the trip view;
  - 404 for an unknown or foreign trip;
  - 409 `TRIP_NOT_OVERDUE`;
  - a repeat returns the same body (D-08).
- No change to the employee end endpoint: a return from `OVERDUE` is already accepted (WW-88, Q88-3). It also calls `closeRecoveryTicketOnReturn` (Q-03).
- OpenAPI and `doc/content/architecture` updated with the endpoint and the two settlement operations.

## Tests (oracles from the independent test design; values from spec US1–US4)

| Level | What | Tool |
|---|---|---|
| Unit and property | `OvertimePolicy`: every US1/US2.1/US4 example, the exact grace boundary, a 1 ms delay, D ≤ G, early return; property of SC-002 | JUnit, jqwik |
| Mutation | `billing.domain` at the project threshold (SC-003) | PIT |
| Integration | `Settlement.onTripEnded` and `onTripRecovered` against the ledger and the Stripe stub: one row per kind, no row for 0 blocks, capture and release exclusive (SC-007), provider down or slow | Testcontainers, stub |
| Integration | `OverdueJob` with an injected clock: run twice and two threads give one transition and one ticket (SC-005); 250 active trips not yet overdue do not starve one overdue trip (SC-006); `S` persisted once and never moved | Testcontainers |
| Integration | closure API: roles (403), foreign trip (404), repeat, capture versus release by `faultConfirmed`, vehicle moved to `MAINTENANCE` with no hub | MockMvc, Testcontainers |
| Integration | RLS on the new columns with the application role | Testcontainers |
| SLO7 | 100 forced faults and retries over end, closure and provider calls: 0 duplicate operations, with the negative control of WW-87 | `PaymentDuplicationIT` pattern |
| Acceptance | Cucumber scenarios `@REQ_WW-118`, one `@TEST_` per scenario after the Xray split of WW-122 | Cucumber |
| e2e | fleet manager closes an overdue trip from the ticket; axe check | Playwright |

Negative controls: for each fix of a #162 finding (capture/release exclusivity, threshold before the limit, `actualEnd` at closure), the new test is first run against the unchanged code and must fail.

## Risks

- **Changes to WW-88's code.** #162 and #154 are on `main`, but the `TripEndFacts` change touches WW-88's code. Mitigation: do the slice 1 changes to WW-88 as one small first commit, so Afonso can review them separately.
- **Time.** The sprint ends on 22 Dec. Slice 1 is the minimum useful part; the PO decides whether slices 2 and 3 move to the next iteration.
- **Stripe test mode.** Capture and charge are designed against the stub only. One recorded run with a test key, by a person, stays open, as for WW-87 (T053).
