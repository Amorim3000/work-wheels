> Status: Draft / Pending independent approval. The shared WW-30 availability evaluator and WW-29 search adapter implement this contract; see [handoff.md](../handoff.md). Independent contract approval remains pending.

# Contract: the shared availability query (single text: WW-29; code: WW-30's first pull request)

This file is the **only** text of the contract; the other stories summarise it and point here (branches `WW-30-booking`, `WW-31-modify-cancel`, `WW-87-start-use`, folder `specs/<dir>/contracts/`). **The code is written once, in WW-30's first pull request**: create needs it, ArchUnit forces WW-30's first `booking` class to bring both ports anyway (`ArchitectureTest.java:116-150`), and WW-30's AC7 needs the alternatives. WW-29's own pull request adds the HTTP route, its security entry, SLO2 and the k6 change. Build order: WW-30, then WW-29, WW-31 and WW-87, then WW-88. Jira WW-29 links WW-29 as blocking WW-30; that link contradicts this order and is a request to the team ([review-questions.md](../review-questions.md) RQ-08).

The query lives inside the `booking` module (Specification Table 4.4: booking owns availability) as an application service, `booking.application.Availability`. It is **not** exported through `booking.api`: every consumer is a booking use case. Package names are proposals: `booking.domain` (pure rules, no Spring, JPA or MQTT), `booking.application` (service), `booking.adapter` (reads).

## 1. Purpose and rule of one implementation

Search (WW-29) and booking (WW-30) must give the same answer. There is one set of bookability rules; the two **purposes** differ only in transaction, locking and output.

| | `SEARCH` | `ASSIGN` |
|---|---|---|
| Caller | WW-29 HTTP adapter | WW-30 create (also WW-31 modify, WW-87 swap, reassignment) |
| Transaction | read-only, joins the caller's or opens its own; no lock of any kind | the caller's write transaction; the caller already holds `lockQuota` and the row locks of **all** candidate vehicles (ascending id) |
| Candidate rows | read without lock | re-read under the lock by the caller (fresh state) and passed in |
| Quota | read-only decision (§3.3) | decided by the caller under `lockQuota`; not repeated here |
| Output | all bookable vehicles ranked, quota flag, alternatives on request | ranked bookable vehicles **and the first failing reason of every excluded vehicle**; the caller takes the first ranked |
| Alternatives | yes, after the decision | the caller asks for them after rolling back (WW-30 AC7) |

## 2. Types (proposed)

```java
record AvailabilityRequest(UUID organizationId, UUID departmentId, UUID hubId, String vehicleType,
                           Instant start, Duration duration, boolean startsNow, Instant now,
                           Optional<UUID> excludeBookingId, EligibilityMode eligibility) {}
// excludeBookingId: ignore this booking for overlap, quota and previous-booking reads (WW-31 modify). Empty for search.
enum EligibilityMode { LIVE, SNAPSHOT }
// LIVE: current vehicle facts are checked for search and creation.
// SNAPSHOT: the booking's stored facts are used by reassignment and start swap;
//   the vehicle type must still equal the booking's type. WW-31 follows the accepted XD-09 rule.
// Search is always LIVE.
enum ExclusionReason { RELOCATING, NOT_AT_HUB, INACTIVE, STATE, TYPE_NOT_ELIGIBLE, BATTERY, TIME_CONFLICT }
// RELOCATING precedes NOT_AT_HUB because startingRelocation clears currentHubId (V20 CHECK).
// Each excluded vehicle gets the FIRST failing reason in this order, so TIME_CONFLICT means "every other rule passed".
record AssignResult(List<AvailableVehicle> ranked, Map<UUID, ExclusionReason> excluded) {}

record BatteryView(Integer percent /* null when unknown */, boolean unknown, Instant observedAt /* null when never reported */) {}
record AvailableVehicle(UUID vehicleId, String identifier, String type, BatteryView battery) {}
enum Reason { QUOTA_EXCEEDED, NO_VEHICLE_AVAILABLE }
record NextFreeStart(Instant start, Instant end, int vehicleCount) {}
record OtherHub(UUID hubId, String name, int distanceMeters, int vehicleCount) {}
record Alternatives(Optional<NextFreeStart> nextFreeStart, List<OtherHub> otherHubs) {}
record AvailabilityResult(Instant evaluatedAt, Instant start, Instant end,
                          List<AvailableVehicle> vehicles, Optional<Reason> reason,
                          Optional<Alternatives> alternatives) {}

interface Availability {
    AvailabilityResult search(AvailabilityRequest request);                    // purpose SEARCH
    AssignResult assign(AvailabilityRequest request,                           // purpose ASSIGN
                        List<LockedVehicle> lockedCandidates);                 // fresh rows under the caller's locks
    Alternatives alternatives(AvailabilityRequest request, Reason reason);     // read-only, never under locks
}
```

