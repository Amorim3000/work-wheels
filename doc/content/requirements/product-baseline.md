# Product baseline (generated)

!!! warning "Generated file: do not edit"
    Regenerate with `python3 doc/tools/product_baseline.py` (see `doc/tools/README.md`). The Product Specification Google Doc is the authority; this page is an index of its stable identifiers.

| Provenance | Value |
| --- | --- |
| Source | [Work Wheels: product specification report](https://docs.google.com/document/d/18p4Uql2_2QI4oAJW3QtpVEb1s9XcJhCKSQe9QsCZ5wk/edit) |
| Source revision (Drive modifiedTime) | `2026-12-21T18:47:36.404Z` |
| Input SHA-256 | `0ac579a94fbfcda22ab4c99b1caf44878d5629efae4b52848a01b3ec2e22dba7` |
| Generator version | 1 |
| Approved change references | WW-117 / WW-294 / PO checkpoint 2026-12-21 |
| Review status | First baseline: pending Product Owner / QA review |

## Functional requirements (29)

| ID | Requirement | Tag | Priority |
| --- | --- | --- | --- |
| FR-C1 | The client defines rules of use: maximum duration, who may use which vehicles, vehicles held per hub. MVP decision: per-department vehicle-type eligibility is out of scope. | E §4.1 | Must |
| FR-C2 | The client sets department quotas and views usage against them | D | Must |
| FR-C3 | The client manages departments, employees and roles | D | Must |
| FR-C4 | Business KPIs: utilization, availability against the SLA, uses per day, time to repair | E §4.1 | Must |
| FR-C5 | Technology metrics: API latency, error rate and telemetry lag. v1.0: available platform metrics; organization-scoped collection that is unavailable remains disabled and is shown as unavailable. Complete organization-scoped metrics are post-MVP (WW-117/XD-18, PO 21 Dec). | E §4.1 | Must |
| FR-M1 | Registration and authentication | E §4.1 | Must |
| FR-M2 | Role-based access for end user, operator (including technician), client manager and admin | E §4.1 | Must |
| FR-M3 | The platform admin manages accounts and monitors platform health | E §3.2 | Should |
| FR-O1 | The operator registers and edits vehicles | E §4.1 | Must |
| FR-O2 | The operator registers hubs | E §4.1 | Must |
| FR-O3 | The operator manages the lifecycle (available, reserved, in use, maintenance, retired) including activating and deactivating | E §4.1 | Must |
| FR-O4 | Maintenance tickets with an SLA deadline are opened and assigned to a technician | E §4.1 | Must |
| FR-O5 | An operator dashboard shows fleet status and open tickets | E §4.1 | Must |
| FR-O6 | A technician lists, updates and resolves tickets | E §3.2 | Must |
| FR-O7 | The operator creates organizations and allocates vehicles; relocates vehicles between organizations | D | Should (lowest, ADR 0017) |
| FR-O8 | Vehicles move between hubs (§3.1 managed service) | E §3.1 | Should |
| FR-P1 | A deposit is processed in a payment sandbox or simulated gateway | E §4.1 | Must |
| FR-P2 | An overtime charge is processed in the same way | E §4.1 | Must |
| FR-T1 | Telemetry is consumed from the simulator through one integration interface | E §4.4 | Must |
| FR-T2 | Telemetry is reflected in vehicle state (for example, low battery cannot be booked) | E §4.1 | Must |
| FR-T3 | Vehicle detail shows latest telemetry and history | D | Should |
| FR-T4 | The simulator is a separate container; replacing it changes only the adapter | E §4.4 | Must |
| FR-U1 | An end user finds available vehicles by hub and type for a time slot | E §4.1 | Must |
| FR-U2 | An end user books a vehicle for a period | E §4.1 | Must |
| FR-U3 | An end user starts an immediate use | E §4.1 | Must |
| FR-U4 | An end user ends the use at a hub | E §4.1 | Must |
| FR-U5 | A user modifies or cancels a future booking (API-only in the MVP; UI deferred) | D | Should |
| FR-U6 | A user dashboard shows active and past uses and charges | E §4.1 | Must |
| FR-U7 | A user reports a faulty vehicle | D | Should |

## Business rules (26)

| ID | Rule | Boundary and examples |
| --- | --- | --- |
| BR1 | A vehicle has at most one active booking at any instant (D ADR 0003, 0010) | Intervals are half-open and each booking's interval is extended by the turnaround buffer of BR22: end plus buffer equal to the next start is accepted; one minute less is refused with OVERLAP. Enforced by an exclusion constraint on (vehicle_id, tstzrange). The buffer does not count toward quota simultaneity (BR2) |
| BR2 | Simultaneous bookings of a department never exceed its quota (D ADR 0003, US03) | Quota at most the organization's allocated vehicles (US03). N equals quota: accepted; N plus one: QUOTA_EXCEEDED. A quota lowered below current use blocks new bookings and keeps existing ones. Adjacent intervals are not simultaneous |
| BR3 | A booking is requested as a start and a duration, and the duration may not exceed the maximum (E §4.1; D ADR 0010) | Start is now (including an explicit instant equal to the request reference) or strictly future from +5 minutes to +30 days inclusive. Maximum per organization, default 2 hours; equal accepted, above maximum 422 MAX_DURATION. |
| BR4 | A vehicle can be used only if available, active, allocated to the user's organization, of the requested eligible catalogue type, and its battery meets the minimum at start (E §4.1; D ADR 0010). No department-level vehicle-type eligibility in MVP. | Minimum battery percent is a per-organization rule, default 20 percent: 19 refused, 20 accepted. Check at start of use (and at booking only for "now"); stale or unknown battery is insufficient. Swap for an equivalent eligible vehicle with sufficient battery or refuse start (BR20; D-02). Forecasting battery over future bookings is an extension, not MVP. |
| BR5 | Telemetry older than a staleness limit is shown as unknown, never as a fresh value (D US07 AC4) | Limit is a parameter, default five publish intervals. Unknown or stale is insufficient at trip start (D-02/P-3); backend check belongs to WW-87. Last value remains visible with age for diagnosis; full display/history remains US07/WW-27. |
| BR6 | A fault of a blocking category makes the vehicle unavailable and opens one ticket per vehicle and unresolved fault; a non-blocking fault opens a ticket without blocking (D ADR 0006, 0013, US08) | Blocking: brakes, battery, motor, anything safety-related; non-blocking: cosmetic. Repeated events create no second ticket; recovered battery does not clear a maintenance restriction. On blocking fault, reassign future bookings where possible as soon as known. During an active trip, keep the trip active; safe return to hub or operator recovery if impossible, then maintenance (D-04/R-4). Unknown codes are blocking. Telemetry checks: offline after five publication intervals by default; outside active trips, a drop of ≥15 percentage points between consecutive readings <10 minutes apart or movement between readings raises an operator alert. Configurable defaults; 24 h alert window; equal timestamps deduplicated. No sliding battery window for MVP. Exact GPS coordinates are used for simulator MVP; real GPS tolerance is post-MVP. |
| BR7 | Telemetry processing is idempotent (D ADR 0006) | A message with observed_at older than the stored last-seen time is ignored; delivery is at least once Equal-timestamp duplicates must have no repeated side effects. |
| BR8 | An immediate use is a booking that starts now with a planned end (D (derived from ADR 0003), ADR 0010) | Planned end is now plus the requested duration, at most the maximum duration (needed because BR1 needs a bounded interval) |
| BR9 | An in-progress booking cannot be cancelled; the user ends the trip instead (D US11 AC4) | — |
| BR10 | A trip ends at a hub (E §4.1; D ADR 0011) | Hub must exist and belong to the organization. Re-check actual capacity atomically under the hub lock; a full hub refuses the return and BR24 applies (R-3). |
| BR11 | A hub never holds more vehicles than its capacity (E §4.1; D ADR 0011) | Hard limit, never exceeded. The operator sets physical capacity; the client sets its rule within it (§4.1). Count only vehicles whose optional currentHub is this hub; vehicles in use or transit have none. Current hub is distinct from organization allocation. Re-check under lock at return; concurrent returns to the last place: one succeeds, the other is refused; no exceptional capacity (D-05, R-3). |
| BR12 | A deposit hold must be accepted before trip activation and is released at valid hub return (D ADR 0012, 0007, 0009, 0020; D-03/D-16). | Amount per organization, sandbox default 10 EUR. Request at start, not booking; activate only after acceptance. Refusal keeps booking until no-show; timeout PENDING. Store PaymentIntent ID before confirmation; recover by stored ID, void/close only if booking ends before activation (R-1). Capture on overdue recovery closure (BR25), but release only when the user reported a fault during the trip and the operator confirms it at closure (R-4/Q-05). Capture/release outcomes are mutually exclusive. A valid overdue return releases the deposit and closes the recovery ticket. |
| BR13 | A trip that ends after planned end plus a grace period incurs an overtime charge per started 15-minute block (E §4.1; D ADR 0012) | Grace per organization rule, default 10 minutes; sandbox rate 2 EUR per started 15-minute block, counted from effective grace end (25 minutes with BR24 default extension). At grace end no charge; one minute later one block. One OVERTIME operation per trip at return or overdue closure; charge freezes at BR25 threshold. For fault recovery, stop accrual once reported and stationary for at least one minute; retain earlier accrual (R-4). Evaluate the stationary proof at return/closure as well as in the periodic job, preserving the user's report even when a ticket is deduplicated. Warnings 5 minutes before end (bookings longer than 15 minutes), at end and every 15 minutes during overtime; in-app MVP. |
| BR14 | Each charge operation has a logical key built from trip and kind (DEPOSIT_HOLD, DEPOSIT_RELEASE, DEPOSIT_CAPTURE, OVERTIME); record it before Stripe calls (D ADR 0007, 0020; D-08). | A retry or timeout never produces a second charge; one OVERTIME operation per trip. For deposit holds, persist PaymentIntent ID before confirmation; recovery uses stored ID, never search or expired idempotency keys (R-1). |
| BR15 | Charges are attributed to the user's department and are not an invoice to the client (E §4.3; D ADR 0009) | No invoice or statement is generated |
| BR16 | A ticket has an SLA deadline set at creation (E §4.1; D ADR 0013) | Deadline equals creation time plus SLA by priority: global MVP defaults P1 4 h, P2 24 h, P3 72 h. Telemetry tickets: BRAKES, SAFETY, UNKNOWN → P1; BATTERY, MOTOR → P2; COSMETIC_BODY, COSMETIC_SADDLE → P3. Priority and blocking are independent; operator chooses blocking for manually reported tickets (category initializes the UI only). Overdue recovery tickets are P1, blocking, 4 h. |
| BR17 | Tenant-owned data is read and written only within the caller's organization (D ADR 0002, 0016) | Only operator roles may cross organizations. An automatic safety net (row-level security or a Hibernate filter) returns nothing when a filter is forgotten |
| BR18 | A vehicle returns to available only when no blocking condition remains (D US15 AC2) | An unresolved blocking ticket or active blocking fault keeps the vehicle in Maintenance. Ticket resolution or disappearance of a fault alone never releases it. Explicit operator release follows physical placement in the appropriate hub and readiness confirmation, with fresh telemetry where applicable (W35-D6; stale/missing readings are not proof). Inactive vehicles remain inactive; retired vehicles cannot be released. Cosmetic tickets do not block. Low battery alone keeps Available but not offered for immediate use (BR4). Active trip fault handling follows D-04/R-4. |
| BR19 | Moving an employee between departments never deletes bookings (D) | Existing bookings keep counting against the old department until they end; new bookings count against the new one (US02 AC7) |
| BR20 | The system, not the user, chooses the vehicle (D ADR 0010) | At booking a vehicle of the requested type and hub is assigned. Eligible candidates with at least 60 minutes since the preceding booking (including no preceding booking) rank before shorter gaps. Within the first group, prioritize fresh battery then gap; within the second, gap then fresh battery; descending, deterministic ties. Until trip start it may be swapped for an equivalent eligible vehicle. Reassignment is atomic; future reservations do not filter on current battery. |
| BR21 | A booking whose trip has not started 15 minutes after its start is released (D ADR 0010) | No-show timeout per organization rule, default 15 minutes; the vehicle and the quota slot are freed; no fee is charged |
| BR22 | Consecutive bookings of a vehicle are separated by a turnaround buffer (D ADR 0010) | Per organization rule, default 10 minutes; with a booking ending at 10:00, the next may start at 10:10, not 10:09 |
| BR23 | The hubs can always hold the whole fleet, with a margin (D ADR 0011) | Per organization, using each hub's effective capacity (the client's rule, never exceeding physical capacity). Blocking: sum of effective capacities is at least allocated vehicles; reject any allocation, relocation or capacity change that violates the invariant (D-07; ADR 0011). Warning only: A × sum of effective capacities ≥ number of vehicles, with A = 0.75 by default (about 25 percent free places). |
| BR24 | A user who cannot return at a full hub gets time to reach another (D ADR 0011) | Add 15 minutes to ordinary overtime grace once per trip on encountering a full hub; show nearest hub with space. A second full hub gives no new extension. After overdue threshold, an extension changes neither frozen charge nor threshold (D-06, P-2, R-2/R-3). |
| BR25 | A trip much later than planned becomes overdue (D ADR 0012) | Overdue when delay from planned end reaches (F − 1) × booked duration, F per organization rule, default 2 (30-minute booking overdue 30 minutes after end). Freeze overtime charge at this threshold, alert operator and create recovery ticket for technician assignment; later full-hub extensions cannot change threshold or frozen charge. With defaults, 30-minute booking returned 90 minutes late costs EUR 4, not EUR 12 (R-2). A very short trip may become Overdue while overtime is €0: no minimum cap. A recovered vehicle enters Maintenance without a hub, preserving active flag and organization; explicit operator release only after placement and readiness. Vehicle is never shut down remotely. |
| BR26 | Booking horizon and atomic changes before trip start (D ADR 0010) | A booking may start now or 5 minutes to 30 days ahead (inclusive). Changes to a future booking validate the complete resulting period, availability, quota and maximum duration atomically; failure preserves the original booking. Q12: duration-only shortening or lengthening with unchanged future start is allowed even less than 5 minutes before start; the minimum lead applies when the start is changed. Extension of an active trip is outside the MVP. |

