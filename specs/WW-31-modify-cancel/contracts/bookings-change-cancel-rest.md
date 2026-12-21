> Status: **Proposed. Draft / Pending independent approval.** Approver: none. Owner story: WW-31. Implemented on 2026-12-18; implementation is not approval. Shared types (booking body, refusal table, `RefusalClassifier`, code registry) are WW-30's (Q12).

# REST contract: change and cancel a booking

Base `/api/v1`, Problem Details RFC 9457 with `code` (ADR 0016). Role `EMPLOYEE`. Browser sessions need the CSRF token. `PATCH` is not in the CORS allowed methods (`GET, POST, PUT, OPTIONS`); the SPA is same-origin, so this only matters for a cross-origin client (request to the iam owner, Q21).

## Routes

| Route | Body | Success |
|---|---|---|
| `PATCH /bookings/{id}` | `{ "start"?: "2026-12-20T15:00:00Z", "durationMinutes"?: 90, "version"?: 3 }` at least one of `start`/`durationMinutes`. `start` is an ISO-8601 instant with offset, never `"now"` | `200` booking body |
| `POST /bookings/{id}/cancel` | none | `200` booking body with `status: CANCELLED` |

Booking body (WW-30's; fields WW-31 relies on): `id`, `vehicle: {id, identifier}`, `hubId`, `start`, `end`, `status`, `version`, `warnings[]`, and for cancelled ones `cancelledAt` (= `status_changed_at` of the `CANCELLED` row; there is no `cancelled_at` column) and `cancelReason`. Change adds the warning string `"VEHICLE_CHANGED"` to `warnings` when the vehicle changed (WW-30's `warnings` is a list of strings).

Idempotency: no `Idempotency-Key` on either route; the status is the idempotency. `PATCH` carries absolute values, so a replay is a no-op (200, nothing written, `version` unchanged) when no `version` is sent. A cancel replay returns the same 200 body (original `cancelledAt`). Cancel takes no account SHARE lock, but requires the request role gate (Q15(a)). Return 200 after cancellation and any applicable durable DEPOSIT_RELEASE intent commit, even if Stripe is unavailable; billing retries asynchronously and idempotently (Q19).

## Check order (first failure is the one reported; one code per response)

| Step | Check | Status, code |
|---|---|---|
| 1 | unauthenticated | 401 |
| 2 | role not `EMPLOYEE`; also a plain deactivated token (it has no active membership, so the role gate refuses it) | 403 `ACCESS_DENIED` |
| 3 | syntax (PATCH): neither field, bad instant, duration < 1, `start` not strictly in the future, start beyond now + 30 days (all field errors together) | 422 `VALIDATION_FAILED` + `fields` |
| 4 | PATCH only: account not `ACTIVE` when the account lock is taken (race between authentication and the lock) | 409 `ACCOUNT_DEACTIVATED` (existing code, 409 in `DepartmentsExceptionHandler`; here it means the caller's account) |
| 5 | booking not found, not owned, other organization | 404 `BOOKING_NOT_FOUND` (identical body for all three, `instance` aside) |
| 6 | state under lock (PATCH and cancel): `STARTED`; read `TripReads.productTripStatusOfBooking(bookingId)` (WW-87): `IN_PROGRESS`/`OVERDUE` | 409 `BOOKING_IN_PROGRESS` + `tripId`; detail "The trip has started. End the trip instead." Before WW-87 merges, `STARTED` is unreachable; the answer is `BOOKING_IN_PROGRESS` without `tripId` and WW-87's PR wires the read |
| 6 | `STARTED`, trip `COMPLETED`/`RECOVERED` (the booking stays `STARTED` after the trip) | 409 `BOOKING_ALREADY_USED` (Proposed, owner Afonso) |
| 6 | `RELEASED` | 409 `BOOKING_RELEASED` |
| 6 | PATCH only: `CANCELLED` | 409 `BOOKING_CANCELLED` |
| 6 | PATCH only: `CONFIRMED` and `now >= start_at` | 409 `BOOKING_WINDOW_OPEN` |
| 7 | PATCH: `version` given and stale | 409 `BOOKING_VERSION_CONFLICT` |
| 8 | PATCH: resulting duration > current maximum, only when every syntax check of step 3 passed | 422 `MAX_DURATION` + `fields[{field:"durationMinutes"}]` (code official, BR3; XD-14 needs one amendment, Q16) |
| 9 | PATCH: department quota (skip if new usage interval is wholly within old, Q6) | 409 `QUOTA_EXCEEDED` |
| 10 | PATCH: no vehicle ranked. WW-30's `RefusalClassifier` decides: `OVERLAP` when at least one candidate's only failing rule is `TIME_CONFLICT` (buffer included, official BR1), else `VEHICLE_UNAVAILABLE` | 409 `OVERLAP` or 409 `VEHICLE_UNAVAILABLE` |
| 11 | PATCH: SQLSTATE 23P01 after the classifier accepted (bug indicator; metric `workwheels.booking.exclusion_violations` +1) | 409 `OVERLAP` |
| 12 | PATCH or cancel: lock wait ends in SQLSTATE 55P03 or 40P01 (new code, `SET LOCAL lock_timeout`) | 503 `BOOKING_BUSY` + `Retry-After: 1` |

Cancel of a `CANCELLED` booking never reaches step 6: it is a 200. The `404` before any state means a stranger learns nothing about an id.

## Status summary per route

| | 200 | 401 | 403 | 404 | 409 | 422 |
|---|---|---|---|---|---|---|
| PATCH | changed or no-op | yes | `ACCESS_DENIED` | `BOOKING_NOT_FOUND` | see table, incl. `ACCOUNT_DEACTIVATED`, `OVERLAP` | `VALIDATION_FAILED`, `MAX_DURATION` |
| cancel | cancelled or replay | yes | same | same | `BOOKING_IN_PROGRESS`, `BOOKING_ALREADY_USED`, `BOOKING_RELEASED` | none |

503 `BOOKING_BUSY` applies to both.

## Examples

Refusal of a change (original unchanged):
```json
{ "type": "about:blank", "title": "Quota exceeded", "status": 409,
  "detail": "The department has no free slot for the new interval.",
  "instance": "/api/v1/bookings/6f1c…", "code": "QUOTA_EXCEEDED" }
```
Cancel of a started booking:
```json
{ "status": 409, "code": "BOOKING_IN_PROGRESS", "tripId": "b2a0…",
  "detail": "The trip has started. End the trip instead." }
```

## Tenant behaviour

Scope bound before the transaction (XD-16); RLS on `booking`; the lookup includes `subject`. Another employee's id and another organization's id give the same 404 as an unknown id (XD-14, ADR 0016; Q7 approved: 404 for non-owner, 403 for role only).

## Contract tests

`ChangeAndCancelBookingIT` covers statuses and codes over HTTP, another organization and replays. **Not done:** an OpenAPI schema test (T042). Original plan: OpenAPI test of both routes and the Problem schema; two-organization test; one test per row of the check-order table; replay tests for cancel and PATCH; code-stability test (codes are literals shared with WW-30's registry).
