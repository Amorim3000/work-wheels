# Product baseline (generated)

!!! warning "Generated file: do not edit"
    Regenerate with `python3 doc/tools/product_baseline.py` (see `doc/tools/README.md`). The Product Specification Google Doc is the authority; this page is an index of its stable identifiers.

| Provenance | Value |
| --- | --- |
| Source | [Work Wheels: product specification report](https://docs.google.com/document/d/18p4Uql2_2QI4oAJW3QtpVEb1s9XcJhCKSQe9QsCZ5wk/edit) |
| Source revision (Drive modifiedTime) | `2026-11-27T17:57:36.914Z` |
| Input SHA-256 | `b04351296e54e07d1611f9eb9c114a1bc1b218a42a568d20dfc95a16a0d5cbd4` |
| Generator version | 1 |
| Approved change references | none |
| Review status | First baseline: pending Product Owner / QA review |

## Functional requirements (29)

| ID | Requirement | Tag | Priority |
| --- | --- | --- | --- |
| FR-C1 | The client defines rules of use: maximum duration, who may use which vehicles, vehicles held per hub | E §4.1 | Must |
| FR-C2 | The client sets department quotas and views usage against them | D | Must |
| FR-C3 | The client manages departments, employees and roles | D | Must |
| FR-C4 | Business KPIs: utilization, availability against the SLA, uses per day, time to repair | E §4.1 | Must |
| FR-C5 | Technology metrics: API latency, error rate, telemetry lag | E §4.1 | Must |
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
| FR-U5 | A user modifies or cancels a future booking | D | Should |
| FR-U6 | A user dashboard shows active and past uses and charges | E §4.1 | Must |
| FR-U7 | A user reports a faulty vehicle | D | Should |

## Business rules (26)

| ID | Rule | Boundary and examples |
| --- | --- | --- |
| BR1 | A vehicle has at most one active booking at any instant (D ADR 0003, 0010) | Intervals are half-open and each booking's interval is extended by the turnaround buffer of BR22: end plus buffer equal to the next start is accepted; one minute less is refused with OVERLAP. Enforced by an exclusion constraint on (vehicle_id, tstzrange). The buffer does not count toward quota simultaneity (BR2) |
| BR2 | Simultaneous bookings of a department never exceed its quota (D ADR 0003, US03) | Quota at most the organization's allocated vehicles (US03). N equals quota: accepted; N plus one: QUOTA_EXCEEDED. A quota lowered below current use blocks new bookings and keeps existing ones. Adjacent intervals are not simultaneous |
| BR3 | A booking is requested as a start and a duration, and the duration may not exceed the maximum (E §4.1; D ADR 0010) | Start is "now" or a date and time. Maximum per organization rule, default 2 hours. Equal to the limit: accepted; limit plus one minute: MAX_DURATION |
| BR4 | A vehicle can be used only if it is available, allocated to the user's organization, of an eligible type for the user's department, and its battery is at least the minimum (E §4.1; D ADR 0010) | Minimum battery percent is a per-organization rule, default 20 percent: 19 refused, 20 accepted. Hubs charge parked vehicles, so the battery is checked at the start of use (and at booking only for "now"); a vehicle below the minimum is swapped (BR20). Forecasting battery over future bookings is an extension, not MVP |
| BR5 | Telemetry older than a staleness limit is shown as unknown, never as a fresh value (D US07 AC4) | Limit is a parameter, default five publish intervals. Stale vehicles are flagged in search |
| BR6 | A fault of a blocking category makes the vehicle unavailable and opens one ticket per vehicle and unresolved fault; a non-blocking fault opens a ticket without blocking (D ADR 0006, 0013, US08) | Blocking: brakes, battery, motor, anything safety-related; non-blocking: cosmetic. Repeated messages or reports create no second ticket; recovered battery does not clear a maintenance restriction (US08 AC5 to AC7). Telemetry checks: silent longer than the staleness limit shows offline; abnormal battery drop or movement without an active trip alerts the operator |
| BR7 | Telemetry processing is idempotent (D ADR 0006) | A message with observed_at older than the stored last-seen time is ignored; delivery is at least once Equal-timestamp duplicates must have no repeated side effects. |
| BR8 | An immediate use is a booking that starts now with a planned end (D (derived from ADR 0003), ADR 0010) | Planned end is now plus the requested duration, at most the maximum duration (needed because BR1 needs a bounded interval) |
| BR9 | An in-progress booking cannot be cancelled; the user ends the trip instead (D US11 AC4) | — |
| BR10 | A trip ends at a hub (E §4.1; D ADR 0011) | Hub must exist and belong to the organization. A hub at capacity refuses the return and BR24 applies |
| BR11 | A hub never holds more vehicles than its capacity (E §4.1; D ADR 0011) | Hard limit, never exceeded. The operator sets the physical capacity; the client sets its rule of use within it (§4.1). Enforcement module decided in I3 (audit F12) Concurrent returns to last place: at most one accepted. |
| BR12 | A deposit is held when the trip starts and released when the trip ends at a hub (D ADR 0012, 0007, 0009) | Amount per organization, sandbox default 10 EUR. Held at start, not at booking, because a booking can be up to 30 days ahead. The deposit is captured instead of released when the user does not return the vehicle and the operator closes the trip after recovering it (BR25) |
| BR13 | A trip that ends after planned end plus a grace period incurs an overtime charge per started 15-minute block (E §4.1; D ADR 0012) | Grace per organization rule, default 10 minutes; sandbox rate 2 EUR per block. End at exactly planned end plus grace: no charge; one minute later: one block. The charge stops growing when the trip becomes overdue (BR25). The user is warned 5 minutes before the end (bookings longer than 15 minutes), at the end ("return by HH:MM") and every 15 minutes while overtime runs; in the MVP warnings are shown in the app |
| BR14 | Each charge call carries an idempotency key built from trip and charge kind; the charge is recorded before the gateway is called (D ADR 0007) | A retry or a timeout never produces a second charge |
| BR15 | Charges are attributed to the user's department and are not an invoice to the client (E §4.3; D ADR 0009) | No invoice or statement is generated |
| BR16 | A ticket has an SLA deadline set at creation (E §4.1; D ADR 0013) | Deadline equals creation time plus the SLA for its priority. Hours are a client contract term, default P1 (safety) 4 h, P2 24 h, P3 72 h |
| BR17 | Tenant-owned data is read and written only within the caller's organization (D ADR 0002, 0016) | Only operator roles may cross organizations. An automatic safety net (row-level security or a Hibernate filter) returns nothing when a filter is forgotten |
| BR18 | A vehicle returns to available only when no blocking condition remains (D US15 AC2) | An unresolved blocking ticket or active blocking fault keeps it in Maintenance; cosmetic tickets do not block. Low battery alone keeps Available but not offered (BR4). |
| BR19 | Moving an employee between departments never deletes bookings (D) | Existing bookings keep counting against the old department until they end; new bookings count against the new one (US02 AC7) |
| BR20 | The system, not the user, chooses the vehicle (D ADR 0010; PO decision revision 2, 2026-12-16) | After eligibility, gap >=60 minutes (including no prior booking) forms the first group; all its vehicles precede candidates with shorter gaps. Group 1 sorts by fresh battery then gap descending; group 2 by gap then fresh battery descending. Assignment and reassignment share this rule. Until the trip starts a vehicle may be swapped for an equivalent vehicle. |
| BR21 | A booking whose trip has not started 15 minutes after its start is released (D ADR 0010) | No-show timeout per organization rule, default 15 minutes; the vehicle and the quota slot are freed; no fee is charged |
| BR22 | Consecutive bookings of a vehicle are separated by a turnaround buffer (D ADR 0010) | Per organization rule, default 10 minutes; with a booking ending at 10:00, the next may start at 10:10, not 10:09 |
| BR23 | The hubs can always hold the whole fleet, with a margin (D ADR 0011) | Per organization, using each hub's effective capacity (the client's rule, which never exceeds the operator's physical capacity). Blocking: the sum of effective capacities is at least the number of vehicles allocated to the organization; a capacity change that breaks it is refused. Warning only: A × sum of effective capacities ≥ number of vehicles, with A = 0.75 by default (about 25 percent free places) |
| BR24 | A user who cannot return at a full hub gets time to reach another (D ADR 0011) | 15 extra minutes without overtime and the nearest hub with free capacity is shown |
| BR25 | A trip much later than planned becomes overdue (D ADR 0012) | Overdue when the delay reaches (F − 1) × the booked duration, with F per organization rule, default 2 (a 30-minute booking is overdue 30 minutes after its end). From then on the overtime charge stops growing (the cap), the operator is alerted and a recovery ticket is created for the operator to assign to a technician. The vehicle is never shut down remotely |
| BR26 | Bookings have a horizon and can be extended (D ADR 0010) | A booking may start at most 30 days ahead. A trip in progress may be extended if no conflicting booking or quota limit prevents it and the total stays within BR3 |

## Service level objectives (8)

| ID | Objective | Target | Load profile |
| --- | --- | --- | --- |
| SLO1 | Booking is fast | p95 latency of POST /api/v1/bookings below 500 ms and error rate below 1 percent | 50 concurrent virtual users for 5 minutes, mixed organizations |
| SLO2 | Search is fast | p95 latency of GET /api/v1/availability (hub, type, start, duration) below 300 ms | 50 concurrent users, 60 vehicles, 10 000 bookings |
| SLO3 | Telemetry is processed promptly | p95 lag from observed_at to the latest-state update below 5 s | 100 simulated vehicles, 10 messages per second sustained for 5 minutes |
| SLO4 | No double booking and no quota overrun under concurrency | 0 overlapping bookings and 0 quota overruns | 200 concurrent attempts on the last slot of one vehicle and of one department |
| SLO5 | The dashboard loads quickly | p95 of the user dashboard and KPI endpoints below 800 ms | 25 concurrent users |
| SLO6 | The API stays up during the load window | 99 percent of /actuator/health probes succeed during a 30-minute run (a test window, not production uptime) | Continuous probe |
| SLO7 | Charges are never duplicated | 0 duplicate ledger entries after 100 forced retries and timeouts | Gateway fake that fails and times out |
| SLO8 | A user can book quickly | At most 3 screens from opening the app to a confirmed booking (persona goal of under a minute) | Scripted journey |

## Approved policy parameters

| Parameter (rule) | Approved default | Scope / boundary |
| --- | --- | --- |
| Booking horizon (BR26) | 30 days | Organisation; maximum advance start |
| Deposit (BR12) | €10 | Organisation; simulated, hold at start |
| Full hub allowance (BR24) | 15 min | Approved extra time; nearest hub with space |
| Hub margin (BR23) | A = 0.75 | Organisation; warning only, hard limit separate |
| Maximum duration (BR3) | 120 min | Organisation; equal accepted, +1 min refused |
| Minimum battery (BR4) | 20% | Organisation; 19% refused, 20% meets threshold |
| No-show (BR21) | 15 min | Organisation; at 15 min release, no charge |
| Overdue factor (BR25) | F = 2 | Organisation; delay ≥ (F−1) × duration |
| Overtime grace (BR13) | 10 min | Organisation; no charge at end + grace |
| Overtime rate (BR13) | €2 / started 15 min | Organisation; cap at overdue |
| SLA (BR16) | P1 4h; P2 24h; P3 72h | Contract term; deadline = created + SLA |
| Staleness (BR5) | 5 publish intervals | Technical; older than limit = unknown |
| Turnaround (BR22) | 10 min | Organisation; next start at end + buffer; quota excludes buffer |
