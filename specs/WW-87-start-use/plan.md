> Status: **Draft / Pending independent approval. Approver: none.** Nothing here ran. Companion of [spec.md](spec.md).

# Implementation Plan: WW-87 — Start a trip

Base `origin/main` 20e7711. Code references use the composed reference tree of Francisco's branches (merge of `WW-33-relocate-vehicles` a797945 and `WW-24-department-usage` 00954d9), paths relative to `app/backend/src/main/java/pt/ua/workwheels/`. **None of those branches is on main**: `booking`, `billing`, hubs, rules, accounts and `VehicleHubs` do not exist on main, so implementation starts only after Francisco's stack merges or from a local integration branch (see [handoff.md](handoff.md)). **Merge order:** any class in a `booking..` package fails `ArchitectureTest` (lines 116-150) until both ports (`PersonBookingsPort`, `VehicleBookingsQuery`) are implemented, so WW-30's first PR merges first; this story merges after it and before WW-88.

## 1. Architecture (modular monolith)

```
booking/   domain/       Booking, Trip, StartDecision, VehicleSelector (pure; shared with WW-30), TripStartPolicy
           application/  TripStartService, ImmediateUseService, BookingClock (job), StartAttempts (ports to its own persistence)
           adapter/      web (TripController), persistence (JDBC trip repo), jobs (scheduler wiring)
           api/          TripLifecycle, TripReads  (hooks for WW-88 / WW-118 / WW-89 / WW-24; text in contracts/trip-lifecycle.md)
billing/   domain/       LedgerEntry, EntryStatus, Kind, HoldProtocol (pure state machine)
           application/  Deposits (api impl), StripeClient (concrete class, RestClient), Reconciler, LeaseGuard, StripeBulkhead
           adapter/      persistence (JDBC ledger repo)
           api/          Deposits (incl. the single requestRelease), Settlement (WW-88 calls, WW-118 extends)
fleet/api  FleetApi.reserve / releaseReservation, VehicleHubs.leaveHubForTrip, four LifecycleCause values   (fleet owns; this story implements; A2, A3a, A4 of WW-30's required-api-additions.md)
```

- Booking ≠ Trip (ADR 0016). `trip` and `booking` live in `booking` (Table 4.4 [OFF]). `billing` depends only on `organization.api.TenantContext` and the JDK `Clock` (no shared-kernel package exists in the code); it never imports `booking` or reads its tables (it receives ids and amounts); a new `BillingArchitectureTest` forbids it. Booking → `telemetry.api` and → `maintenance.api` are outside Product Specification Table 4.4: flagged (Q-22).
- **No `PaymentGateway`.** `StripeClient` is one concrete class, no interface, no in-process fake. `ArchitectureTest` forbids `..application..` depending on `..adapter..`, so the class lives in `billing.application` (Spring `RestClient` is allowed outside `domain`; `organization/AuthentikClient` is the precedent for an HTTP client held by a module). Domain stays framework-free. If a reviewer reads that as an abstraction, the alternative is an interface named after Stripe's own operations with exactly one implementation; ADR 0019 asks that such a need be recorded when introduced (R-02, Q-09).
- Outbound HTTP only in `StripeClient`. Base URL, timeouts, API version and key come from configuration. The Stripe API version is pinned in configuration (the docs show dated versions) so a Stripe upgrade never changes behaviour silently.

## 2. Start flow (booking path)

**Lock order (one rule for every Booking/Trip story).** Global order: `account (SHARE for the acting user, UPDATE for admin) -> membership -> organization (SHARE inside lockQuota, UPDATE for allocation or capacity) -> department (UPDATE) -> maintenance advisory lock -> ticket -> booking -> trip -> vehicle (FOR NO KEY UPDATE) -> hub (FOR UPDATE) -> ledger_entry`; rows of one type ascending by id; `lockQuota` never after a booking, trip, vehicle or hub lock. Start takes no quota lock.

