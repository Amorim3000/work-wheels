> Status: Draft — review consolidated 2026-12-07; not approved.

# Research: WW-33 — Relocate vehicles between hubs

Engineering research. Product decisions and their history are in [review-questions.md](review-questions.md). Cross-cutting items follow the register: XD-01 (BR23 not affected by relocation), XD-03 (current effective capacity), XD-13 (`currentHub` and relocation steps), XD-14 (HTTP codes), XD-16 (RLS), XD-17 (lock order), XD-20 (migration naming).

## R1. Where the route lives — Engineering recommendation (Q8)

- **Decision:** side table `relocation_route (ticket_id PK/FK, organization_id, origin_hub_id, destination_hub_id)` in the maintenance module. Status, actor, times and history stay on the WW-116 ticket and the WW-35 history.
- **Rationale:** keeps WW-116's `maintenance_ticket` unchanged (open PR #84); no duplicated status or completion fields.
- **Rejected:** route columns on `maintenance_ticket` (edits WW-116's table); route in `description` (untyped); own `completed_at`/`completed_by` columns (duplicates WW-35 history).

## R2. Steps and transactions — Engineering recommendation (XD-13, XD-17)

- **Decision:** three local transactions (create, start, complete), each atomic. Start and complete run inside the WW-35 transition transaction and call `VehicleHubs.startRelocation` / `completeRelocation` (WW-105's `fleet.api` interface), which join it. Lock order ticket → vehicle → hub.
- **Rejected:** one long transaction from start to completion (spans physical driving time); optimistic retry only (does not protect hub occupancy against concurrent returns); DB trigger for occupancy (puts BR11 outside WW-105); saga or messaging (no need in a modular monolith).

## R3. Idempotency — Engineering recommendation

- **Decision:** ticket status under the ticket row lock. Start on IN_PROGRESS and complete on RESOLVED return the current state with no effect and no history entry.
- **Rejected:** "vehicle already at destination → success" (another relocation could have moved it); client idempotency header (the ticket already identifies the operation).

## R4. Bookings at start — Reviewer decision Q2=A; Developer contract with WW-30

- Start reads "has this vehicle a confirmed booking that has not ended?" through a `booking.api` query (WW-30) after taking the vehicle lock. Booking creation also locks the vehicle (ADR 0003), so the two serialize. Until WW-30 exists, no bookings exist and the query is answered by a stub in tests only.
- Not chosen: reassigning or cancelling bookings (not in this story; XD-11 reassignment belongs to WW-30 and is used by WW-91, WW-28, WW-32).

## R5. Active trip — Official requirement (AC4)

- `IN_USE` is fleet's projection of an active trip (WW-87 owns the transition). Checked at creation (read) and at start (under the vehicle lock). After start the vehicle has no hub, so WW-87 must refuse a trip start for a vehicle not at the booking's hub (Developer contract with WW-87). Tests set `IN_USE` through the fleet test repository until WW-87 exists.

## R6. Reason codes — Engineering recommendation (XD-14)

| Code | HTTP | When |
| --- | --- | --- |
| `VALIDATION_FAILED` | 422 | missing fields, origin = destination |
| `VEHICLE_NOT_FOUND`, `HUB_NOT_FOUND`, `TICKET_NOT_FOUND` | 404 | unknown or not visible to the caller |
| `HUB_NOT_IN_VEHICLE_ORGANIZATION` | 409 | a hub is not of the vehicle's current organization |
| `ORIGIN_MISMATCH` | 409 | vehicle's current hub ≠ origin (or none) |
| `VEHICLE_IN_TRIP` | 409 | vehicle `IN_USE` |
| `VEHICLE_NOT_RELOCATABLE` | 409 | `RESERVED`, `MAINTENANCE`, `RETIRED` (Q5) |
| `VEHICLE_HAS_BOOKINGS` | 409 | unfinished booking at start (Q2) |
| `RELOCATION_ALREADY_OPEN` | 409 | different route already unresolved (Q6) |
| `HUB_FULL` | 409 | destination full at completion (WW-105 code, BR11) |

Transition errors (wrong status, not the assignee) use WW-35's codes. `HUB_CAPACITY_BELOW_FLEET` (BR23) and `HUB_MARGIN_LOW` never occur in relocation (XD-01).

## R7. Sources checked

Jira WW-33, WW-48, WW-35 (read 2026-12-07); PR #84 head `de0866e` (`TicketExceptionHandler`, `TicketService`, V9); PR #80 branch `origin/WW-107-open-product-decisions-for-i-4` (`product-decisions-i4.md` D-05, D-07, D-14); Product Specification §2.6 UC8, §3.2.2, §3.3.3, Appendix B; ADR 0003, 0010, 0011, 0013, 0016, 0017; cross-cutting register 2026-12-07; WW-33 review report 2026-12-07.
