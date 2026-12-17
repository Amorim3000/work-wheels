> Status: **Draft / Pending independent approval. Approver: none.** Owner: booking (this story owns this file: `TripReads`, `TripLifecycle`, the transition owners and the start part of the aggregate; WW-88 contributes methods and does not restate them; WW-118 calls the hooks). Java port contract; nothing exists yet.

# Trip aggregate and lifecycle contract

## Aggregate (`booking.domain.Trip`, no Spring or JPA)
State `STARTING → IN_PROGRESS | START_FAILED`; `IN_PROGRESS → COMPLETED | OVERDUE`; `OVERDUE → RECOVERED | COMPLETED`. Transitions are methods that refuse illegal moves and return the new state; persistence applies them under the trip row lock. Columns and invariants: [../data-model.md](../data-model.md).

| Transition | Owner of the code | Caller |
|---|---|---|
| `STARTING → IN_PROGRESS` (`activate`) | **WW-87 only** | Tx2 of the start |
| `STARTING → START_FAILED` (`fail`) | **WW-87 only** | Tx1/Tx2 failures, the shared cancel step, the clock's no-show release |
| `IN_PROGRESS → COMPLETED`, `OVERDUE → COMPLETED` | WW-88 (the return; PO decision Q88-3 in PR #126 permits an overdue return and releases the deposit) | the user's return |
| `IN_PROGRESS → OVERDUE`, `OVERDUE → RECOVERED` | `TripLifecycle` (below), implemented by WW-88 with the return | WW-118's jobs |

`activate(now, hub)` needs hold `SUCCEEDED`, the attempt requested before the booking's `no_show_deadline` (grace proposal, spec FR-87-10) and a usable vehicle; it sets `actual_start`, `planned_end = booking.end_at`, `start_hub_id`. `Trip.startAttempt(booking, vehicle, now)` sets `start_requested_at`.

## Port: `booking.api.TripLifecycle` (hooks for WW-118; text here, implemented by WW-88)
- `TransitionOutcome markOverdue(UUID tripId, Instant at)` and `TransitionOutcome closeAfterRecovery(UUID tripId, Instant at)`.
- `TransitionOutcome` = `TRANSITIONED`, `UNCHANGED` (already in the target state), `NOT_ACTIVE` (the trip is not in a state the move starts from).
- `Propagation.MANDATORY`, caller bound to the trip's organization scope, **trip row lock only**, refusal as a returned outcome, never an unchecked exception for an expected state. A second call yields `UNCHANGED`.
- Pending Nuno: the outcome enum and `overdueCandidates` shape; recovery gap Q88-4 (nobody owns the vehicle effect of `closeAfterRecovery`, so `RECOVERED` has no vehicle change today). Q88-3 is resolved by the PO decision in PR #126.

## Port: `booking.api.TripReads`
Every read applies the single predicate "product trip" = status in (`IN_PROGRESS`, `OVERDUE`, `COMPLETED`, `RECOVERED`). `STARTING` and `START_FAILED` never leave `TripReads`. Contract test shared with WW-24 and WW-89.
- `Optional<ActiveTrip> activeTripOf(String subject)` → trip `IN_PROGRESS` or `OVERDUE`. Backs `PersonBookingsPort.hasActiveTrip` (plain read; safe because start takes the account `SHARE` lock and WW-86 deactivation takes `UPDATE`).
- `Optional<TripStatus> productTripStatusOfBooking(UUID bookingId)` → read under the booking lock; backs WW-31's answers (below).
- `List<OverdueCandidate> overdueCandidates(Instant now, int limit)` → trips `IN_PROGRESS` with `planned_end < now`; record `OverdueCandidate(tripId, organizationId, plannedEnd, bookedDuration, fullHubExtensionGrantedAt)` (five fields; `organizationId` because the job runs each row under its organization; shape pending Nuno); WW-118 applies its own rule F. The listing follows the job pattern of [../plan.md](../plan.md) §4.
- `historyOf(String subject, cursor, int size)` → added by WW-88 for WW-89 (result and cursor types defined in branch `WW-88-end-use`, `specs/WW-88-end-use/`).
- **There is no `completedTrips` here.** The only completed-trip read is `booking.api.CompletedTrips.between(UUID organizationId, Instant from, Instant to)` with WW-88's boundary semantics (branch `WW-88-end-use`, `contracts/completed-trip-facts.md`).

## `GET /api/v1/trips/{id}`
Route, role entry, 404 policy and base `TripView` belong to this story: [trip-start-api.md](trip-start-api.md). WW-88 adds `returnBy`, `actualEnd`, `endHubId` and the AC6 warnings.

## Booking status after a trip, and WW-31
The booking stays `STARTED` after its trip ends (no `COMPLETED` booking status). WW-31's change and cancel (step 6) read `productTripStatusOfBooking` under the booking lock: `IN_PROGRESS` or `OVERDUE` → `409 BOOKING_IN_PROGRESS` with `tripId`; `COMPLETED` or `RECOVERED` → `409 BOOKING_ALREADY_USED`. If WW-31 merges before this story, `STARTED` is unreachable and WW-31 answers `BOOKING_IN_PROGRESS` without `tripId`; this story's PR wires the read (task T036). The start route uses the same read for its own refusal (trip-start-api.md, `BOOKING_ALREADY_USED`).

## `PersonBookingsPort` and the shared per-booking cancel step
WW-30 owns the one adapter `booking.adapter.PersonBookingsAdapter` and the application service `booking.application.BookingCancellation` (`cancelAllOf(subject)`; WW-31 adds `cancelOne`); text in branch `WW-30-booking`, `specs/WW-30-booking/contracts/booking-ports.md`. This story **extends the one shared per-booking step**, used by both paths and by the no-show release:
- a `STARTING` attempt → `START_FAILED(BOOKING_CANCELLED)` (or `BOOKING_RELEASED` for the clock) and `Deposits.requestRelease(tripId, reason)` in the same transaction;
- a `RESERVED` vehicle → `FleetApi.releaseReservation(vehicleId)`, only when no other `CONFIRMED` booking of that vehicle has `start_at <= now`, checked under the vehicle lock.
Lock set (I2): bookings of the subject ascending → their `STARTING` attempts ascending → vehicles ascending → writes → ledger. `MANDATORY`. Idempotent: a second call cancels 0.
`hasActiveTrip(subject)`: WW-30's interim `EXISTS booking STARTED` is replaced by `TripReads.activeTripOf(subject).isPresent()`; one shared `PersonBookingsPortContractTest`. During `STARTING` it is false, so a deactivation cancels the booking and the attempt.

## Interfaces consumed (not owned)
`billing.api.Deposits` and `Settlement` (this story, [billing-ledger-and-deposits.md](billing-ledger-and-deposits.md)), `fleet.api` (this story implements; fleet owns; [fleet-vehicle-effects.md](fleet-vehicle-effects.md)), `organization.api.UseRulesApi.rulesFor`, `MembershipService.bookingDepartmentOf`, `telemetry.api.LatestTelemetryQuery` + `FreshnessPolicy` (booking → telemetry is outside Product Specification Table 4.4: flagged, `review-questions.md` Q-22), and from WW-30: the booking table, `HubVehicles.candidates`/`candidate`, `VehicleSelector`, `BookingReassignment.reassignBooking`, `CreateBooking.create`, `RefusalClassifier`, `AccountGuard` (cross-story contracts to confirm: `review-questions.md` CS-1..CS-6).

## Contract tests (planned)
Illegal transition table; activation without a `SUCCEEDED` hold impossible (property test over event orders); `TripReads` hides `STARTING`/`START_FAILED`; `hasActiveTrip` during `STARTING` is false; `markOverdue` twice yields one transition (with WW-118); `PersonBookingsPortContractTest` shared with WW-30/WW-31.