Pure domain functions (no I/O): `AvailabilityRules.isBookable(VehicleFacts, List<BlockedInterval>, UseRulesFacts, AvailabilityRequest)`, `Interval` (half-open), `BatteryRule`. The ranking function `VehicleSelector.rank` belongs to WW-30 (BR20) and is reused unchanged (3.5). Search and `assign` apply the same filter; they differ only in transaction, locking and output.

## 3. Semantics (every consumer relies on these)

3.1 **Intervals.** Requested interval `R = [start, start + duration)`. Blocked interval of the request `RB = [start, start + duration + turnaround)` with the organization's **current** turnaround. A booking's stored blocked interval `B = [start_at, blocked_until)` (its own turnaround, frozen at acceptance). Overlap test is half-open: `RB && B`. Only bookings with status `CONFIRMED` or `STARTED` count. Examples: booking ends 11:00, turnaround 10: start 11:09 overlaps, 11:10 does not; request ends 11:50 (blocked to 12:00) and a booking starts 12:00: no overlap.

3.2 **Vehicle filter** (all must hold): `organizationId` = request organization; `currentHubId` = hub; `active`; state in {`AVAILABLE`, `RESERVED`}; not relocating; type = requested type; the MVP has no per-department type eligibility; no overlap (3.1). Battery (3.4).

3.3 **Quota (SEARCH only).** Let `P` = bookings of the department with status `CONFIRMED` or `STARTED` whose unbuffered range `[start_at, quota_end)` overlaps `R`, excluding `excludeBookingId`. `maxSimultaneous` = the largest number of bookings of `P` that cover one instant of `R` (maximum simultaneity, not overlap count; quota 2 with [9:00,10:00), [10:00,11:00) and a request [9:30,10:30) is accepted). Refuse when `maxSimultaneous + 1 > effectiveQuota`. `effectiveQuota` comes from the department quota read (no lock). The predicate is the same SQL fragment as WW-30's enforcement and WW-24's usage read (one predicate, one shared test). The turnaround never counts towards quota.

3.4 **Battery.** `startsNow` (the token `now`, or an instant equal to the request's single clock reading; other starts are at least 5 minutes ahead; [PO decision of 2026-12-16](../../WW-30-booking/decisions/BR20-priority-2026-12-16.md)): require a fresh reading and `percent ≥ rules.minBatteryPercent`; unknown or stale fails. Not `startsNow`: no filter, no prediction; show the view. The view is `unknown` when the reading is stale per the freshness policy (the worse of observed and received clocks, age greater than the limit; equal is fresh) or the vehicle never reported.

3.5 **Ranking.** One rule, defined only in WW-30's `VehicleSelector` and cited here: gap = `start − previous.end_at`, where the previous booking is the one with the latest `blocked_until` at or before `start` (none = unlimited); (1) every vehicle with a gap of at least 60 minutes precedes every other; (2) among those, highest battery (unknown last), then largest gap; among the others, largest gap, then highest battery (revision 2 of the [PO decision of 2026-12-16](../../WW-30-booking/decisions/BR20-priority-2026-12-16.md)); (3) lowest public `identifier` (ordinal), then vehicle id. The agreement property (§6) holds because search and create both call it.

3.6 **Reason precedence.** A refused quota wins over no vehicle (the booking refuses in that order). `NO_VEHICLE_AVAILABLE` covers inactive, state, relocation, overlap, battery for now, no vehicle at the hub. It is a 200 answer of the search, not an error. The refusal codes of the write paths (`QUOTA_EXCEEDED`, `OVERLAP`, `VEHICLE_UNAVAILABLE`) are not chosen here: create, change and immediate use map `AssignResult.excluded` through WW-30's `RefusalClassifier` (`OVERLAP` when at least one candidate's only failing reason is `TIME_CONFLICT`, otherwise `VEHICLE_UNAVAILABLE`; official BR1 text).

