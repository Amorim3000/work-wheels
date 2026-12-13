> Status: Draft / Pending independent approval; approver: none. All interfaces below are **proposed**; none exists in C (composed tree, see booking-ports.md). Every interface in `fleet.api`, `organization.api` or `telemetry.api` needs the owner's "yes" on the implementing PR. This file is the single list A1..A8; WW-29, WW-31, WW-87 and WW-88 cite the id and never restate the signature.

# API additions across modules, and what WW-30 provides

## The list (A1..A8)

| Id | Signature | Semantics | Interface owner (approves) / implemented by |
|---|---|---|---|
| A1 | `List<CandidateVehicle> fleet.api.HubVehicles.candidates(UUID hubId, String type)`; `CandidateVehicle(id, identifier, type, state, active, organizationId, currentHubId, relocating, version)` | Read-only, `MANDATORY`: **joins the caller's transaction and scope** (like `VehicleHubs`), not `SystemFleetApi`'s system scope. Returns vehicles whose `currentHub` is the hub and of the type. `FleetInventoryQuery` has no hub and `VehicleSnapshot(id, identifier, state, active, organizationId)` has no hub or transit marker, hence the new interface. `FleetApi.findByIdForUpdate` is only safe inside a transaction already bound to the organization. **Called twice** in one create: ids first, again **after** the vehicle locks to read fresh state (READ COMMITTED sees the lockers' commits); only locked ids are evaluated | fleet (Francisco) / **WW-30** |
| A8 | `Optional<CandidateVehicle> HubVehicles.candidate(UUID vehicleId)` | same record and scope; single-vehicle fresh read with hub and relocation marker (trip start, reassignment) | fleet / **WW-30** |
| A2 | `ReserveOutcome FleetApi.reserve(UUID vehicleId)` → `RESERVED, UNCHANGED, NOT_RESERVABLE(reason)`; `ReservationReleaseOutcome FleetApi.releaseReservation(UUID vehicleId)` → `RELEASED, NOT_RESERVED, NOT_APPLICABLE` | `MANDATORY`, vehicle already locked by the caller, idempotent, history cause per A4. No booking reference: booking calls `releaseReservation` only when no other `CONFIRMED` booking of that vehicle has `start_at <= now` (checked under the vehicle lock) | fleet / WW-87 |
| A3a | `LeaveOutcome VehicleHubs.leaveHubForTrip(UUID vehicleId, UUID expectedHubId)` → `LEFT, ALREADY_IN_USE, NOT_FOUND, INACTIVE, NOT_AT_EXPECTED_HUB, IN_TRANSIT, NOT_STARTABLE_STATE` | `RESERVED|AVAILABLE → IN_USE`, `currentHub := null`, in one write | fleet / WW-87 |
| A3b | `ReturnResult VehicleHubs.parkAtReturn(UUID vehicleId, UUID hubId, boolean blocked)`; `Outcome {PARKED, PARKED_IN_MAINTENANCE, HUB_FULL, HUB_NOT_FOUND, VEHICLE_NOT_FOUND, VEHICLE_NOT_PLACEABLE}` | state change included; publishes `VehicleWithdrawn(BLOCKED)` after commit for `PARKED_IN_MAINTENANCE` | fleet / WW-88 |
| A4 | `LifecycleCause` gains `BOOKING_WINDOW_OPENED, BOOKING_RELEASED, TRIP_STARTED, TRIP_ENDED` | all four added once, by WW-87 (WW-88 only uses `TRIP_ENDED`) | fleet / WW-87 |
| A5 | `void organization.api.AccountGuard.requireActiveShared(String subject)` | `SELECT status FROM account WHERE subject = ? FOR SHARE`; not `ACTIVE` → refusal mapped to **409 `ACCOUNT_DEACTIVATED`**. First lock of create; also used by WW-31 and WW-87. Needed because the `account` table belongs to organization (ADR 0001): `ArchitectureTest.java:55-64` only forbids depending on organization *classes*, it does not stop a JDBC read, so ownership, not an ArchUnit rule, is the reason. XD-17's "account (shared)" has no API; only the test fake `AccountConcurrencyIT.FakeBookings` follows it | organization (Francisco) / WW-86 owner, or WW-30 with his yes |
| A6 | publish `VehicleWithdrawn(BLOCKED)` when a ticket or fault moves `AVAILABLE`/`RESERVED` to `MAINTENANCE` | after commit; WW-30 does not depend on it, the sweep stays the guarantee | fleet; call sites Nuno (WW-28, WW-32); the return call site is WW-88 |
| A7 | `LatestTelemetryQuery.findByVehicleIds(ids)` | only if SLO2 or SLO1 measurement shows N single reads are too slow | telemetry (Nuno) |

A3a and A3b depart from WW-105 `contracts/vehicle-current-hub.md:41-42` (PR #109, 88539de), which says the state change "stays with the calling story": one request to Francisco to change that line (RQ-12).

**What WW-30 itself calls:** A1, A5, A8 (A2, A3a, A3b, A4 are WW-87/WW-88's). Booking creation never reserves and never changes a vehicle's state. A booking that starts "now" is protected by the exclusion constraint while the vehicle shows `AVAILABLE`; WW-87's Tx1 calls `reserve` when it starts the trip (immediate use included).

## Existing interfaces WW-30 calls (cited in C, prefix `app/backend/src/main/java/pt/ua/workwheels/`)

| Interface | Used for | Note |
|---|---|---|
| `organization.api.UseRulesApi.rulesFor(orgId)` (`UseRulesApi.java:19`) | BR3, BR22, BR4, snapshot | one read, before the lock; the object stays valid |
| `UseRulesApi.eligibleTypes(deptId)` (`:27`) | type eligibility | throws `DepartmentNotFoundException` → treated as no department (403) |
| `UseRulesApi.lockQuota(deptId)` (`:47`) | BR2 lock and effective quota | org `FOR SHARE` then department `FOR UPDATE`; `MANDATORY`; never after a booking, trip, vehicle or hub lock; transaction not read-only |
| `MembershipService.bookingDepartmentOf(subject)` (`:22`) | BR19 | read after the account lock |
| `organization.api.Hubs.find/list` | hub in scope | other organization = not found |
| `organization.api.VehicleTypeCatalogue.vehicleTypes()` | unknown type → 422 | declared by organization, implemented by fleet |
| `fleet.api.FleetApi.findByIdForUpdate(id)` (`FleetApi.java:23`) | vehicle row lock, `FOR NO KEY UPDATE` | joins the caller's transaction and its RLS binding |
| `telemetry.api.LatestTelemetryQuery.findByVehicleId` and `FreshnessPolicy.assess` | battery, only for "now" and for ranking | per-org minimum from `UseRules`, not `lowBattery` (global 20 %) |
| `Clock` | every "now" | injected |

Table 4.4 of the Product Specification does not list booking → `telemetry.api` or `maintenance.api` (the second is `VehicleBookingsQuery`'s direction). Documentation request to the Product Specification owner (RQ-17).

## Provided by WW-30 to others
`PersonBookingsPort`, `VehicleBookingsQuery`, `BookingCancellation` (booking-ports.md); `BookingReassignment` (booking-reassignment.md); the quota-usage read (booking-ports.md §3); the REST contract and the single refusal classifier (rest-bookings.md); the `booking` table (data-model.md); `BookingDeadlines`; `VehicleSelector`.

**The `Availability` service: code here, contract text in WW-29.** One internal service `booking.application.Availability` (not in `booking.api`). The contract text is `branch WW-29-availability-search, specs/WW-29-availability-search/contracts/availability-query.md`; the code is written in **WW-30's first PR**, because create needs it, ArchUnit forces the ports into that PR anyway, and AC7 needs alternatives. WW-29's PR adds only the HTTP route `GET /api/v1/availability`, its security entry, SLO2 and the k6 change. Build order: WW-30 → {WW-29, WW-31, WW-87} → WW-88; WW-85 is independent. Jira's link "WW-29 blocks WW-30" is not edited by this spec (RQ-14). What WW-30 consumes, as proposed to WW-29:
- `AssignResult assign(AvailabilityRequest, List<LockedVehicle>)` with `record AssignResult(List<AvailableVehicle> ranked, Map<UUID, ExclusionReason> excluded)` and `enum ExclusionReason {NOT_AT_HUB, INACTIVE, STATE, RELOCATING, TYPE_NOT_ELIGIBLE, BATTERY, TIME_CONFLICT}`. Each excluded vehicle gets the **first failing reason in that order**, so `TIME_CONFLICT` means "every other rule passed"; this is the input of `RefusalClassifier`.
- `AvailabilityRequest` carries `EligibilityMode {LIVE, SNAPSHOT}`: create uses `LIVE`; reassignment and the start swap use `SNAPSHOT`; WW-31's choice depends on XD-09 (PO).
- Parameter `excludeBookingId` (`Optional<UUID>`), unused by create.
- Ranking (slack, then battery with unknown last, then lowest `identifier`, then id) lives only in WW-30's `VehicleSelector`, so create picks the first vehicle search shows.
- `alternatives(...)`: the object `{nextFreeStart {start, end, vehicleCount}, otherHubs [{hubId, name, distanceMeters, vehicleCount}]}`; WW-30 embeds it in its 409 bodies (`otherHubs` empty for `QUOTA_EXCEEDED`).
