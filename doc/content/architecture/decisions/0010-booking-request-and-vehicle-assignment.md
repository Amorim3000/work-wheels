# 0010. Booking request and vehicle assignment

**Status:** Accepted · 2026-11-24, free cancellation 2026-11-25 (product-owner review of the [product specification](../../requirements/product-specification.md), PR #38). It **refines** [ADR 0003](0003-booking-consistency.md), whose consistency mechanism is unchanged.

**Clarified by** [I4 product decisions](../../requirements/product-decisions-i4.md) (WW-107, 2026-12-01): D-02 (an unknown or stale battery counts as insufficient at the start of use: swap, otherwise the trip does not start) and D-09 (a booking change is applied atomically or not at all).

**Context.** US09 and US10 let the end user browse a list of vehicles and pick one. The guidelines (§4.1) ask for search by hub and type, booking for a period and immediate use. A service pool is more useful when the system manages the pool: a late return or a low battery should not ruin a booking that another equivalent vehicle could serve. Several timing rules (maximum duration, no-show, buffer, horizon) were open.

**Decision.**
- The user asks for a **hub, a vehicle type, a start ("now" or a date and time) and a duration**, plus an optional destination hub. The system checks the rules and **assigns the vehicle**; the user does not pick one (BR3, BR20).
- Until the trip starts the system may **swap** the assigned vehicle for an equivalent one at the same hub, for example when the previous user is late or the battery is below the minimum. Assignment prefers the most slack after the previous booking and the highest battery.
- **Maximum duration** default 2 hours. A booking may start at most **30 days** ahead. A trip in progress may be **extended** when no conflicting booking or quota limit prevents it and the total stays within the maximum (BR3, BR26).
- Consecutive bookings of a vehicle are separated by a **turnaround buffer**, default 10 minutes (BR22): each booking's interval is extended by the buffer, so with a booking ending at 10:00 the next may start at 10:10. The buffer does not count toward quota simultaneity.
- A booking whose trip has not started **15 minutes** after its start is released (**no-show**, BR21). A no-show costs nothing.
- **Cancellation is free** at any time before the start; an in-progress booking cannot be cancelled (BR9).
- Hubs charge parked vehicles, so the **battery is checked at the start of use** (and at booking only for "now"); a vehicle below the minimum, default 20 percent, is swapped (BR4). Forecasting battery over future bookings is an extension, not MVP.
- Every value above is a per-organization rule with the stated default.

**Consequences.**
- US09, US10 and US05 need updated acceptance criteria (product specification, section 2.5).
- The exclusion constraint of ADR 0003 includes the turnaround buffer in the booked interval; the quota check of ADR 0003 does not.
- A scheduled job is needed for no-show release.
- Tests: boundary values for each default, swap when the previous trip is late, swap when the battery is low, no-show release at exactly 15 minutes.

**Rejected.**
- User picks a specific vehicle: no room to absorb late returns or low batteries.
- Warning the user about a tight previous booking instead of swapping: it reports the problem without solving it.
- Battery check at booking time for future bookings: a vehicle at 15 percent now is charged by the start.
- A 15-minute default maximum duration: a booking covers the whole use, including the time at the destination (scenario S1 books 2 hours).
