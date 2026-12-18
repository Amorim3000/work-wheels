> Status: Reconciled with implementation. A1 and A8 are implemented by WW-30; A5 is supplied by the organization dependency. Other rows describe contracts owned by downstream stories. Current composition and review status are in `../handoff.md`.

# API additions across modules, and what WW-30 provides

## The list (A1..A8)

| Id | Signature | Semantics | Interface owner (approves) / implemented by |
|---|---|---|---|
| A1 | `List<CandidateVehicle> fleet.api.HubVehicles.lockByIds(UUID hubId, String type)` (and `candidates` read-only for search); `CandidateVehicle(id, identifier, type, state, active, organizationId, currentHubId, relocating, version)` | `MANDATORY`: **joins the caller's transaction and scope** (like `VehicleHubs`), not `SystemFleetApi`'s system scope. `lockByIds` locks and returns fresh state in **one** SQL query (`ORDER BY id FOR NO KEY UPDATE`), replacing `candidates` + `N × findByIdForUpdate` + `candidates` so candidates that relocated away are never dropped from `AssignResult.excluded` | fleet (Francisco) / **WW-30** |
| A8 | `Optional<CandidateVehicle> HubVehicles.lockById(UUID vehicleId)` (and `candidate(UUID)` read-only) | same record and scope; single-vehicle lock + fresh read with hub and relocation marker (trip start, reassignment, return) | fleet / **WW-30** |
| A2 | `ReserveOutcome VehicleHubs.reserve(UUID vehicleId)` → `RESERVED, UNCHANGED, NOT_RESERVABLE(reason)`; `ReservationReleaseOutcome VehicleHubs.releaseReservation(UUID vehicleId)` → `RELEASED, NOT_RESERVED, NOT_APPLICABLE` | `MANDATORY` in **caller's tenant scope** (`VehicleHubs`, not `SystemFleetApi`), vehicle already locked by the caller, idempotent, history cause per A4. No booking reference: booking calls `releaseReservation` only when no other `CONFIRMED` booking of that vehicle has `start_at <= now` (checked under the vehicle lock) | fleet / WW-87 |
| A3a | `LeaveOutcome VehicleHubs.leaveHubForTrip(UUID vehicleId, UUID expectedHubId)` → `LEFT, ALREADY_IN_USE, NOT_FOUND, INACTIVE, NOT_AT_EXPECTED_HUB, IN_TRANSIT, NOT_STARTABLE_STATE` | `RESERVED|AVAILABLE → IN_USE`, `currentHub := null`, in one write | fleet / WW-87 |
| A3b | `ReturnResult VehicleHubs.parkAtReturn(UUID vehicleId, UUID hubId, boolean blocked)`; `Outcome {PARKED, PARKED_IN_MAINTENANCE, HUB_FULL, HUB_NOT_FOUND, VEHICLE_NOT_FOUND, VEHICLE_NOT_PLACEABLE}` | state change included; publishes `VehicleWithdrawn(BLOCKED)` after commit for `PARKED_IN_MAINTENANCE` | fleet / WW-88 |
| A4 | `LifecycleCause` gains `BOOKING_WINDOW_OPENED, BOOKING_RELEASED, TRIP_STARTED, TRIP_ENDED` | all four added once, by WW-87 (WW-88 only uses `TRIP_ENDED`) | fleet / WW-87 |
| A5 | `void organization.api.AccountGuard.requireActiveShared(String subject)` (+ `Role.EMPLOYEE` check via `bookingDepartmentOf`) | `SELECT status FROM account WHERE subject = ? FOR SHARE`; not `ACTIVE` → refusal mapped to **409 `ACCOUNT_DEACTIVATED`**; missing `EMPLOYEE` role → **403 `ACCESS_DENIED`**. First lock of create; also used by WW-31 and WW-87. Needed because `account` belongs to organization (ADR 0001) and currently no `AccountGuard` exists in `organization.api` (`WW-86` only has a test fake) | organization (Francisco) / WW-86 owner, or WW-30 with his yes |
| A6 | publish `VehicleWithdrawn(BLOCKED)` centrally inside `VehicleService.markUnderMaintenance*` when moving `AVAILABLE`/`RESERVED` to `MAINTENANCE` | after commit (`allocated` vehicles only); WW-30 does not depend on it, the sweep stays the guarantee | fleet (Francisco); return call site is WW-88 |
| A7 | `LatestTelemetryQuery.findByVehicleIds(Collection<UUID> ids)` | single batched query (`WHERE vehicle_id = ANY(?)`), required upfront for SLO1/SLO2 to avoid N+1 telemetry calls | telemetry (Nuno) |

