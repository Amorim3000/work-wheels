# Proposed: the two reads WW-24 needs from booking

Status: **proposal by the WW-24 developer (2026-12-12), not agreed.** Owner of the implementation: WW-30 (and WW-87/WW-88), Afonso Amorim.

`reporting` declares what it needs as two ports of its own domain (`reporting/domain`). Booking publishes reads in `booking.api`; a small adapter in `reporting/adapter/booking` then implements the ports. Until that adapter exists, no bean implements them and both sections answer `available: false`. There is no production fake and no default zero.

| Port | Question | Rules the implementation owns |
| --- | --- | --- |
| `QuotaUsageSource.usageAt(organizationId, asOf)` → `Map<departmentId, count>` | How many bookings of each department consume quota at this instant? | **The same BR2 predicate that enforces the quota** (spec FR-002, FR-003; early return, late, Overdue and extensions as decided in XD-22/PO-24-1). Department = the one stored on the booking (BR19). A department with none may be absent from the map. |
| `CompletedTripSource.completedBetween(organizationId, from, to)` → `List<CompletedTrip(departmentId, actualStart, actualEnd)>` | Which of the organization's trips completed around this period? | Completed only (no in-progress, unclosed Overdue, Recovered or cancelled). `actualStart < to` **and** `actualEnd >= from`: a trip ending exactly at `from` counts in that period. Department = the booking's stored one. |

Both reads:

- take the organization as an argument and return only its rows, **including when the database scope is cross-organization** (a Client Manager who also holds an operator role);
- run inside the caller's read-only REPEATABLE READ transaction, take no lock and never call `lockQuota`;
- throw when they cannot answer. Returning an empty result means "nothing", and the page shows 0.