```mermaid
sequenceDiagram
    participant U as Employee
    participant T as booking (TripStartService)
    participant L as billing (Deposits)
    participant S as Stripe (test mode)
    U->>T: POST /bookings/{id}/trip
    T->>T: Tx1 [no Stripe]: account SHARE, booking UPDATE, checks, assigned vehicle locked and reserved, attempt STARTING, ledger PENDING (+lease token)
    T->>L: after commit: execute(entryId)
    L->>S: POST /payment_intents (create, key trip:ID:DEPOSIT_HOLD/create)   [skipped if provider_ref stored]
    L->>L: Tx: store provider_ref   (conditional on lease owner)
    L->>L: Tx: set confirm_requested_at   (conditional on lease owner and NO release row)
    L->>S: POST /payment_intents/{pi}/confirm (key .../confirm)
    alt requires_capture
        L->>L: Tx: ledger SUCCEEDED, lease cleared
        T->>T: Tx2 [no Stripe]: account SHARE, booking UPDATE, attempt UPDATE, vehicles asc, re-check, leaveHubForTrip, trip IN_PROGRESS, booking STARTED
        T-->>U: 201 trip
    else definitive refusal
        L->>L: Tx: ledger FAILED
        T->>T: Tx: attempt START_FAILED
        T-->>U: 409 PAYMENT_REFUSED
    else timeout / 5xx / 409 / unknown
        L->>L: lease released, ledger stays PENDING, next_attempt_at set
        T-->>U: 409 PAYMENT_PENDING
    end
```

Rules that make it safe:
1. **Intent before call, per call.** `PENDING` row (BR14) before `create`; `provider_ref` stored before `confirm` can exist; `confirm_requested_at` stored before `confirm` is sent. Therefore: *funds can be held only if a row with `provider_ref` and `confirm_requested_at` exists.* Recovery reads those two fields.
2. **No Stripe call inside a transaction or under a lock** (invariant I3, `UseRulesApi.lockQuota` javadoc).
3. **Activation is a user action.** The reconciler settles the ledger and voids; it never sends `confirm` and never activates a trip. Retrying `POST /bookings/{id}/trip` is how an accepted hold becomes a trip.
4. **Single flight, with an owner token.** The ledger row carries `lease_owner` and `lease_until`. Whoever sets them (conditional UPDATE) may call Stripe for that row; a second concurrent start finds the lease live and answers `409 PAYMENT_PENDING` immediately without calling Stripe. Lease = 2 × HTTP timeout + margin (default 45 s). A crash leaves a lease that simply expires. **Every `executeHold` write is conditional on `status = 'PENDING' AND lease_owner = :me AND lease_until > now()`**, so a flow that outlives its lease (GC pause, slow database) cannot overwrite the next owner. Zero rows → stop. The write that sets `confirm_requested_at` also requires that no `DEPOSIT_RELEASE` row exists for the trip: **`confirm` is never sent once a release row is visible**; a release that commits just after the check is cancelled by the reconciler (billing contract), so money is never held without a release path. This closes the race "cancel or deactivation between `create` sent and `create` answered".
4b. **Bulkhead and limits.** At most N concurrent Stripe calls process-wide; when none is free the hold is not attempted, the lease is released, the start answers `409 PAYMENT_PENDING`, the reconciler continues. Q-21 also sets a configurable rolling-window quota of 10 requests/60 seconds per subject shared by both start routes (`429 TOO_MANY_REQUESTS`), in-memory for the single-instance MVP, plus a separate cap of three refused payment attempts per booking (`START_ATTEMPTS_EXHAUSTED`).
5. **Parameters are frozen.** Amount, currency, payment method id and metadata come from the ledger row only. Stripe rejects a reused key with different parameters, and a rule change between attempt and retry must not change them.
6. **Refusal ends the attempt.** Stripe saves the result of the first execution (including errors) for 24 h and replays it for the same key. A declined `confirm` retried under the same key would replay the decline, so after `FAILED` the user's next tap creates a new attempt with a new trip id (Q-03). A **timeout** is different: nothing was saved on our side, a retry with the same keys returns the real result (replay) or executes once.

