> Status: **Consumer view of a contract owned by WW-30. Draft / Pending independent approval.** Approver: none. The port and the single adapter come from WW-30 and WW-87/88; WW-31 adds no adapter. Implemented on 2026-12-18: `cancelOne` shares the per-booking step with `cancelAllOf`, and `cancelAllOf` now locks every vehicle in ascending order before writing and keeps a reservation that belongs to another open booking (commit `6afdd545`). The port still uses `ACCOUNT_DEACTIVATED`/`START_FAILED` for a `STARTING` attempt, not the `BOOKING_CANCELLED` of the table below.

# `PersonBookingsPort.cancelBookingsWithoutTrip`: what WW-31 adds and tests

Existing (branch `WW-86-account-admin`, `organization/api/PersonBookingsPort.java:13-21`): `boolean hasActiveTrip(String subject)` and `int cancelBookingsWithoutTrip(String subject)`. Callers: `AccountAdministration` (deactivation: `hasActiveTrip` gives `409 ACTIVE_TRIP`, then cancel) and `MembershipAdministration` (EMPLOYEE removal; it ignores the count). `ArchitectureTest` fails once any `booking..` class exists without an implementation, which is why WW-30's first PR carries the adapter.

| Aspect | Contract |
|---|---|
| WW-31 adds | `BookingCancellation.cancelOne(UUID bookingId, String subject)` for `POST /bookings/{id}/cancel`, reusing the same per-booking step as `cancelAllOf` (`Booking.cancel(now, reason)` then effects). Reason `USER` for the owner route, `PERSON_UNAVAILABLE` for the port |
| Port semantics (WW-30's text) | cancels, free of charge, every `CONFIRMED` booking of `subject` (future, and open window with no trip, including one with a `STARTING` attempt). `STARTED`, `RELEASED`, `CANCELLED` are skipped. Returns the number cancelled; a repeat returns 0. `Propagation.MANDATORY`; no department or account lock (the caller holds the account) |
| Lock set | bookings of the subject ascending, then (from WW-87) their `STARTING` attempts ascending, then vehicles ascending, then writes, then the ledger (I2) |
| Effects after WW-87 | `STARTING` attempt to `START_FAILED(BOOKING_CANCELLED)` and `Deposits.requestRelease(tripId, BOOKING_CANCELLED)`; `releaseReservation(vehicleId)` for a `RESERVED` vehicle. No Stripe call |
| Failure | any technical exception propagates; the caller rolls back the whole deactivation or role change |
| Approval | D-10 merged (PR #80); XD-15b and XD-15c approved (PR #124, 14 Dec). During active trip, WW-22 owns scheduling role removal for trip end; cancel on actual role-change commit. |
| Open (Q9) | no cause parameter on the port, so deactivation and role removal both store `PERSON_UNAVAILABLE`. Splitting into `ACCOUNT_DEACTIVATED`/`ROLE_REMOVED` needs Francisco's agreement; if he agrees, WW-30 edits the CHECK before first release |
| Tests owned here | second call returns 0; counts open-window and future, skips `STARTED`; vehicles released once; joins the caller's transaction (fails outside one); rollback on exception leaves bookings `CONFIRMED`; `OptionalPortWiringIT` with the real bean; deactivation vs create/start interleavings (`AccountConcurrencyIT` style) with the real adapter instead of the fake. One shared `PersonBookingsPortContractTest` with WW-30 and WW-87 |