3.7 **Alternatives.** Computed when the result is empty. `nextFreeStart`: select up to 20 **distinct** instants in SQL (`ORDER BY 1 ASC LIMIT 20`) within `(start, horizon]`: when `reason == NO_VEHICLE_AVAILABLE` (quota has headroom at `start`), start from `SELECT DISTINCT blocked_until` of the hub's vehicles (never let org-wide `quota_end` rows from other hubs exhaust the 20-probe budget), adding `quota_end` only if quota later blocks a tested `blocked_until`; when `reason == QUOTA_EXCEEDED`, start from `SELECT DISTINCT quota_end` of the department's bookings, advancing to `blocked_until` if no vehicle is free there. Test at most 20 probes with the full rules (a future start has no battery rule); the first that passes wins; none → absent. `otherHubs`: the organization's other hubs, nearest first by great-circle distance from the requested hub (tie-break: `hubId` in text order, RQ-12 as approved by the PO), each evaluated for the **requested** interval with the same rules (skipping telemetry reads completely when `!startsNow`, and batching `findByVehicleIds` when `startsNow`); keep up to 3 with `vehicleCount > 0`, examine at most 10 hubs; empty for `QUOTA_EXCEEDED`. Limits (20, 3, 10) were approved in RQ-12 and are constants in one place. No battery or return prediction is used. The same object is placed in WW-30's 409 bodies (`otherHubs` empty for `QUOTA_EXCEEDED`). This step has no time limit of its own, and its failure gives empty alternatives, never a failed answer: [review-questions.md](../review-questions.md) RQ-21.

3.8 **Reads and tenant scope.** All reads run under the caller's tenant scope bound before the transaction. Ports used: `Hubs.find/list` (hub existence, coordinates), `UseRulesApi.rulesFor`, `DepartmentQuotaQuery.quotaOf` (read-only; `lockQuota` is **never** called by search), `LatestTelemetryQuery.findByVehicleIds` (A7 batch read, required upfront to avoid N+1 on SLO2), the freshness policy, and the fleet candidate read (§4). The `booking` table is read by `booking.adapter` with an explicit `organization_id` predicate besides RLS. Booking reading `telemetry.api` is not among the arrows of Specification Table 4.4: flagged in RQ-19. Search takes no `FOR UPDATE`/`FOR SHARE` and holds no lock; it therefore has no position in the global lock order.

## 4. Required fleet read (proposed, owner fleet; A1 in WW-30's `required-api-additions.md`, branch `WW-30-booking`)

`fleet.api.HubVehicles.candidates(UUID hubId, String type)` returns `List<CandidateVehicle(id, identifier, type, state, active, organizationId, currentHubId, relocating, version)>`; read-only, caller scope, no lock, joins a transaction. Existing reads do not suffice: `FleetInventoryQuery`/`InventoryVehicle` has no hub, `VehicleSnapshot` has no type, hub or in-transit marker (`fleet/api/VehicleSnapshot.java`, on the WW-105/WW-33 heads). Approval: fleet's owner (Francisco). WW-29 needs only these fields.

## 5. Failure behaviour

| Failure | Behaviour |
|---|---|
| hub not found in scope | `search` throws a `HubNotFound` value mapped to 404 by the adapter |
| department unknown (`DepartmentNotFoundException`) | caller has no booking department; map to 403 before vehicle evaluation |
| any other exception from a required read | technical error (500), nothing listed; never return partial availability |
| rules unknown (`rulesFor` empty) | technical error, not "all allowed" (fail closed) |
| telemetry read throws | the search fails (500); never a guessed battery |
| any exception | the read-only transaction rolls back; nothing was written |

## 6. Agreement property (contract test shared with WW-30)

For any database state and request without concurrent change, there are two properties, kept apart because `assign` does not repeat the quota check (§2: the caller decides quota under `lockQuota`):

1. **Agreement of the bookability rules (search without the quota decision)**: `assign` over the locked candidates returns at least one vehicle **iff** `search`, with the quota decision left out, returns at least one vehicle. The vehicle chosen by create is the first of the ranking `search` would return. This does not depend on RQ-04.
2. **Search with quota equals booking acceptance**: for `start` later than now, WW-30 create (`CreateBooking`, which decides quota under `lockQuota` and then calls `assign`) is accepted **iff** `search` with the quota decision lists one vehicle. The PO approved quota in search on PR #122 (RQ-04). With a full department quota, `search` reports `QUOTA_EXCEEDED` and `assign` alone would still return a vehicle, so property 1 must never be stated for a full quota. Planned as one parameterised test with a shared state generator (equivalence classes and PICT combinations), run by both stories.

## 7. Approval and consumers

Proposed by WW-29; needs the agreement of the WW-30 developer (Afonso, who writes the code) and Francisco for the fleet read and the organization ports. Consumers: WW-30 create and its alternatives, WW-31 (`excludeBookingId`, mode per XD-09), WW-87 (swap through WW-30's `reassignBooking`, mode `SNAPSHOT`), reassignment (XD-11). Merge order: WW-30's first pull request carries the service; any `booking..` class fails ArchUnit until both ports exist, so WW-29's pull request merges after it. The consumers are written in parallel; the assumptions are listed in [review-questions.md](../review-questions.md) RQ-08 and RQ-18.