### Tx1 checks, in order (first failure wins, whole transaction rolls back)
0. Shared per-subject rate limit (429) and key syntax; before any lock.
1. Account `ACTIVE` (`organization.api.AccountGuard.requireActiveShared(subject)` + `Role.EMPLOYEE` check via `bookingDepartmentOf`, `SELECT status FROM account WHERE subject=? FOR SHARE`; CS-4) else **`409 ACCOUNT_DEACTIVATED`** (or `403 ACCESS_DENIED` if `EMPLOYEE` was removed). A deactivated token normally never gets here: the role gate answers `403 ACCESS_DENIED`.
2. Booking by id for the caller, `FOR UPDATE`; not owned or not found → 404.
3. Booking `STARTED` with an `IN_PROGRESS` or `OVERDUE` trip → return it (`200`), no side effect; trip `COMPLETED` or `RECOVERED` (read through `TripReads.productTripStatusOfBooking`) → `409 BOOKING_ALREADY_USED`. `CANCELLED` → `409 BOOKING_CANCELLED`; `RELEASED` → `409 BOOKING_RELEASED`.
4. `now < start_at` → `409 START_WINDOW_NOT_OPEN`. Check for an active `STARTING` attempt **before** rejecting `now >= no_show_deadline`: if no `STARTING` attempt exists (or grace is rejected / `now >= attempt.start_requested_at + 45s` / `attempt.start_requested_at >= no_show_deadline`), `now >= no_show_deadline` → `409 BOOKING_RELEASED`. (For short bookings where `duration < noShow`, `BookingDeadlines` Option B `min(start+noShow, end)` or `end_at` ceiling applies per `Q-01`.)
5. An attempt `STARTING` for this booking: call `prepareHold`: if `ALREADY_SUCCEEDED` → proceed directly to `Tx2`; if `RELEASE_REQUESTED` or `ALREADY_CLOSED` → mark attempt `START_FAILED (PAYMENT_UNRESOLVED)` and fail/retry; if `ALREADY_FAILED` → mark attempt `START_FAILED` and open a new attempt in the same request (subject to attempt cap); if `BUSY` (lease live) → `409 PAYMENT_PENDING`; if `RESUMED` → run Step 6 vehicle usability check **before** calling Stripe on `PENDING`.
6. Vehicle step below, else `409 VEHICLE_UNAVAILABLE` (rollback; nothing persisted).
7. Insert attempt `STARTING` (id = future trip id), call `Deposits.prepareHold` (frozen amount; lease token) and `reserve` of the vehicle.

