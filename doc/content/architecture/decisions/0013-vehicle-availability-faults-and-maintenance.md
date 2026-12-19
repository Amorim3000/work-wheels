# 0013. Vehicle availability, faults and maintenance

**Status:** Accepted · 2026-11-24, fault severity, telemetry checks and KPI formulas 2026-11-25 (product-owner review of the [product specification](../../requirements/product-specification.md)). It **confirms** [ADR 0005](0005-telemetry-history-store.md) for the latest-state table.

**Clarified by** [I4 product decisions](../../requirements/product-decisions-i4.md) (WW-107, 2026-12-01): D-04 (a blocking fault during an active trip does not end the trip; the user returns the vehicle at a hub, with no charge for the fault, and it then goes to maintenance with its future bookings reassigned where possible). Answer R-4 to the review of PR #80 (2026-12-14): a vehicle that cannot safely reach a hub is left stopped in a safe place and recovered by the operator (ticket, technician); future bookings are reassigned as soon as the fault is known (XD-11); no overtime accrues once the fault is reported and the vehicle has been stationary for at least 1 minute; the deposit is released when the operator closes the trip.

**Context.** The guidelines (§4.1) list the lifecycle available, reserved, in use, maintenance, retired, with activation and deactivation, tickets with an SLA deadline assigned to technicians, and business KPIs. How "reserved" and "deactivated" map to states, how much a user's fault report blocks, and the KPI formulas were open.

**Decision.**
- **Reserved** is entered when a booking window opens, not when a future booking is created.
- **"Active" is a flag**, separate from the state. A new vehicle is created **inactive** until the operator activates it; an inactive vehicle is never offered; deactivating does not move it to `Maintenance`. Future bookings of a deactivated vehicle are **reassigned** to an equivalent vehicle (ADR 0010); the user is notified only when none exists.
- **Fault severity.** A user report or a fault code of a **blocking** category (brakes, battery, motor, anything safety-related) makes the vehicle unavailable at once. A **non-blocking** category (cosmetic) opens a ticket without blocking. Future bookings of a blocked vehicle are reassigned to equivalent vehicles (ADR 0010). One ticket per vehicle and unresolved fault; repeated reports add to it (BR6).
- **Telemetry checks** (an extra beyond fault codes, kept simple because there is no real vehicle): a vehicle silent for longer than the staleness limit is shown as offline; a battery that drops abnormally fast and movement without an active trip each alert the operator, who decides whether to open a ticket.
- A parked vehicle below the minimum battery is **not offered** but stays `Available` while the hub charges it; low battery alone is not a `Maintenance` state.
- **SLA hours** by priority, default **P1 (safety) 4 h, P2 24 h, P3 72 h**, a client contract term (BR16).
- **Latest state** stays in its own PostgreSQL table, separate from the history, as ADR 0005 decided. It holds the last reading, the last-seen time used to ignore old messages (BR7), active faults and the derived blocking state.
- **Business KPIs**, computed over vehicles while active and per period:
  - utilization = time in use (trips) ÷ time active;
  - availability = time available ÷ time active, where **time available is active time not in `MAINTENANCE`** (`AVAILABLE`, `RESERVED` and `IN_USE` count), shown next to the client's contract target (amended 2026-12-19, PO decision WW-90 Q-01 and Q-03: the literal reading, only `AVAILABLE`, would fall as utilization rises; the target is per organization, 90 % by default);
  - uses per vehicle per day = trips started ÷ active vehicle-days;
  - mean time to repair = average time from ticket opened to resolved, for fault tickets.
  Inactive time is excluded, so deactivation does not distort them. A source that cannot be read is shown as unavailable, never as 0.

**Consequences.**
- US05 AC1 changes (new vehicle inactive); US12 needs fault categories with a blocking flag.
- Time-to-repair and SLA figures only count real faults.
- Reading the latest state is one row per vehicle on the booking path; updating it at about 10 messages per second is negligible for PostgreSQL.

**Implementation status (2026-11-26, WW-25).** The `active` flag exists (new vehicles `active=false`, state independent, edits change neither); the activation and deactivation operation and "an inactive vehicle is never offered" are **pending** their own story (WW-91, PO decision 2026-11-27). Telemetry fault codes are classified by a table **approved by the Product Owner on 2026-11-27** ([telemetry contract](../telemetry-contract.md)): blocking and unknown codes make the vehicle unavailable, cosmetic ones do not. Tickets, reassignment and the SLA are not implemented.

**Rejected.**
- Deactivation as `Maintenance` with a reason: mixes planned downtime with faults and distorts time to repair.
- Every user report blocks the vehicle: easy to abuse and lowers availability for cosmetic issues.
- Reading the latest state from the time-series history instead of a table: slower on the booking path, more complex with compressed history, and the history does not hold the derived state or last-seen time.
- Flagging, instead of reassigning, bookings of a deactivated vehicle: the system can solve it without the user.

**Implementation status (2026-12-12, WW-91, in review).** Activation, deactivation, retirement and removal confirmation exist, and every change of state or flag is kept in an append-only history that the KPI work can read. Moving or notifying bookings and "an inactive vehicle is never offered" are pending (WW-29, WW-30).