## Service level objectives (8)

| ID | Objective | Target | Load profile |
| --- | --- | --- | --- |
| SLO1 | Booking is fast | p95 latency of POST /api/v1/bookings below 500 ms and error rate below 1 percent | 50 concurrent virtual users for 5 minutes, mixed organizations |
| SLO2 | Search is fast | p95 latency of GET /api/v1/availability (hub, type, start, duration) below 300 ms | 50 concurrent users, 60 vehicles, 10 000 bookings |
| SLO3 | Telemetry is processed promptly | p95 lag from observed_at to the latest-state update below 5 s | 100 simulated vehicles, 10 messages per second sustained for 5 minutes |
| SLO4 | No double booking and no quota overrun under concurrency | 0 overlapping bookings and 0 quota overruns | 200 concurrent attempts on the last slot of one vehicle and of one department |
| SLO5 | The dashboard loads quickly | p95 of the user dashboard and KPI endpoints below 800 ms | 25 concurrent users |
| SLO6 | The API stays up during the load window | 99 percent of /actuator/health probes succeed during a 30-minute run (a test window, not production uptime) | Continuous probe |
| SLO7 | Charges are never duplicated | 0 duplicate ledger entries after 100 forced retries and timeouts | A stub of Stripe's HTTP API (or Stripe test mode) that fails and times out |
| SLO8 | A user can book quickly | At most 3 screens from opening the app to a confirmed booking (persona goal of under a minute) | Scripted journey |