**Vehicle step (one swap operation, no lock held while it runs).** Pass 1 locks **only the assigned vehicle** (`HubVehicles.lockById(vehicleId)` — A8, single query) and evaluates the usability predicate on fresh data **including `!FaultCategories.blocks(telemetry.faultCodes())` (`FR-87-02`)**. If usable: `reserve` (if `AVAILABLE`, on `VehicleHubs` in caller scope) and go on. If not usable: **full rollback** of Tx1 (a new transaction, not a savepoint), then call `BookingReassignment.reassignBooking(bookingId, now)` of WW-30 (binds the booking's organization before opening `REQUIRES_NEW`, and locks booking → the `STARTING` attempt → old ∪ candidate vehicles ascending; mode `SNAPSHOT`, XD-09-dependent), then restart pass 1. At most 2 restarts; if `reassignBooking` finds no equivalent, or after the 2nd restart: `409 VEHICLE_UNAVAILABLE`, no trip row, no ledger row. This story has **no swap code of its own**; the earlier two-pass candidate locking is removed.
This story's PR extends `reassignBooking` (WW-30 swaps open-window bookings too, with no fleet call because nothing is `RESERVED` before this story): `releaseReservation(old)` / `reserve(new)` for an open window, and `trip.vehicle_id` of a `STARTING` attempt updated in the same transaction (task T037). Create (WW-30) never reserves; this story's Tx1 does, immediate use included.

### Tx2 (activation)
Lock order as Tx1 (account SHARE → booking UPDATE → attempt UPDATE → assigned vehicle). Re-validates:
- Account `ACTIVE` + `Role.EMPLOYEE` check.
- Idempotent/terminal short-circuits first: if booking `STARTED` and trip `IN_PROGRESS` or `OVERDUE` → return `200 TripView` (no mutation, handles concurrent double-`Tx2`); if booking `CANCELLED` or `RELEASED` → return `409 BOOKING_CANCELLED`/`BOOKING_RELEASED` without mutating `trip`/`ledger`.
- Otherwise require booking `CONFIRMED`, attempt `STARTING`, and hold `SUCCEEDED`; the no-show rule (if PO accepts FR-87-10 grace: `attempt.start_requested_at < no_show_deadline` **AND** `now < attempt.start_requested_at + 45s` grace; if rejected: `now < no_show_deadline`, else `409 BOOKING_RELEASED`); vehicle still usable (state, active, hub, not relocating, fresh battery, `!FaultCategories.blocks(telemetry.faultCodes())`). If the vehicle is no longer usable: full rollback, `reassignBooking`, restart Tx2 (same restart limit; the hold belongs to the trip, and `reassignBooking` updates the attempt's vehicle). If no vehicle remains, or the booking/account ended while `booking == CONFIRMED && attempt == STARTING`: attempt `START_FAILED` and `Deposits.requestRelease(tripId, START_FAILED)` in that transaction, return 409. On success: `leaveHubForTrip(vehicle, bookingHub)`, trip row set `IN_PROGRESS` (`actual_start = Clock.now`, `start_hub_id`, `planned_end = booking.end_at`; a late start does not extend the planned end [ENG, to confirm]), booking `STARTED`, history cause `TRIP_STARTED`. Atomic: any failure rolls back; the hold stays `SUCCEEDED` and the next retry runs only Tx2.

## 3. Immediate use (`POST /api/v1/trips`)
`Idempotency-Key` is **required** (validation error otherwise). Transaction A calls WW-30's `booking.application.CreateBooking.create(CreateBookingCommand)` with `start = now` (battery rule for now, quota, vehicle, `client_request_id = key`, refusals through `RefusalClassifier`: `QUOTA_EXCEEDED`, `OVERLAP`, `VEHICLE_UNAVAILABLE`); create does not reserve, so the booking-path flow above then runs for it and its Tx1 reserves. Without the key two taps would take two vehicles and two quota slots; no existing constraint forbids one person holding two simultaneous bookings. A refused hold leaves the booking until the no-show deadline (D-03, confirmed 2026-12-19; it supersedes the earlier Q-06 answer); the response carries `bookingId` and `canRetryUntil`, and the next tap repeats the same `Idempotency-Key`.

## 4. Booking clock job (window opening and no-show; the clock is this story's, the reassignment sweep WW-30's, the shrink writer at return WW-88's, the booking columns WW-30's)
One scheduled job every 30 s (configurable) with the injected `Clock`:
1. **Listing:** the listing runs in its own short read-only transaction in system scope (`TenantContext.system(() -> tx.execute(...))`, pattern of `JdbcMembershipService.inSystemScope`); each row is then processed in a new transaction opened under `TenantContext.call(Scope.of(row.organizationId()), …)`; the organization comes from the listed row or event, never from a payload; system scope is not authorization (XD-16). Candidates: `CONFIRMED` bookings with `start_at <= now` (index `booking_clock`, to reserve) and with `no_show_deadline <= now` (to release). Running the listing "before any transaction" would see zero rows under forced row level security.
2. **Open window:** booking UPDATE → vehicle → `reserve` (idempotent; re-reserves after a release from maintenance: `releaseFromMaintenance` always returns `AVAILABLE`, `Vehicle.java:401-416`). If the vehicle is not reservable (maintenance, inactive, not at hub, organization changed): **roll back, then** call `BookingReassignment.reassignBooking` (XD-11) with no lock held; never call it from inside the transaction that holds the booking and vehicle locks.
3. **Release:** booking UPDATE → attempt (if any) → vehicle, through the shared per-booking step ([contracts/trip-lifecycle.md](contracts/trip-lifecycle.md)): booking `RELEASED`, attempt (if any) `START_FAILED`, `releaseReservation`, `Deposits.requestRelease(tripId, BOOKING_RELEASED)`, history `BOOKING_RELEASED`. Grace (Proposed, PO + QA, FR-87-10): if an attempt is `STARTING`, was requested before the deadline and `now < start_requested_at + grace` (a fixed length equal to the billing lease, 45 s), skip this tick. The decision reads only booking's own `trip.start_requested_at`; **booking never reads the ledger or any billing lease**. If the grace is rejected, the job releases at the deadline regardless and Tx2 refuses with `409 BOOKING_RELEASED`.
Start and release both lock the booking row first, so exactly one commits first and the other re-reads the new status (AC6). Quota is freed by the status change itself (WW-30 predicate).
Granularity: a window opens within one tick; the no-show release lags the deadline by at most one tick (metric `workwheels.booking.clock.lag`). Correctness never depends on the tick because start checks the deadline itself.
Planned test: two organizations, no web scope, both organizations' rows found, each processed with only its own scope.

## 5. Billing module
- Ledger entry, kinds and statuses: [contracts/billing-ledger-and-deposits.md](contracts/billing-ledger-and-deposits.md). Stripe calls, key scheme, error classification: [contracts/stripe-usage-and-test-layers.md](contracts/stripe-usage-and-test-layers.md).
- **Reconciler** (every 60 s and once at startup): same listing and per-row scope rule as §4; claims `PENDING` rows with `FOR UPDATE SKIP LOCKED` whose `next_attempt_at` has passed and whose lease is free, sets a short lease, commits, then calls Stripe outside any transaction. It performs **retrieve, replay of `create`, cancel**. It never sends `confirm`. Backoff 1, 2, 5, 15 min then hourly; an alert metric after 10 attempts.
- **Release** is the single `Deposits.requestRelease`: the `DEPOSIT_RELEASE PENDING` row is the intent and billing's reconciler acts on its own rows; there is no sweep that reads `trip`. Rules per hold state: [billing contract](contracts/billing-ledger-and-deposits.md). Cancelling is safe even if a `confirm` is in flight: either order ends with no funds held.
- Webhooks: not in I4 (Q-10); polling by id is sufficient and needs no public endpoint or signing secret.

## 6. Race catalogue (full list; tests in `test-strategy.md`)
| # | Race | Outcome | Mechanism |
|---|---|---|---|
| R1 | Start vs no-show at the deadline | exactly one; no hold on a released booking | booking row first in both; lease skip; deadline of acceptance |
| R2 | Double tap / parallel retries | one attempt, one ledger row, one Stripe object | booking lock + unique indexes + lease + frozen keys |
| R3 | Start vs cancel (WW-31) | cancel first: start `409 BOOKING_CANCELLED`. Start first: attempt `START_FAILED`, void; after activation cancel refused (BR9) | booking row; Tx2 re-read |
| R4 | Start vs blocking ticket on the vehicle | ticket first: swap or refuse. During `STARTING`: vehicle RESERVED→MAINTENANCE, Tx2 `leaveHubForTrip` refuses, swap. After `IN_USE`: ticket leaves IN_USE alone (WW-116), WW-88 handles at return | vehicle lock; re-check in Tx2 |
| R5 | Start vs relocation start (WW-33) | relocation refused while the booking exists (`VEHICLE_HAS_BOOKINGS`); if the PO rules future bookings do not block (WW-33 Q2) the vehicle may be in transit at the window: `currentHub` is null and `relocating` is set, so start swaps; `leaveHubForTrip` refuses a vehicle in transit | `hasUnfinishedBooking` after the vehicle lock; leave check; this story never depends on the relocation rule |
| R6 | Start vs vehicle deactivate / retire | deactivate during `STARTING` is allowed (vehicle is RESERVED); Tx2 swaps. After IN_USE deactivation is refused | vehicle lock |
| R7 | Start vs user deactivation | deactivation first: booking cancelled, start `403 ACCESS_DENIED` (role gate; `409 ACCOUNT_DEACTIVATED` only in the race with the account lock). Start in `STARTING`: deactivation cancels it (attempt `START_FAILED`, void). After activation: deactivation `409 ACTIVE_TRIP` | account SHARE vs UPDATE |
| R8 | Two employees, same vehicle | impossible for one range (exclusion constraint); only swap candidates race | I1, candidate lock ascending |
| R9 | Start vs window-opening job | both lock booking → vehicle; `reserve` is idempotent, `leaveHubForTrip` accepts RESERVED or AVAILABLE; a swap is always `reassignBooking` called with no lock held | idempotent transitions, §2, §4 |
| R10 | Start vs lost `VehicleWithdrawn` | start re-checks live state and swaps | live check, sweep as guarantee |
| R11 | Release from maintenance during an open window | vehicle AVAILABLE again; next tick RESERVED; start accepts AVAILABLE | job + start |
| R12 | Reconciler vs user retry on the same entry | one holds the lease; the other backs off | lease |
| R13 | Two reconciler instances | `SKIP LOCKED` + lease; Stripe key makes a duplicate call harmless | |
| R16 | Cancel or deactivation between `create` sent and `create` answered | the attempt becomes `START_FAILED` and a `DEPOSIT_RELEASE` row is written in the cancelling transaction; the stale `executeHold` finds its lease or the release row and stops before `confirm`; if `confirm` was already sent the reconciler cancels the PaymentIntent; the hold row is never closed by the cancel | lease token, conditional writes, release row |
| R17 | Stripe slow or rate limited, many starts | bulkhead full: no Stripe call, `409 PAYMENT_PENDING`; shared configurable quota: 10 requests/60 seconds per subject across both routes, then `429 TOO_MANY_REQUESTS` | §2 rule 4b |
| R14 | Quota change / org allocation change vs start | none: start takes no quota lock; quota already counted by the booking | |
| R15 | Rule change (deposit, battery) between attempts | ledger row frozen; battery/minimum read live per check | FR-87-13 |

## 7. Failure and restart recovery
| Crash or failure point | State on disk | Recovery |
|---|---|---|
| before Tx1 commit | nothing | user retries |
| after Tx1, before any Stripe call | attempt `STARTING`, ledger `PENDING`, no `provider_ref` | the lease expires; the user's retry resumes; if the booking ended, the release row is settled by the reconciler (hold has no ref: `CLOSED` when older than 24 h, else `create` replayed and cancelled) |
| `create` sent, answer lost | no `provider_ref` | user retry or reconciler replays `create` with the same key within 24 h (age from the row's `created_at`) and receives the same PaymentIntent; after 24 h the booking is long over: hold and release `CLOSED` (no `confirm` was ever sent, nothing is held; an orphan intent without funds is harmless) |
| `provider_ref` stored, `confirm_requested_at` not set | PI `requires_payment_method` or similar | user retry sends `confirm`; if the booking ended the reconciler cancels the PI |
| `confirm` sent, answer lost / process killed | `confirm_requested_at` set | reconciler retrieves the PI by id: `requires_capture` → `SUCCEEDED`; `requires_payment_method` with a payment error → `FAILED`; still unconfirmed → leave `PENDING` for the user's retry (replay under the same key within 24 h), else after 24 h cancel + `CLOSED` |
| Stripe answered, local write of `SUCCEEDED` not committed | as above | same as previous row: retrieve finds `requires_capture` |
| `SUCCEEDED`, Tx2 not run | attempt `STARTING`, hold accepted | user's retry runs Tx2 only; if the window ends first the job releases the booking, `requestRelease` writes the release row, and the reconciler cancels the PI |
| Tx2 commit, response lost | trip `IN_PROGRESS` | retry returns `200` with the trip (AC4) |
| void sent, answer lost | `DEPOSIT_RELEASE PENDING` | reconciler repeats cancel with the same key; "already canceled" is success after a retrieve; unknown error: retry with backoff |
| stale `executeHold` after its lease was taken over (GC pause) | another owner's `lease_owner` on the row | every write is conditional on the token: zero rows, the stale flow stops and sends nothing further |
| application down across the deadline | booking `CONFIRMED` past deadline | on startup the job releases it (a start refuses it first) |
| Stripe down for hours | `PENDING` rows | backoff; users get `PAYMENT_PENDING`; metric `billing.pending.oldest_age` alerts |
| Stripe key missing or live | startup | module refuses to start the Stripe client; starts return `503 PAYMENT_NOT_CONFIGURED` |

The 24-hour limits come from Stripe's idempotency retention (`research.md` S8). The protocol is built so that an unknown outcome older than 24 h can occur only for a call that is harmless to leave alone: `create` holds no funds, and an authorization that was somehow left uncancelled expires on its own in at most 7 days (S15), with metadata `trip_id` for manual search.

## 8. Data and migrations
New tables `trip`, `ledger_entry` (and the extra `booking` columns, if any, belong to WW-30): [data-model.md](data-model.md). Proposed migration `trip_and_ledger`, **named by purpose; the number is the first free one at rebase** (V22 is only the first free number today; WW-30's migration comes first and this one follows it; re-check before merge, XD-20). It also carries the FK and CHECKs WW-88 needs on `trip`. `FlywayUpgradeIT` counts (hard-coded in the test) are updated by whoever merges. Any backfill reading an RLS-forced table needs `SET LOCAL app.cross_organization = 'on'` (none planned).

## 9. Observability
Meters (no subject or booking id tags; organization tag off, XD-18): `workwheels.trip.start{outcome=STARTED|PAYMENT_REFUSED|PAYMENT_PENDING|VEHICLE_UNAVAILABLE|WINDOW|RELEASED|FORBIDDEN|RATE_LIMITED}`, `workwheels.billing.provider.calls{outcome=RATE_LIMITED}` (alert), `workwheels.billing.release.nothing_held{reason}` (alert on `TRIP_ENDED`), `workwheels.booking.exclusion_violations` is WW-30's, lock-wait refusals (`BOOKING_BUSY`) are counted by the same exception handler as WW-30. SLO1/SLO2 are read per route from `http.server.requests{uri=…}`; `workwheels.api.requests` has only the tags `server_error` and `organization` and is no per-route source. `workwheels.billing.stripe.calls{operation,outcome}` (Timer), `workwheels.billing.pending.oldest_age` (Gauge), `workwheels.billing.reconciled{result}`, `workwheels.booking.clock.lag`, `workwheels.booking.start_swaps{reason}`. Logs carry ledger id and trip id; never keys, full Stripe bodies or payment method details.

## 10. Security
Secret key from the environment, never in the repository, test-mode prefix required (FR-87-14). No card data reaches the backend: only a PaymentMethod id from configuration (Q-07). Endpoints: 401/403/404/409/422 per [contracts/trip-start-api.md](contracts/trip-start-api.md). Tenant RLS on `trip` and `ledger_entry`; the reconciler and the clock list in system scope in a short read-only transaction and then process each row in a new transaction under that row's organization (§4); the role check is the only guard for the cross-organization roles (administrator, technician), so it has a regression test. Lock waits and deadlocks (`SET LOCAL lock_timeout`, new, and SQLSTATE 55P03 and 40P01) map to `503 BOOKING_BUSY` with `Retry-After: 1`: **new code**, nothing in the repository handles them today. Abuse controls: per-subject limit (429), Stripe bulkhead, attempt cap (§2). Idempotency keys are logged only as a hash. Stripe responses are untrusted input (validated status and ids). Log redaction test.

## 11. Implementation order inside this story
1. Contracts agreed (fleet A2/A3a/A4/A8 with Francisco; `AccountGuard` (A5) with Francisco; hooks with Nuno). Position: after WW-30's first PR, before WW-88 (build order WW-30 → {WW-29, WW-31, WW-87} → WW-88).
2. `billing`: ledger domain state machine (pure, unit tests RED/GREEN), persistence, `StripeClient`, HTTP stub, reconciler, SLO7 suite. Needs only `TenantContext` and `Clock`; can start first.
3. `fleet`: `reserve`, `releaseReservation`, `leaveHubForTrip` with history causes.
4. `booking`: trip table, clock job, start (booking path), immediate use, `TripReads` (and the `TripLifecycle` text, implemented by WW-88), `hasActiveTrip` replacement, the extensions of WW-30's `reassignBooking` and `BookingCancellation`.
5. API, OpenAPI, frontend start flow + axe, k6 not required for this story.

## 12. Risks
Unmerged upstream (Francisco's stack, PR #80); Stripe behaviour assumed from docs and a stub, to be checked once in test mode (rate limits S25, cancel S3/S4 re-read from the Stripe docs on 2026-12-13); hold expiry vs overdue trips (Q-14); the `STARTING` rows leaking into read models (mitigation: one `TripReads` predicate, tested with WW-24/WW-89); lock contention at a hub (accepted, measure); no human PO independent of the author.

## 13. Constitution check
Domain isolation: domains framework-free, only `api` across modules, ArchUnit for `booking` and `billing` planned. Testing integrity: oracles from official sources, QA approval is tracked separately; no weakening. Secrets: none in repo, synthetic fixtures. Scope: nothing implemented for unassigned domains (no WW-118 logic, only hooks). Q-21 authorization and implementation are recorded in `decisions.md`; no other scope expansion is identified.
