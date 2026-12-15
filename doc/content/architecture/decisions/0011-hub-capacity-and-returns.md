# 0011. Hub capacity and returns

**Status:** Accepted · 2026-11-24 (product-owner review of the [product specification](../../requirements/product-specification.md), PR #38).

**Clarified by** [I4 product decisions](../../requirements/product-decisions-i4.md) (WW-107, 2026-12-01): D-05 (a vehicle's optional current hub; capacity counts only the vehicles currently at the hub, none while in use or in transit), D-06 (the full-hub 15 minutes are granted once per trip and added to the overtime grace) and D-07 ("no hub with space" is prevented by BR23 and discarded as a product question). Answer R-3 to the review of PR #80 (2026-12-14): at the actual return the capacity is re-checked atomically under the hub lock, the first return wins and the second is refused with BR24; at a second full hub the nearest hub with space is shown with no new extension; no exceptional capacity (XD-05 rejected).

**Context.** The guidelines (§4.1) require that a use ends at a hub and that the client defines how many vehicles each hub holds. The behaviour at a full hub was open (BR10, BR11). Docked bike-share systems such as Citi Bike and BIXI give riders extra time and point them to the nearest station with space when a dock is full.

**Decision.**
- A hub's capacity is a **hard limit** that is never exceeded (BR11).
- The **operator** sets the physical capacity of a hub; the **client** sets its rule of use within that capacity (§4.1).
- Per organization, a hub's **effective capacity** is the client's rule, which never exceeds the operator's physical capacity. The sum of the effective capacities of the organization's hubs must be at least the number of vehicles allocated to it; a capacity change that breaks this is refused. As a **warning only**, A × sum of effective capacities ≥ number of vehicles, with **A = 0.75** by default, which keeps about 25 percent of places free (BR23). The margin absorbs uneven returns (many trips end at the same hub); it does not depend on how much the service is used, because outside working hours every vehicle is parked.
- A user who cannot return at a full hub gets **15 extra minutes without overtime** and is shown the nearest hub with free capacity (BR10, BR24).
- Which module enforces capacity is chosen in I3 (audit F12).

**Consequences.**
- Every vehicle always has a free place somewhere, so the hard limit cannot strand a user.
- Hub capacity validation happens on vehicle allocation, relocation, capacity changes and trip end.
- Tests: return at exactly full capacity, the 15-minute credit, the refused capacity change, the margin warning.

**Rejected.**
- Soft limit (accept and flag): the product owner wants capacity to be reliable for planning.
- Refusing the return without help: it traps the user with a vehicle.
