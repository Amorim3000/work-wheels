> Status: Draft / Pending independent approval; approver: none. Real interfaces are **existing** (cited); the booking-side semantics are Proposed. Owner of this text: WW-30. WW-31 and WW-87 summarise it and point here.

# Contracts: the two ports waiting for Booking, and the cancellation service

C = composed tree (merge of `origin/WW-33-relocate-vehicles` a797945 and `origin/WW-24-department-usage` 00954d9), prefix `app/backend/src/main/java/pt/ua/workwheels/`. Test prefix `app/backend/src/test/java/pt/ua/workwheels/`.

ArchUnit (`ArchitectureTest.java:115-131` and `:138-154` in C) fails the build as soon as **any** class under `pt.ua.workwheels.booking..` exists without a non-interface implementation of **both** ports. `OptionalPortWiringIT` fails if an implementation exists but is not an active bean. So WW-30's first PR ships both ports, with no stand-in, and it merges before WW-29, WW-31, WW-87 and WW-88 (each of them adds a `booking` class). This is an engineering necessity, not a scope choice; Jira WW-30 lists changing and cancelling as out of scope (WW-31), see spec.md FR-015..FR-017.

## 1. `PersonBookingsPort` (declared by organization, implemented by booking)

Existing: `organization/api/PersonBookingsPort.java:13-22`.
```java
boolean hasActiveTrip(String subject);
int cancelBookingsWithoutTrip(String subject);
```
Callers: WW-86 deactivation (`AccountAdministration.java:363-372`) and WW-22 EMPLOYEE removal (`MembershipAdministration.java:193-202`). Both call inside their own transaction (`Propagation.MANDATORY`), after the account and organization locks, and treat an exception as "abort everything". The port javadoc cites "DEC-10"; the decision is D-10 of PR #80 (branch `WW-107-open-product-decisions-for-i-4`, unmerged).

**One adapter, one service.** WW-30 ships `booking.adapter.PersonBookingsAdapter`, which implements both methods, and the application service `booking.application.BookingCancellation`, built on the domain method `Booking.cancel(Instant now, CancelReason reason)`:

```java
public class BookingCancellation {                  // booking.application, internal (not in booking.api)
    int cancelAllOf(String subject);                // port path, reason PERSON_UNAVAILABLE (WW-30)
    CancelOutcome cancelOne(UUID bookingId, String subject);  // POST /bookings/{id}/cancel, reason USER (WW-31 adds it)
}
```
WW-31 ships **no** adapter; it adds `cancelOne` and the route, and reuses the same per-booking step. WW-87 extends that per-booking step in its own PR (one place, used by both paths and by its no-show release): a `STARTING` attempt becomes `START_FAILED(BOOKING_CANCELLED)` and `Deposits.requestRelease(tripId, BOOKING_CANCELLED)` is called; a `RESERVED` vehicle is freed with `FleetApi.releaseReservation(vehicleId)`. The full text of both extensions is in `branch WW-87-start-use, specs/WW-87-start-use/contracts/trip-lifecycle.md` and `.../billing-ledger-and-deposits.md`. Before WW-87 no attempt or reservation can exist, so WW-30 and WW-31 need no stub.

| | `hasActiveTrip(subject)` | `cancelBookingsWithoutTrip(subject)` |
|---|---|---|
| Meaning | a trip of this person is `IN_PROGRESS` or `OVERDUE` | every booking of this person with status `CONFIRMED` (future **and** open window, no trip) becomes `CANCELLED`, free of charge; returns the count |
| Lock | none (plain read). Safe because trip start takes the account row `FOR SHARE`, which waits for the deactivation's `FOR UPDATE` | **lock set (I2):** bookings of the subject ascending by id → (from WW-87) their `STARTING` attempts ascending → vehicles ascending → writes → ledger (WW-87's release row). `MANDATORY` |
| Repeat | same answer | second call returns `0` |
| Effects | none | `status=CANCELLED`, `cancel_reason=PERSON_UNAVAILABLE`, `status_changed_at`; quota and vehicle are freed by the status alone. WW-87 adds the attempt and reservation effects above |
| Failure | throws → caller rolls back | throws → caller rolls back |

