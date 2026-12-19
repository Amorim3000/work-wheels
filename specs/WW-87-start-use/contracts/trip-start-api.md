> Status: **Draft / Pending independent approval. Approver: none.** Owner: booking (this story). Proposed REST contract; Jira says the routes are "to confirm in the plan". Problem Details per ADR 0016 (RFC 9457, `application/problem+json`, stable `code`); 404 for unknown or other-tenant ids; 422 carries `VALIDATION_FAILED` and BR3's `MAX_DURATION` only (XD-14 needs that one amendment, owner: XD-14 editors). Every code below that the Product Specification §5.2 or Jira WW-87 does not name is **Proposed** (owner in `review-questions.md`).

# REST contract — start a trip

Authentication: BFF session or bearer. Role: `EMPLOYEE`. `SecurityConfiguration` needs entries for all three routes (iam owner: Francisco); `Idempotency-Key` is not in the CORS allowed headers (`Authorization, Content-Type`) and `PATCH` is not an allowed method: the SPA is same-origin, so this matters only for a cross-origin client (request to the iam owner). Tenant scope bound from the caller's single organization; no scope → no rows → 404.

## `POST /api/v1/bookings/{bookingId}/trip`
Start the booking. No body. No `Idempotency-Key`: the booking status is the idempotency (a repeat answers 200).

| Status | `code` | When |
|---|---|---|
| 201 | — | Trip is `IN_PROGRESS` for the first time. Body `TripView` below. |
| 200 | — | The booking already has an `IN_PROGRESS` or `OVERDUE` trip (double tap, retry after a lost response). Same body, no side effect, no Stripe call. |
| 401 | `UNAUTHENTICATED` | no session |
| 403 | `ACCESS_DENIED` | role is not EMPLOYEE, **or the token's account is deactivated** (a deactivated account never passes the role gate: `JdbcMembershipService` joins `account.status = 'ACTIVE'`) |
| 404 | `BOOKING_NOT_FOUND` | unknown id, another organization, **or another person's booking** (AC5; no existence leak). Q-15 asks whether a same-organization, other-owner booking should be 403 instead. |
| 409 | `ACCOUNT_DEACTIVATED` | only in the race between authentication and the account lock (checked under the account `SHARE` lock). The code already exists with status 409 for "target account" on admin routes; here it means "caller account" (double meaning to be recorded in the code registry) |
| 409 | `START_WINDOW_NOT_OPEN` | `now < start_at`; body `opensAt` (Proposed) |
| 409 | `BOOKING_RELEASED` | no-show deadline passed |
| 409 | `BOOKING_CANCELLED` | cancelled |
| 409 | `BOOKING_ALREADY_USED` | the booking's trip is `COMPLETED` or `RECOVERED` (Proposed, QA/PO; same code as WW-31) |
| 409 | `VEHICLE_UNAVAILABLE` | assigned vehicle unusable, no equivalent after the allowed swap restarts (AC2); **no trip row, no ledger row, no Stripe call**. Starting an existing booking is not a request for a range, so `OVERLAP` never applies here |
| 409 | `PAYMENT_REFUSED` | Stripe refused (AC8a); booking kept; body `{bookingId, canRetryUntil}`; a new tap makes a new attempt |
| 409 | `PAYMENT_PENDING` | outcome unknown, another request holds the lease, or the Stripe bulkhead is full (AC8b); body `{bookingId, retryAfterSeconds}`; repeat the same request (Proposed) |
| 409 | `START_ATTEMPTS_EXHAUSTED` | the booking already had the maximum of three refused payment attempts (Q-21) |
| 429 | `TOO_MANY_REQUESTS` | more than the configurable 10 start requests per subject in 60 seconds; one in-memory limiter is shared by both start routes in the single-instance MVP; includes `Retry-After` |
| 503 | `BOOKING_BUSY` | lock wait timeout or deadlock (SQLSTATE 55P03 / 40P01); `Retry-After: 1`. New code and new mapping: nothing handles `lock_timeout` today |
| 503 | `PAYMENT_NOT_CONFIGURED` | no valid test-mode key or Stripe client disabled (fail closed). Also used when Stripe is unreachable and no attempt could be recorded (nothing started). |

`409` is used for `PAYMENT_REFUSED` and `PAYMENT_PENDING` because XD-14 reserves 4xx for the listed set; `402` would be semantically closer (Q-20, QA oracle).