A3a and A3b depart from WW-105 `contracts/vehicle-current-hub.md:41-42` (PR #109, 88539de), which says the state change "stays with the calling story": one request to Francisco to change that line (RQ-12).

**What WW-30 itself calls:** A1, A5, A8 (A2, A3a, A3b, A4 are WW-87/WW-88's). Booking creation never reserves and never changes a vehicle's state. A booking that starts "now" is protected by the exclusion constraint while the vehicle shows `AVAILABLE`; WW-87's Tx1 calls `reserve` when it starts the trip (immediate use included).

## Existing interfaces WW-30 calls (cited in C, prefix `app/backend/src/main/java/pt/ua/workwheels/`)

| Interface | Used for | Note |
|---|---|---|
| `organization.api.UseRulesApi.rulesFor(orgId)` (`UseRulesApi.java:19`) | BR3, BR22, BR4, snapshot | one read, before the lock; the object stays valid |

| `UseRulesApi.lockQuota(deptId)` (`:47`) | BR2 lock and effective quota | org `FOR SHARE` then department `FOR UPDATE`; `MANDATORY`; never after a booking, trip, vehicle or hub lock; transaction not read-only |
| `MembershipService.bookingDepartmentOf(subject)` (`:22`) | BR19 | read after the account lock |
| `organization.api.Hubs.find/list` | hub in scope | other organization = not found |
| `organization.api.VehicleTypeCatalogue.vehicleTypes()` | unknown type → 422 | declared by organization, implemented by fleet |
| `fleet.api.FleetApi.findByIdForUpdate(id)` (`FleetApi.java:23`) | vehicle row lock, `FOR NO KEY UPDATE` | joins the caller's transaction and its RLS binding |
| `telemetry.api.LatestTelemetryQuery.findByVehicleId` and `FreshnessPolicy.assess` | battery, only for "now" and for ranking | per-org minimum from `UseRules`, not `lowBattery` (global 20 %) |
| `Clock` | every "now" | injected |

Table 4.4 of the Product Specification does not list booking → `telemetry.api` or the maintenance-to-booking API dependency. Relocation now consumes `booking.api.BookingRelocationReassignment`. Documentation request to the Product Specification owner (RQ-17).

## Provided by WW-30 to others
`PersonBookingsPort`, legacy `VehicleBookingsQuery`, `BookingCancellation`, and `BookingRelocationReassignment` (booking-ports.md); `BookingReassignment` (booking-reassignment.md); the quota-usage read (booking-ports.md §3); the REST contract and the single refusal classifier (rest-bookings.md); the `booking` table (data-model.md); `BookingDeadlines`; `VehicleSelector`.

**The `Availability` service: code here, contract text in WW-29.** One internal service `booking.application.Availability` (not in `booking.api`). The contract text is `branch WW-29-availability-search, specs/WW-29-availability-search/contracts/availability-query.md`; the code is written in **WW-30's first PR**, because create needs it, ArchUnit forces the ports into that PR anyway, and AC7 needs alternatives. WW-29's PR adds only the HTTP route `GET /api/v1/availability`, its security entry, SLO2 and the k6 change. Build order: WW-30 → {WW-29, WW-31, WW-87} → WW-88; WW-85 is independent. Jira's link "WW-29 blocks WW-30" is not edited by this spec (RQ-14). What WW-30 consumes, as proposed to WW-29:
- `AssignResult assign(AvailabilityRequest, List<LockedVehicle>)` with `record AssignResult(List<AvailableVehicle> ranked, Map<UUID, ExclusionReason> excluded)` and `enum ExclusionReason {NOT_AT_HUB, INACTIVE, STATE, RELOCATING, TYPE_NOT_ELIGIBLE, BATTERY, TIME_CONFLICT}`. Each excluded vehicle gets the **first failing reason in that order**, so `TIME_CONFLICT` means "every other rule passed"; this is the input of `RefusalClassifier`.
- `AvailabilityRequest` carries `EligibilityMode {LIVE, SNAPSHOT}`: create uses `LIVE`; reassignment and the start swap use `SNAPSHOT`; WW-31's choice depends on XD-09 (PO).
- Parameter `excludeBookingId` (`Optional<UUID>`), unused by create.
- BR20 ranking lives only in WW-30's shared `VehicleSelector`: after eligibility, gap >=60 minutes (including no preceding reservation) forms the first group and always ranks ahead of <60 minute gaps. Group 1 sorts by fresh battery descending then gap descending; group 2 by gap descending then battery descending. Existing stale/unknown battery handling and identifier/id ties remain. This PO decision revision 2 (2026-12-16) supersedes the earlier same-day global-priority rule; independent QA review and Product Specification/Jira/Xray synchronization remain pending.
- `start: "now"` and an explicit instant equal to the one injected-Clock reference instant are immediate. A strictly future start must be >=5 minutes later; an earlier future instant is `422 VALIDATION_FAILED` on `start`. The minimum is fixed and is not an organization parameter. Replay semantics are preserved by looking up an existing idempotency key before time-sensitive validation.
- `alternatives(...)`: the object `{nextFreeStart {start, end, vehicleCount}, otherHubs [{hubId, name, distanceMeters, vehicleCount}]}`; WW-30 embeds it in its 409 bodies (`otherHubs` empty for `QUOTA_EXCEEDED`).