**Interim `hasActiveTrip` (WW-30 delivers it, WW-87 replaces it).** The trip table does not exist until WW-87. WW-30 implements the method as a real query `EXISTS (booking of subject with status STARTED)`. Before WW-87 no booking can be `STARTED`, so it is correct; the "no production no-op" rule (no constant) is respected. WW-87's PR replaces it with `TripReads.activeTripOf(subject).isPresent()` (`branch WW-87-start-use, specs/WW-87-start-use/contracts/trip-lifecycle.md`), because after WW-88 a `STARTED` booking can have a completed trip. One shared `PersonBookingsPortContractTest` stays green across both versions. See RQ-10.

**Open points (RQ-10).** (a) `cancel_reason` has two values, `USER` and `PERSON_UNAVAILABLE`. Splitting deactivation from role removal needs a cause parameter on the port (Francisco's code; WW-31 Q9, RQ-10): if he agrees, the CHECK in data-model.md is edited before the first release. (b) Does "future" include an open window? The port text and XD-15b (PR #102) say yes; D-10 (PR #80) says "future only". Followed here: the open window **is** included; the PO confirms.

Tests (planned): count and idempotence; quota and vehicle free afterwards; a started booking is untouched; another subject's rows untouched; two-organization isolation; `OptionalPortWiringIT`; interleaving with a create by the same subject (account `FOR SHARE` vs `FOR UPDATE`).

## 2. `VehicleBookingsQuery` (declared by maintenance, implemented by booking)

Existing: `maintenance/api/VehicleBookingsQuery.java:15-18`. Implemented by `booking.adapter.VehicleBookingsAdapter` in the same first PR; owner WW-30, unchanged by later stories.
```java
boolean hasUnfinishedBooking(UUID vehicleId);
```
Caller: `RelocationService.java` `onStart`, `:128-139` in C, **after** the vehicle row is locked, inside the start transaction. Must join that transaction; if it cannot answer it throws and the relocation start is refused.

Booking-side meaning [PROP, RQ-11]: `EXISTS booking WHERE vehicle_id = :v AND status = 'CONFIRMED' AND end_at > :now`.
- `STARTED` is excluded on purpose: while the trip runs the vehicle is `IN_USE` (relocation is refused earlier as `VEHICLE_IN_TRIP`), and after an early return the booking row stays `STARTED` with `end_at` in the future, which must not block a relocation.
- `end_at`, not `blocked_until`: "ended" means the booking's own end. The buffer protects the next booking, and a later booking would block by itself.
- A booking far in the future (29 days) **does** block the relocation. This is WW-33's Q2=A, still pending PO; booking only answers the question.
- Half-open: a booking with `end_at = now` is finished, `end_at = now + 1 min` blocks (WW-33 test strategy).
- `now` is the injected `Clock`.

Race closed: booking create locks the same vehicle row (`FOR NO KEY UPDATE`, `PostgresVehicleRepository.java:76` in C) before inserting. After the relocation's vehicle lock, a booking committed earlier is visible (READ COMMITTED); a booking created later finds the vehicle in transit (`relocating`) and skips it.

Tests (planned): the boundary pair above; create vs relocation start with real threads; `OptionalPortWiringIT`.

## 3. Reads for reporting (WW-24)

`reporting/domain/QuotaUsageSource.usageAt(organizationId, asOf)` and `CompletedTripSource` are declared by reporting, and ArchUnit forbids any module from depending on reporting (`ReportingArchitectureTest.java:91-97`). So booking publishes reads in `booking.api` and a small adapter in `reporting/adapter/booking` implements the ports (proposal `booking-reads.PROPOSED.md` on branch `WW-24-department-usage`, not agreed).

- **WW-30 owns `usageAt`**: per department of the organization, the count of rows with `status IN ('CONFIRMED','STARTED')` and `start_at <= asOf < quota_end`, filtered by `organization_id` explicitly (also under cross-organization scope), grouped by the stored `department_id`. The predicate lives in **one** SQL fragment used by both this read and the enforcement's overlapping-rows query (`booking_quota` index); one shared test proves both agree. Read-only, no lock, never calls `lockQuota`; throws when it cannot answer. Peak and instant counts agree by construction: the instant count at `t` equals the domain's count at `t`.
- Completed trips are read only through `booking.api.CompletedTrips.between(organizationId, from, to)`, owned by WW-88 (`branch WW-88-end-use, specs/WW-88-end-use/contracts/completed-trip-facts.md`); WW-30 has no part in it.