`TripView` (base; WW-88 adds `returnBy`, `actualEnd`, `endHubId` and the AC6 warnings): `{ id, bookingId, status, vehicleIdentifier, vehicleSwapped: boolean, startHubId, actualStart, plannedEnd, warnings: [] }`. `vehicleSwapped` is true when the start replaced the booked vehicle (BR20); the previous vehicle is not named.

## `GET /api/v1/trips/{id}`
Owned by this story (route, `EMPLOYEE` gate entry, 404 policy, base `TripView`); WW-88 extends the body.

| Status | `code` | When |
|---|---|---|
| 200 | — | the caller's own trip with status `IN_PROGRESS`, `OVERDUE`, `COMPLETED` or `RECOVERED` (the product-trip predicate of [trip-lifecycle.md](trip-lifecycle.md)) |
| 401, 403 | as above | |
| 404 | `TRIP_NOT_FOUND` | unknown id, another owner, another organization, a `STARTING` attempt, a `START_FAILED` attempt: all identical |

## `POST /api/v1/trips`  (immediate use, AC3, BR8)
Headers: `Idempotency-Key` **required**, format `[A-Za-z0-9_-]{1,64}` (a UUID fits); missing or malformed → 422 `VALIDATION_FAILED` field `Idempotency-Key`.
Body: `{ "hubId": uuid, "type": "ELECTRIC_BIKE|CARGO_BIKE", "durationMinutes": int }`.

| Status | `code` | When |
|---|---|---|
| 201 / 200 | — | created and started / same key and same body repeated: the same booking and attempt result, no new Stripe call |
| 404 | `HUB_NOT_FOUND` | unknown or other organization |
| 409 | `QUOTA_EXCEEDED` | from the booking part (WW-30 contract); nothing persisted |
| 409 | `OVERLAP` | no vehicle is ranked and at least one candidate failed only on `TIME_CONFLICT` (buffer included): BR1 text |
| 409 | `VEHICLE_UNAVAILABLE` | no vehicle is ranked and no candidate failed only on `TIME_CONFLICT` |
| 409 | `IDEMPOTENCY_KEY_REUSED` | same key with another body or on another route (the fingerprint is SHA-256 of route + canonical body) |
| 409 | `PAYMENT_REFUSED`, `PAYMENT_PENDING`, `START_ATTEMPTS_EXHAUSTED` | as above; body includes `bookingId` (the booking exists). After a refusal also `canRetryUntil` (the no-show deadline); after `PAYMENT_PENDING` also `retryAfterSeconds`. Retry either on the booking route or, for an immediate use, by repeating `POST /trips` with the same `Idempotency-Key` (same booking, new attempt, no second deposit; answered `200` as a replayed key) |
| 422 | `VALIDATION_FAILED` | any syntax or `Idempotency-Key` failure, listing all fields |
| 422 | `MAX_DURATION` | duration above the organization maximum; only when every syntax check passed; `fields[{field:"durationMinutes"}]` (BR3) |
| 401, 403, 409 `ACCOUNT_DEACTIVATED`, 429, 503 | as above | |

The refusal classification (`QUOTA_EXCEEDED`, then `OVERLAP`, then `VEHICLE_UNAVAILABLE`) is the one pure function `booking.domain.RefusalClassifier` of branch `WW-30-booking` (`specs/WW-30-booking/contracts/rest-bookings.md`), shared by create, change and this route. The key is stored in the booking's `client_request_id` with its `request_fingerprint`, one namespace per `(organization, subject)`; the key lookup runs after authentication and syntax checks. Logs carry only a hash of the key. `POST /api/v1/trips` is the "book and start" shortcut; `POST /bookings` with a start of "now" creates a booking that must still be started with the booking route.

## Behaviour notes
- Order of refusals is the order of the Tx1 checks in `plan.md` §2; the first failure wins.
- The response never exposes Stripe ids, keys or provider messages.
- Changes to booking routes (`/bookings`, cancel) belong to WW-30/WW-31; `/trips/{id}/end` and the extra `TripView` fields to WW-88.
- OpenAPI text must list every code above (`OpenApiConfiguration`; Product Specification §5.2: statuses are documented in the generated OpenAPI), and an OpenAPI test compares them.

## Contract tests (planned)
Status/code matrix above; double tap returns 200 after 201; two-organization 404 (also `GET /trips/{id}` for `STARTING`); another employee's booking 404; deactivated token → 403 `ACCESS_DENIED`; missing or malformed `Idempotency-Key`; key reuse across routes → 409; 429 after the limit; problem body has `code` and no provider data.
