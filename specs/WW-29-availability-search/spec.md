> Status: **Draft / Pending independent approval.** This specification was prepared on 2026-12-13; local implementation and executable evidence are now recorded in [handoff.md](handoff.md). The PO's decisions on PR #122, including no per-department vehicle-type eligibility, supersede conflicting draft wording. The spec/plan and independent QA-oracle approvals remain pending; no Xray execution is claimed. The additional PO decisions of 2026-12-16 are recorded in [autonomous-decisions.md](autonomous-decisions.md).

# Feature Specification: WW-29 — Search available vehicles by hub, type and time

**Feature branch**: `WW-29-availability-search` (base `origin/main` 20e7711)
**Input**: Jira [WW-29](https://work-wheels-tqs.atlassian.net/browse/WW-29) (read 2026-12-13, status To Do, parent WW-17, umbrella Test WW-44); Product Specification (Google Doc) §2.4 FR-U1, §2.6 UC1, §3.2.2 Table 3.2 (BR1, BR3, BR4, BR20, BR22, BR26), Table 3.1, §3.2.5 BR5, §3.2.6 BR17, §4.1 Table 4.2 (SLO2, SLO8), §5.1–5.2, Appendix B; ADR 0002, 0003, 0010, 0011, 0013, 0016, 0017 on `main`; WW-107 decisions D-02, D-05, P-3 (PR #80, not merged); cross-story register XD-01 to XD-22 (PR #102, pending PO).

## Plain summary

Before booking, an employee picks a hub, a vehicle type, a start ("now" or a date and time up to 30 days ahead) and a duration, and sees which vehicles of that type at that hub they could really book for the whole period, with each battery level. "Really book" means the same test that the booking itself will apply: the vehicle belongs to the employee's organization, is active, is at the hub, is not in maintenance or on the move, has the requested type, is free for the whole period **including the 10-minute turnaround after it**, and the department still has quota. A vehicle booked until 11:00 is offered from 11:10, not 11:09.

When nothing fits, the page says so and suggests the next free start at the same hub or another hub of the same organization. Bad input (a non-positive duration, a duration over the maximum, a start more than 30 days away) shows an error next to each wrong field. Nothing about another organization ever appears.

Two things matter more than they look. **First**, the search is advice, not a reservation: another employee can take the vehicle a second later, and the booking (WW-30) checks again under locks. **Second**, search and booking must never disagree about what "available" means, so there is one availability query, specified here and used by WW-30 (and later WW-31 and WW-87). The existing inventory list `GET /api/v1/vehicles` is a different thing and does not change.

## Provenance labels

Every decision carries one label: **Official** (Product Specification, accepted ADR, Jira acceptance criterion); **Recorded decision** (WW-107 D-xx or P-x, recorded by the story developer on PR #80, not merged; no separate Product Owner approval artefact; Jira WW-107 comments 10120/10121); **Derived** (follows from an official rule but the Jira text does not say it); **Engineering recommendation** (this author, not approved); **Pending PO** (needs the Product Owner, listed in [review-questions.md](review-questions.md)); **Developer contract with WW-nn**. Product rules are never invented: where a rule is not approved it is written "Proposed (pending <owner>)".

## Clarifications (what the sources say and where they disagree)

- **Route of SLO2.** The Product Specification (Table 4.2, SLO2) and `doc/content/qa/slo-and-load.md` name `GET /api/v1/vehicles (hub, type, start, duration)`; the k6 script on `main` (`app/load/k6-booking-flow.js:23,63,79`) calls it with `hub`, `type`, `start`, `duration`. Today that route (`fleet/adapter/web/VehicleController.java:57-62`) takes **no parameters**, ignores any it is given, returns every vehicle in scope including inactive, retired and in-maintenance ones, and is closed to employees (`iam/SecurityConfiguration.java:126-127`: `FLEET_MANAGER`, `CLIENT_MANAGER`). The live Specification §5.1 says the inventory interface "must not be confused with availability search", that availability is "a distinct behaviour" and that exact routes are owned by the generated OpenAPI document and contract tests. Jira WW-29 says: do not change the inventory endpoint's semantics; confirm the final route in the plan and keep SLO2 attached to it. **Approved decision (PO, PR #122): use `GET /api/v1/availability` and attach SLO2 to it.** This changes the wording of an agreed SLO and of the k6 script, so the Product Owner (SLO text) and QA (script) must approve. Details in [research.md R1](research.md) and [review-questions.md RQ-01](review-questions.md). *PO approved on PR #122.*
- **"Battery unknown" in search (AC3).** Jira AC3 and BR5 ("Stale vehicles are flagged in search") say the search flags stale telemetry. WW-107 P-3 says the minimal staleness check is built at trip start (WW-87) and "staleness display/history stays with US07/WW-27 (out of I4)". D-02 lists WW-29 for the "display" but defines only the trip-start behaviour. Appendix B of the Specification keeps "when stale or unknown telemetry must prevent reservation or start versus only flag the vehicle" as an open PO question. **This spec treats AC3 as in scope, because it is a Jira acceptance criterion, and limits it to a flag with no history and no last value** (FR-010). The PO approved the flag-only scope on PR #122 (RQ-02).
- **Immediate use versus future start.** BR4 and ADR 0010: the battery is checked "at booking only for now"; a future booking never predicts the charge (forecasting is "an extension, not MVP"). D-02 and P-3 make unknown or stale battery insufficient. Together: for `start = now` a vehicle with an unknown, stale or below-minimum battery is **not listed**; for a later start the battery is shown but never filters. Consequence: AC3's flag is visible only on future starts. *Official (BR4) + Recorded decision (D-02) + Derived; the "not listed for now" step extends D-02 from trip start to immediate booking, Approved by PO on PR #122 (RQ-03).*
- **Quota.** Spec §3.2.2 says availability "depends on time, tenant, eligible type, hub, active flag, lifecycle, buffer and quota", but Jira AC1 does not mention quota. A list that offers vehicles the department's quota will refuse breaks AC1's "vehicles they could actually book". **Approved: the search applies quota at department level** and returns no vehicles with reason `QUOTA_EXCEEDED` (FR-008). *Derived and PO approved on PR #122 (RQ-04).*
- **Which vehicles are candidates for a future start.** Only vehicles parked at the hub **now** (D-05: a vehicle in a trip or in transit has no current hub). Returns are not predicted, so a vehicle now out on a trip is not offered for tomorrow, although the booking could still be swapped at start (BR20). *Derived from D-05 and BR4; PO approved on PR #122 (RQ-05).*
- **"End before start" (AC5).** The request is a start and a duration (UC1, BR3), so there is no end to put before the start. The only way to express that error is a duration of zero or less. The PO confirmed that interpretation on 2026-12-16 (RQ-06, AD-29-02); no end parameter. *PO accepted.*
- **WW-44 (umbrella Test).** Its scenario 2 still says an adjacent slot at 11:00 is accepted; its own "coverage refinement 27 Nov" note, AC2 and BR22 say 11:00 is unavailable and 11:10 is the first free start. It has no scenario for AC3 or AC4. It must be split before implementation ([traceability.md](traceability.md)).
- **Where the shared query is built.** Jira WW-29 says "build it here and reuse it" and links WW-29 as blocking WW-30, but the query reads the `booking` table that WW-30's migration creates, and any `booking..` class fails ArchUnit until both ports exist (`ArchitectureTest.java:116-150`). Resolved as an engineering ruling: this spec holds the **only text** of the query contract; the **code** is written once in WW-30's first pull request; WW-29's pull request adds the HTTP route, its security entry, the page, SLO2 and the k6 change. Order: WW-30, then WW-29, WW-31, WW-87, then WW-88. The Jira link direction is not edited here; changing it is a request to the team (RQ-08).

## User Scenarios & Testing *(mandatory)*

Each Jira acceptance criterion (AC1 to AC6) is one user story with its scenarios; none was reworded. Scenarios marked *(derived)* come from official rules the Jira text leaves implicit. Fixtures use Marta (EMPLOYEE, department Rehabilitation, organization Hospital da Ria), hubs "Outpatient Clinic" and "Main Building", types `ELECTRIC_BIKE` and `CARGO_BIKE`, default rules (maximum 120 minutes, minimum battery 20 percent, turnaround 10 minutes, horizon 30 days, stale after 50 seconds). Times are instants shown in UTC.

### User Story 1 — Only vehicles I could really book are listed (AC1, Priority P1)

**Why**: BR4 (vehicle usable only if available, allocated to the user's organization, of an eligible type, battery at least the minimum), BR1, BR17, ADR 0013 ("an inactive vehicle is never offered"), FR-U1, UC1.

**Independent test**: one hub with six vehicles in different conditions; only the one that satisfies every condition is listed.

**Acceptance scenarios**

1. **Given** "Outpatient Clinic" holds ELECTRIC_BIKEs EB-1 (active, AVAILABLE, battery 80 percent, fresh reading), EB-2 (inactive), EB-3 (MAINTENANCE), EB-4 (RETIRED), EB-5 (active, in a relocation transit) and a CARGO_BIKE CB-1 (active, AVAILABLE), **When** Marta searches hub "Outpatient Clinic", type ELECTRIC_BIKE, start tomorrow 14:00, 60 minutes, **Then** only EB-1 is listed, with battery 80 percent.
2. *(derived)* **Given** CARGO_BIKE is a known type and a vehicle of that type is bookable at the chosen hub, **When** Marta searches type CARGO_BIKE, **Then** that vehicle appears regardless of her department; an unknown catalogue type returns 422.
3. **Given** EB-1 has a CONFIRMED booking [14:30, 15:30), **When** Marta searches ELECTRIC_BIKE tomorrow 14:00 for 60 minutes, **Then** EB-1 is not listed (the requested period overlaps the booking).
4. *(derived)* **Given** the department's quota is 1 and it already holds one booking [14:00, 15:00) on another vehicle, **When** Marta searches [14:30, 15:30), **Then** no vehicle is listed and the reason is `QUOTA_EXCEEDED`. With a booking [14:00, 15:00) and a search for [15:00, 16:00) the quota does not block (adjacent intervals are not simultaneous, BR2; the turnaround does not count towards quota).
5. *(derived)* **Given** EB-1 has battery 19 percent with a fresh reading, **When** Marta searches `start = now`, **Then** EB-1 is not listed; with battery 20 percent it is listed (19 refused, 20 accepted, BR4). For a start tomorrow 14:00 the same 19-percent vehicle **is** listed, showing 19.
6. *(derived)* **Given** two free vehicles at the hub, **When** Marta searches, **Then** they are listed in the order the booking would prefer them: first the vehicles that rested at least 60 minutes since their previous booking or were never booked, by battery and then by rest; after them the others, by rest and then by battery; then lowest `identifier`, then vehicle id (BR20, revision 2 of the [PO decision of 2026-12-16](../WW-30-booking/decisions/BR20-priority-2026-12-16.md); the single ranking rule is WW-30's `VehicleSelector`, cited in [contracts/availability-query.md](contracts/availability-query.md) 3.5).
7. *(derived)* **Given** a vehicle that is `RESERVED` for a window that is open now and is free again from 16:00, **When** Marta searches tomorrow 09:00, **Then** it is a candidate and is listed if no booking overlaps tomorrow 09:00 (the state matters only through the booking ranges and the hub).

### User Story 2 — The turnaround buffer is respected (AC2, P1)

**Why**: BR22 (end 10:00 allows the next use at 10:10, not 10:09), BR1 (exclusion constraint on `(vehicle_id, tstzrange)`; end plus buffer equal to the next start is accepted; one minute less is refused).

**Acceptance scenarios** (one vehicle EB-1, turnaround 10 minutes)

1. **Given** EB-1 is booked [10:00, 11:00) (blocked until 11:10), **When** Marta searches ELECTRIC_BIKE starting 11:09, **Then** EB-1 is not listed; starting 11:10 it is listed; starting 11:00 it is not listed.
2. **Given** EB-1 has a booking starting at 12:00, **When** Marta searches 11:10 for 40 minutes (end 11:50, blocked until 12:00), **Then** EB-1 is listed; for 41 minutes (blocked until 12:01) it is not.
3. *[XD-09, PO approved on PR #122]* **Given** EB-1 is booked [10:00, 11:00) with the 10-minute buffer stored at acceptance and the organization then changes its turnaround from 10 to 15 minutes, **When** Marta searches starting 11:10 and later 11:15, **Then** 11:10 and 11:15 are listed: the stored buffer remains frozen at 10 minutes for the earlier booking, while the new rule applies after the new booking (XD-09, accepted).

### User Story 3 — Stale telemetry shows "battery unknown" (AC3, P1)

**Why**: BR5 (older than the limit is unknown, never a fresh value; "stale vehicles are flagged in search"), Jira AC3. **PO decision (PR #122):** the flag-only display is in I4.

**Acceptance scenarios**

1. **Given** EB-1's last reading is 51 seconds old (limit 50 seconds, equal counts as fresh) and EB-2 has never reported, **When** Marta searches for tomorrow 14:00, **Then** both are listed with `batteryUnknown = true`, `batteryPercent` absent, and the reading time for EB-1 (absent for EB-2); the page shows "battery unknown".
2. **Given** EB-1's reading is exactly 50 seconds old, **Then** it is fresh and the percentage is shown.
3. *(derived)* **When** the same search uses `start = now`, **Then** EB-1 and EB-2 are **not listed** (unknown or stale battery is insufficient, D-02), never shown with a number.

### User Story 4 — Nothing available: say so and suggest something (AC4, P1)

**Why**: UC1 ("No result: clear message and the next free start or another hub"), S2.

**Acceptance scenarios**

1. **Given** every eligible ELECTRIC_BIKE at "Outpatient Clinic" is booked until 15:00 (blocked until 15:10), and one is free at "Main Building" from 14:00, **When** Marta searches "Outpatient Clinic" 14:00 for 60 minutes, **Then** the answer is `200` with an empty list and reason `NO_VEHICLE_AVAILABLE`, `alternatives.nextFreeStart` = 15:10 to 16:10 at the same hub, and `alternatives.otherHubs` = "Main Building" at the requested 14:00 (the same example as WW-30 AC7 / Test WW-114).
2. **Given** nothing is free anywhere in the organization within 30 days, **Then** the answer is empty with no alternatives, and the page says only that nothing is available.
3. **Given** the department's quota blocks the interval, **Then** the reason is `QUOTA_EXCEEDED`, `otherHubs` is empty (another hub does not help) and `nextFreeStart` is the first instant at which both quota and a vehicle allow the same duration (scenario S2 of the Specification).
4. **Given** other hubs belong to another organization, **Then** they are never suggested (AC6).
5. *(derived)* The page never presents an alternative as reserved: it offers to search again at that start or hub.

### User Story 5 — Invalid input shows field errors (AC5, P1)

**Why**: Jira AC5, BR3 (maximum duration; equal accepted, plus one minute refused), BR26 (start at most 30 days ahead), ADR 0016 (422 with `fields`).

**Acceptance scenarios**

1. **Given** the maximum is 120 minutes, **When** Marta searches 120 minutes, **Then** the search runs; with 121 minutes, **Then** `422` with an error on `durationMinutes` and no search.
2. **When** she sends a duration of 0 or less (the only way to express "end before start", see Clarifications), **Then** `422` with an error on `durationMinutes`.
3. **When** the start is exactly now plus 30 days **Then** the search runs; one second later **Then** `422` with an error on `start`.
4. **When** the start is a past instant, or has no time zone offset, or is neither `now` nor an ISO-8601 instant, **Then** `422` on `start`.
5. **When** several fields are wrong at once, **Then** all of them are reported together in one `422` (no search runs, nothing is stored; the search never stores anything).
6. **When** `hubId` is missing or not a UUID, or `type` is missing or not an identifier of the allowed shape, **Then** `422` on that field. A well-formed `hubId` that does not exist or belongs to another organization is a `404` (AC6), not a `422`.

### User Story 6 — Other organizations never appear (AC6, P1)

**Why**: BR17, ADR 0002, ADR 0016, Specification §5.2 ("inaccessible tenant-owned resources must not disclose existence").

**Acceptance scenarios**

1. **Given** hub "North Depot" belongs to Câmara de Vale Verde, **When** an employee of Hospital da Ria searches with its id, **Then** `404 HUB_NOT_FOUND` with the same body as for a random id (except `instance`) and no data about it.
2. **Given** both organizations have an ELECTRIC_BIKE fleet, **When** Marta searches her own hub, **Then** no vehicle, hub or booking of the other organization influences or appears in the result, including under `alternatives`.
3. **Given** a test run with a non-BYPASSRLS database user and no tenant scope bound, **Then** the query reads no booking, vehicle or hub rows (row-level security is the safety net, XD-16).
4. *(derived)* **Given** a caller without the EMPLOYEE role or without a department, **Then** `403 ACCESS_DENIED`; an unauthenticated caller gets `401`.

### Search is advice, not a reservation (cross-cutting, derived)

- **Given** a search listed EB-1 and another employee books EB-1 for the same period a moment later, **When** Marta then books (WW-30), **Then** the booking may be refused with `VEHICLE_UNAVAILABLE` or served with another vehicle; the search response carried `evaluatedAt` and no promise. The search reserves nothing and takes no lock. WW-30 owns the booking-time re-check.
- **Given** the same data and no concurrent change, **When** the booking is requested for the inputs of a search, **Then** the booking (`CreateBooking`, which decides quota) is accepted if and only if the search, with its quota decision (RQ-04, approved on PR #122), listed at least one vehicle; without the quota decision, the search and `assign` agree on the bookability rules (the agreement property, [contracts/availability-query.md](contracts/availability-query.md) §6).

### Edge cases

- **Start `now`.** The server clock resolves it once; the response echoes the resolved `start` and `end`. The battery rule for immediate use applies (FR-009). An explicit instant equal to that clock reading is immediate too. Any other start must be at least 5 minutes after it: one second ahead is refused, exactly 5 minutes is accepted and has no battery rule ([PO decision of 2026-12-16](../WW-30-booking/decisions/BR20-priority-2026-12-16.md), which replaces the RQ-22 answer for this case).
- **Duration and instants.** `durationMinutes` is a whole number of minutes ≥ 1 (BR3). The interval is half-open `[start, start + duration)`; the blocked interval is `[start, start + duration + turnaround)` (BR1, BR22). Boundaries 11:09/11:10 and 11:50/11:51 above.
- **Time zones.** An instant must carry an offset or `Z`; a local time without offset is ambiguous and is refused. Responses use UTC.
- **A vehicle booked later the same day.** It is listed only if the new blocked interval ends before the next booking starts (scenario US2.2).
- **A vehicle reserved or booked by the caller herself.** It is not special: it is blocked for those periods. (Modify, which must exclude the booking being changed, uses the query with `excludeBookingId`; that is WW-31.)
- **Vehicle at the hub but of another organization.** Cannot exist: the vehicle's current hub must belong to the vehicle's organization (WW-105 FK and check, FR-016 of that spec).
- **Hub with no vehicles, no vehicle of the type, or type unknown.** Empty list, reason `NO_VEHICLE_AVAILABLE`; no alternatives for a type the department cannot use.
- **Maintenance or withdrawal not predicted.** A vehicle in MAINTENANCE is not offered even for a start days away; if it returns it will appear in later searches. A blocking fault or ticket after the search is a booking-time matter (WW-30, sweep).
- **Telemetry source fails.** The search fails with a technical error (`500`); it never shows a guessed battery and never silently drops the battery rule.
- **Rule changes between search and booking.** Search uses the current rules; the booking snapshot logic belongs to WW-30 (XD-09).
- **Thousands of past bookings.** Only bookings that overlap the requested interval, plus the one preceding booking per candidate vehicle, are read (plan §3, SLO2).
- **Very short or very long hub lists.** A hub with at most a few dozen vehicles of one type is expected (60 vehicles over four hubs in the SLO2 population); the design does not promise more.

## Requirements *(mandatory)*

### Functional requirements

**Request and validation**

- **FR-001**: An EMPLOYEE MUST be able to call `GET /api/v1/availability` with `hubId`, `type`, `start` (`now` or an ISO-8601 instant with offset) and `durationMinutes`, all required. Other roles get `403`; unauthenticated callers `401`. A caller with the EMPLOYEE role but no department (`bookingDepartmentOf` empty) gets `403 ACCESS_DENIED`. *Official FR-U1, UC1; the route was approved in PR #122. Role gate is the implementation-session choice AD-29-04, pending PO/IAM validation.*
- **FR-002**: Invalid input MUST return `422 VALIDATION_FAILED` with every wrong field in `fields[]` and run no search: `durationMinutes` not an integer ≥ 1; `start` not `now` or an offset instant, in the past, after now but less than 5 minutes ahead (exactly 5 minutes accepted; [PO decision of 2026-12-16](../WW-30-booking/decisions/BR20-priority-2026-12-16.md)), or later than now plus the booking horizon (30 days; exactly 30 days accepted); `hubId` missing or not a UUID; `type` missing or malformed. A duration over the maximum, with every other check passed, returns `422` with `code = MAX_DURATION` (the name BR3 gives) and `fields[{field: "durationMinutes"}]`, as `POST /bookings` does. *Official: Jira AC5, BR3, BR26, ADR 0016. XD-14's "422 only `VALIDATION_FAILED`" needs one amendment (RQ-07).*
- **FR-003**: A `hubId` that is unknown or outside the caller's organization MUST return `404 HUB_NOT_FOUND` with an identical body for both cases. *Official: AC6, BR17; Specification §5.2; XD-14.*

**What is listed**

- **FR-004**: A vehicle MUST be listed only if all of the following hold, evaluated by the one shared availability query: it is allocated to the caller's organization; its current hub is the requested hub; it is `active`; its state is `AVAILABLE` or `RESERVED` (never `MAINTENANCE`, `RETIRED` or `IN_USE`); it is not in a relocation transit; its type equals the requested type (there is no per-department vehicle-type eligibility in the MVP). *Official: BR4, BR17, ADR 0013, ADR 0016; D-05; XD-10. PO decision on PR #122: every known catalogue type is eligible for every department in the MVP.*
- **FR-005**: A vehicle MUST NOT be listed if any `CONFIRMED` or `STARTED` booking of that vehicle has a blocked interval `[start_at, end_at + turnaround)` that overlaps the requested blocked interval `[start, start + duration + turnaround)`, using half-open intervals and the organization's current turnaround for the requested interval. *Official: BR1, BR22, ADR 0003, ADR 0010.*
- **FR-006**: The turnaround is a per-organization rule read from the rules of use (default 10 minutes). Each existing booking contributes its own stored blocked interval; the earlier booking's buffer governs the gap between two bookings. *[XD-09] Official BR22 says only "per organization rule, default 10 minutes"; freezing the buffer per booking at acceptance is XD-09, approved by the PO on PR #122 (RQ-23).* *Approved contract (owner: WW-30 `data-model.md`):* freeze at acceptance only the values that define the booking's own admission (the buffer and the rule parameters used to admit it), as WW-30's booking table defines.
- **FR-007**: The requested organization, hub and vehicle scope MUST come from the caller's tenant scope and membership, never from request parameters. *Official: BR17, ADR 0016, XD-16.*
- **FR-008**: The search MUST apply the department's quota: when the maximum number of simultaneous `CONFIRMED` or `STARTED` bookings of the department within `[start, start + duration)` (unbuffered, half-open) plus one exceeds the department's effective quota, the list is empty and the reason is `QUOTA_EXCEEDED`. The quota predicate is the one WW-30 enforces, not a second implementation. *Derived from Specification §3.2.2 and BR2; PO approved on PR #122 (RQ-04); Developer contract with WW-30 and WW-24 for the single predicate.*
- **FR-009**: Battery rule. For an immediate start (`now`, or an instant equal to the server clock): list a vehicle only if its latest reading is fresh (BR5) and `batteryPercent ≥ minimum battery of the organization` (default 20: 19 refused, 20 accepted; the organization value, never the global `lowBattery`). For any later start: no battery filter and no prediction. *Official BR4, ADR 0010; Recorded decision D-02, P-3; the immediate-use extension is Approved by PO on PR #122 (RQ-03).*
- **FR-010**: For each listed vehicle the response MUST carry the battery percentage when the reading is fresh; when the reading is stale or the vehicle never reported it MUST set `batteryUnknown = true`, omit the percentage and show no last value. Freshness is decided by the shared freshness policy (the worse of the two clocks, equal to the limit is fresh). *Official: BR5, Jira AC3; scope approved by the PO on PR #122 (RQ-02).*
- **FR-011**: Listed vehicles MUST be ordered by the booking ranking: vehicles that rested at least 60 minutes (`start − end_at` of the previous booking; never booked counts as unlimited) come before all others. Among them: highest battery (unknown last), then longest rest. Among the others: longest rest, then highest battery. Then lowest `identifier`, then vehicle id: the single rule of WW-30's `VehicleSelector`, so that create picks the first vehicle the search lists. *BR20 as changed by revision 2 of the [PO decision of 2026-12-16](../WW-30-booking/decisions/BR20-priority-2026-12-16.md), whose record is WW-30's; the tie-break is a developer contract with WW-30.*
- **FR-012**: A listed vehicle shows its public identifier, type, battery fields and nothing else; no internal id, no booking, no other user's data. The user never chooses the vehicle: the booking request carries hub, type, start and duration only. *Official: ADR 0010, BR20.*

**When nothing is listed**

- **FR-013**: An empty result MUST be a `200` with an empty `vehicles` list and a `reason` (`QUOTA_EXCEEDED` takes precedence over `NO_VEHICLE_AVAILABLE`, the same order in which the booking would refuse), never an error status. *Official UC1; Derived.*
- **FR-014**: When the list is empty for a known catalogue type, the response MUST offer `alternatives`: (a) `nextFreeStart`: the earliest start after the requested one, at least 5 minutes from now (rounded up to a whole minute) and within the booking horizon, at which the same duration passes the same query at the same hub (including quota), found among at most 20 candidate instants; (b) `otherHubs`: up to three other hubs of the same organization that have at least one vehicle bookable for the **requested** interval, ordered by great-circle distance from the requested hub then hub id. For reason `QUOTA_EXCEEDED` `otherHubs` is empty. Alternatives are computed from fresh reads, never under locks, and are as advisory as the list. *Official: Jira AC4, UC1; limits and ordering approved by the PO on PR #122 (RQ-12); no time limit of their own, decided by the PO on 2026-12-16 (RQ-21).*
- **FR-015**: No battery prediction anywhere: `nextFreeStart` considers a vehicle at the hub from the booking ranges only, never from an expected charge or an expected return. *Official BR4, ADR 0010.*

**Nature of the result**

- **FR-016**: The response is advisory. It MUST carry `evaluatedAt`, MUST be sent with `Cache-Control: no-store`, MUST NOT reserve, lock, write or count anything, and the page MUST NOT present a listed vehicle as held. *Official: Specification §3.1 (Booking = accepted plan); Derived.*
- **FR-017**: There MUST be exactly one implementation of the bookability rules (FR-004 to FR-006, FR-009, FR-011), written in WW-30's first pull request. WW-30's booking uses it under locks; the search uses it read-only. The two purposes share filters and ranking and differ only in transaction and lock behaviour. *Developer contract with WW-30; Jira WW-29 design ("one availability query shared with WW-30").*
- **FR-018**: `GET /api/v1/vehicles` and `GET /api/v1/vehicles/{id}` MUST keep their current semantics, roles and response; a regression test pins them, including that query parameters are still ignored. *Official: Jira WW-29; Specification §5.1.*

**Page**

- **FR-019**: The search page MUST provide a form for hub (from `GET /api/v1/hubs`), type, start (now or date and time) and duration; show field errors next to the wrong fields in text; show the result list with battery or "battery unknown"; show the empty state with reason and alternatives; offer to repeat the search at an alternative start or hub; state that the result is not a reservation; and pass axe with no critical or serious findings. A search plus a booking must fit the at-most-three-screens journey (SLO8). *Official: Jira WW-29 tests (Playwright with axe), SLO8, QA Manual accessibility.*
- **FR-020 (Proposed, RQ-11)**: The page needs the vehicle type catalogue; no department-specific type restrictions exist in the MVP. A small read `GET /api/v1/availability/options` returns catalogue types with the maximum duration and the horizon. If rejected, the page hard-codes the catalogue and relies on the empty result. *Engineering recommendation.*

**Quality attributes**

- **FR-021**: p95 latency of `GET /api/v1/availability` below 300 ms with 60 vehicles, 10,000 bookings and 50 concurrent users (SLO2). *Official: Table 4.2; route approved by PO on PR #122 (RQ-01).* Planned, not measured.
- **FR-022**: WW-29 MUST add no table, column, index or migration. The previous-booking index (`booking_vehicle_previous`) is in WW-30's index list; if the query plan check (test-strategy) shows another index is needed, it is requested from WW-30's migration. *Engineering recommendation.*
- **FR-023**: A search outcome counter (`found`, `empty`, `quota`, `validation`, `hub_not_found`, `error`) with no subject, booking, vehicle or organization tag. *Engineering recommendation (XD-18 keeps the organization tag off).*

### Key entities

- **Availability request**: organization and department (from the caller), hub, type, start, duration, whether the start is `now`, the evaluation instant.
- **Bookable vehicle**: a vehicle that satisfies FR-004 to FR-009 for a request, with its battery view.
- **Availability result**: `evaluatedAt`, resolved interval, ordered bookable vehicles, optional reason, optional alternatives.
- **Alternatives**: `nextFreeStart` and `otherHubs`.
- Existing records only: vehicle, hub, booking (created by WW-30), rules of use, department quota, latest telemetry. This story adds no table.

## Success criteria *(mandatory)*

Planned targets; nothing has been measured.

- **SC-001**: For every boundary in User Stories 2 and 5 (11:09/11:10, 11:50/11:51, 120/121 minutes, now+30 days/+1 second, battery 19/20 for now, reading 50/51 seconds old) the outcome matches the table above.
- **SC-002**: In a two-organization test run as a non-BYPASSRLS database user, no search result, error body or alternative reveals a hub, vehicle or booking of the other organization (AC6).
- **SC-003**: For a generated set of states and requests (equivalence classes: type, hub, state, active, overlap, buffer, quota, battery, freshness), the search with quota lists at least one vehicle exactly when WW-30's booking (`CreateBooking`) accepts, and the search without the quota decision agrees with `assign`, absent concurrent changes (agreement property, two parts: contract §6).
- **SC-004**: p95 below 300 ms for `GET /api/v1/availability` in the SLO2 workload, with error rate below 1 percent, with `EXPLAIN` evidence that the overlap, quota and previous-booking reads use indexes ([test-strategy.md](test-strategy.md)).
- **SC-005**: The search page has no critical or serious axe findings and every error is announced in text.
- **SC-006**: No existing inventory-endpoint test changes (FR-018).

## Scope and exclusions

**In scope**: the search endpoint and its (optional) options read, the shared availability query and alternatives contract, the search page, SLO2 planning, tests designed for later.

**Not in scope** (owner): creating, changing or cancelling a booking, the booking-time re-check, quota enforcement and locks (WW-30, WW-31); the vehicle chosen at booking and any swap (WW-30, WW-87); starting or ending a trip (WW-87, WW-88); telemetry history, stale display detail and the last reading (WW-27, out of I4 by D-14); creating hubs, rules of use and quotas (WW-105, WW-23); battery forecasting and return prediction (extension, not MVP); a reservation hold or waiting list; push or e-mail notices; changes to the inventory endpoint; the benchmark dataset and the k6 run itself (WW-84, Francisco).

## Dependencies

| Needs | From | State |
|---|---|---|
| Hubs (`Hubs.find/list`, current hub, coordinates) | WW-105, PR #109 | on `main` since 2026-12-15 |
| Rules of use and department quota read | WW-23, PR #111 | open, not on `main` |
| Booking department of an employee | WW-22, PR #110 | open, not on `main` |
| Freshness policy | WW-117, PR #113 | on `main` since 2026-12-15 |
| Latest telemetry read | `telemetry.api.LatestTelemetryQuery` | on `main` |
| Candidate vehicles of a hub and type (`fleet.api`, proposed read A1 of WW-30's `required-api-additions.md`) | fleet (Francisco approves) | implemented in WW-30 (PR #123), approval pending |
| The `booking` table, its exclusion constraint and indexes | WW-30 migration (branch `WW-30-booking`, `specs/WW-30-booking/data-model.md`) | V22 implemented in WW-30 (PR #123), not on `main` |
| `Availability` implementation | WW-30 (PR #123; this spec holds the text) | implemented, not on `main` |

Until the open pull requests merge, this branch compiles only in the tree that [composition/compose.sh](composition/compose.sh) builds.

Jira says WW-29 blocks WW-30; the real order is WW-30 first (Clarifications, RQ-08).

## Contracts (summaries; full text in `contracts/`)

- [contracts/availability-search-rest-api.md](contracts/availability-search-rest-api.md): the REST contract (owner WW-29): route, parameters, response, Problem Details, 401/403/404/409/422.
- [contracts/availability-query.md](contracts/availability-query.md): the shared query (single text here; code in WW-30's first pull request; consumers WW-30, WW-31, WW-87, reassignment): request, result with per-vehicle exclusion reasons, eligibility modes, search versus assign purposes, alternatives, agreement property.
- Consumed, owned elsewhere: `organization.api.Hubs`, `UseRulesApi`, `DepartmentQuotaQuery` and `MembershipService.bookingDepartmentOf` (existing in the WW-105, WW-23 and WW-22 branches); `telemetry.api.LatestTelemetryQuery` and the freshness policy; the proposed `fleet.api` read of hub candidates (summarised in the query contract, full text with its implementer WW-30, approval by fleet's owner).

## Security and tenant isolation

- The route is `GET` and read-only; no CSRF token is needed; the session cookie or bearer token identifies an EMPLOYEE (ADR 0014).
- Tenant scope is bound before the read-only transaction starts (XD-16). Every table read is protected by row-level security; the booking table (WW-30) must be `ENABLE` and `FORCE ROW LEVEL SECURITY` with a tenant policy and a two-organization test.
- `FleetApi.findById` and `LatestTelemetryQuery` open a system scope; inside an open transaction the caller's tenant binding is not widened (the scope is bound once in `TenantTransactionManager.doBegin`), and the query feeds them only vehicle ids it has already read under the caller's scope.
- Another organization's hub id, an unknown id and a hub of another organization give the same `404`. ADR 0016 names no HTTP status for cross-tenant ids; the status comes from the Specification §5.2 rule that inaccessible resources "must not disclose existence" and the existing behaviour of the inventory endpoint, and is recorded in XD-14 (pending approval).
- Responses contain only the vehicle's public identifier and battery view; they carry `Cache-Control: no-store`.
- The search is cheap for a caller to repeat and an empty result runs bounded probes; a per-subject limit is open (RQ-21). There is no time limit for the alternatives, only limits on how much is examined.
- No logs of subject, vehicle or hub identifiers beyond the existing request log; no personal data in metrics.

## Pending decisions

| Id | Decision | Owner | Recommendation |
|---|---|---|---|
| RQ-01 | Route of SLO2: new `GET /api/v1/availability`, SLO2 text, k6 script | PO (SLO text), Afonso and Francisco (route), QA (k6) | New route; correct the SLO2 wording, Table 4.2, the baseline and slo-and-load |
| RQ-02 | Is the "battery unknown" flag in I4 (AC3) or WW-27 (P-3)? | PO | In I4, flag only |
| RQ-03 | Unknown or stale battery is not listed for `start = now` | PO | Yes (consistent with D-02) |
| RQ-04 | Does search apply quota? | PO | Yes, as department-level `QUOTA_EXCEEDED` |
| RQ-05 | Candidates are the vehicles at the hub now | PO | Yes; no return prediction |
| RQ-06 | AC5 "end before start" means non-positive duration | Product Owner (Jira wording) | Implementation-session choice AD-29-02: duration ≤ 0; validate and correct Jira wording |
| RQ-07 (**accepted 2026-12-15**, PR #102) | XD-14 amendment: 422 also carries BR3's `MAX_DURATION` (the code itself is decided: BR3 names it) | XD-14 editors (PR #102), QA | Amend XD-14; same code on search and booking |
| RQ-08 | Jira link "WW-29 blocks WW-30" contradicts the build order (WW-30 first; code of the query in WW-30's first PR) | team (Jira owner), Afonso | Invert the link or make it "relates to"; not edited by this spec |
| RQ-09 | The fleet read of hub candidates (A1) | Francisco (fleet) | Approve the minimum fields |
| RQ-10 | EMPLOYEE gate for the new route in `SecurityConfiguration` | Francisco (iam) | Add one rule |
| RQ-11 | Options read for the type selector | Afonso | Add it |
| RQ-12 | Alternatives limits and ordering | PO | Keep the proposal, tune by measurement |
| RQ-13 | k6 script changes (route, parameters, type, response shape) | QA, Francisco (WW-84) | Change with the SLO2 text |
| RQ-14 | Split WW-44 | QA | Per criterion, [traceability.md](traceability.md) |
| RQ-15 | A further index beyond WW-30's list (`booking_vehicle_previous` is already in it) | Afonso after `EXPLAIN` | Only if the plan needs it, requested from WW-30's migration |
| RQ-16 | Start slightly in the past | Afonso | Refuse any past instant; the page sends `now` |
| RQ-17 | Hand-over from a result to the booking page; one owner per k6 change (WW-29: the `search` step; WW-30: the booking steps) | Afonso (WW-30 UI) | Prefilled hub, type, start, duration |
| RQ-18 | Cross-story contracts (columns, shared quota predicate, `excludeBookingId`, `assign` result, agreement test) | Afonso, Francisco | Confirm; text in this folder and in WW-30's `data-model.md` |
| RQ-19 | Booking reads `telemetry.api` (and WW-88 `maintenance.api`), arrows not in Table 4.4 | PO / document owner, Afonso | Add the arrows to Table 4.4, or read telemetry through `fleet.api` |
| RQ-20 | Interim rule while `UseRulesApi` is absent | Product Owner | Closed on PR #122: the MVP has no department-level type eligibility; all known catalogue types are eligible in every department |
| RQ-21 | Per-subject limit on the route (time limit of the alternatives **decided** by the PO on 2026-12-16: none) | Nuno, Afonso | Reuse the limiter built for WW-85/WW-87 |
| RQ-22 | Two definitions the oracles need: "now" (only the token `now`, or also an instant equal or close to the server clock) and the stale limit (50 s assumed) | PO, Afonso, Nuno | `now` = the token only (since 2026-12-16 also an instant equal to the clock; other starts at least 5 minutes ahead); limit from the freshness policy configuration |
| RQ-23 | Buffer after a rule change: frozen per booking at acceptance (XD-09) or current rule | PO | Frozen at acceptance for the booking's own admission values (XD-09 recommendation, text owned by WW-30; Proposed); US2.3 shows both outcomes |

## Requirement origin

| Requirement | Origin |
|---|---|
| FR-001, FR-012, FR-019 | FR-U1; UC1; ADR 0010 (user chooses hub, type, start, duration; the system assigns); Jira AC1; SLO8; QA Manual accessibility |
| FR-002 | Jira AC5; BR3; BR26; ADR 0016 |
| FR-003, FR-007, SC-002 | Jira AC6; BR17; ADR 0002, 0016; Specification §5.2; XD-14, XD-16 |
| FR-004 | BR4; ADR 0013; D-05; XD-10; Jira AC1 |
| FR-005, FR-006 | BR1; BR22; ADR 0003, 0010; XD-09; Jira AC2 |
| FR-008 | Specification §3.2.2; BR2; ADR 0003; S2; Derived (RQ-04) |
| FR-009, FR-010 | BR4; BR5; ADR 0010; D-02; P-3; Jira AC3; Appendix B (open) |
| FR-011 | BR20; ADR 0010 |
| FR-013 to FR-015 | UC1; Jira AC4; BR4 (no forecasting) |
| FR-016, FR-017 | Specification §3.1 and §3.3.2; Jira WW-29 design; Developer contract with WW-30 |
| FR-018 | Jira WW-29; Specification §5.1 |
| FR-020 | Engineering recommendation |
| FR-021 | SLO2, Table 4.2; ADR 0017 |
| FR-022, FR-023 | Engineering recommendation; XD-18 |

## Verification strategy (summary; detail in [test-strategy.md](test-strategy.md))

Verification uses pure-domain unit and jqwik properties, PICT vectors checked against an independent oracle and the shared evaluator, Testcontainers API/RLS integration tests, and Playwright with axe. Executed results and their exact verification composition are recorded in [handoff.md](handoff.md); the designed Gherkin/Xray cases are not claimed as executed. The SLO2 k6 search step is implemented, but its performance run and `EXPLAIN` evidence remain with WW-84 and its approved dataset.

## Approval status

| Item | State |
|---|---|
| This specification | Draft / Pending independent approval; approver: none. Checkpoint 1 (QA Manual §2.3): the Product Owner approves `spec.md` and `plan.md`; QA approves the test oracles. The AI author, the story assignee approving their own proposals, and the co-preparing developer do not count as approval. |
| Product decisions RQ-01 to RQ-05, RQ-12, RQ-19, RQ-22, RQ-23 | PO approved on PR #122 (2026-12-14) |
| Developer contracts with WW-30, WW-31, WW-87 (query), fleet (A1), iam (route gate), WW-23, WW-105 | Proposed; each needs the other developer's agreement on its PR |
| Test oracles and the split of WW-44 | Designed independently (`test-design/`, designed only); QA approval and the split of WW-44 pending |
