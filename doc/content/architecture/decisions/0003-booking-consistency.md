# 0003. Booking consistency

**Status:** Accepted · 2026-11-16

**Refined by** [ADR 0010](0010-booking-request-and-vehicle-assignment.md) (booking request, vehicle assignment and turnaround buffer), 2026-11-24.

**Context.** The core guarantees are no overlapping bookings and no department quota overrun, including under concurrent requests. Relocation must not interleave with a booking on the same vehicle.

**Decision.**
- An exclusion constraint on `(vehicle_id, time range)` in PostgreSQL (`tstzrange` with `btree_gist`) rejects overlaps; the application also checks first, to return a readable error.
- Booking runs in one transaction that locks the department row (`SELECT ... FOR UPDATE`) before counting the quota. This works for any quota definition, so the rule itself stays configurable.
- Booking and relocation both lock the vehicle row.
- Every refusal returns a reason code: `QUOTA_EXCEEDED`, `OVERLAP`, `MAX_DURATION`, `VEHICLE_UNAVAILABLE`.

**Consequences.**
- Correctness comes from the database, with no distributed locks.
- Bookings of one department are serialized; acceptable, and the k6 load test on the booking flow checks it.
- Requires PostgreSQL features, so integration tests must use the production image (Testcontainers).