## Approved policy parameters

| Parameter (rule) | Approved default | Scope / boundary |
| --- | --- | --- |
| Booking horizon (BR26) | 30 days | Organisation; future starts from +5 min through +30 days inclusive |
| Deposit (BR12) | €10 | Organisation; simulated, hold at start |
| Full hub allowance (BR24) | 15 min | Approved extra time; nearest hub with space |
| Hub margin (BR23) | A = 0.75 | Organisation; warning only, hard limit separate |
| Maximum duration (BR3) | 120 min | Organisation; equal accepted, +1 min refused |
| Minimum battery (BR4) | 20% | Organisation; 19% refused, 20% meets threshold |
| No-show (BR21) | 15 min | Organisation; at 15 min release, no charge |
| Overdue factor (BR25) | F = 2 | Organisation; delay ≥ (F−1) × duration |
| Overtime grace (BR13) | 10 min | Organisation; no charge at end + grace |
| Overtime rate (BR13) | €2 / started 15 min | Organisation; cap at overdue |
| SLA (BR16) | P1 4h; P2 24h; P3 72h | Global MVP priority defaults; deadline = created + SLA; per-organization SLA configuration post-MVP |
| Staleness (BR5) | 5 publish intervals | Technical; older than limit = unknown |
| Turnaround (BR22) | 10 min | Organisation; next start at end + buffer; quota excludes buffer |
