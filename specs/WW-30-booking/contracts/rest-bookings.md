> Status: PO-approved product input; implemented on WW-30. Independent code review remains pending; approval provenance is recorded in `../ai-log.md`.

# REST contract: bookings

Base: `/api/v1`. Errors are RFC 9457 `application/problem+json` with the extension member `code` (ADR 0016; helper `api/Problems`). Instants are ISO-8601 with an offset or `Z`; responses always use UTC (`Z`). Role: `EMPLOYEE` only (a `SecurityConfiguration` entry is needed; that file belongs to the IAM owner). Browser sessions need the CSRF token; bearer clients do not. CORS today allows `GET, POST, PUT, OPTIONS` and headers `Authorization, Content-Type` (`SecurityConfiguration.java:297-298`): `PATCH` (WW-31) and `Idempotency-Key` are not allowed cross-origin. The SPA is same-origin, so this is a request to the iam owner, not a blocker (RQ-08).

## POST /bookings

Request:
```json
{ "hubId": "uuid", "type": "ELECTRIC_BIKE", "start": "now" | "2026-12-14T14:00:00+01:00",
  "durationMinutes": 120, "destinationHubId": "uuid (optional)" }
```
Header `Idempotency-Key` optional (Proposed, RQ-08), format `[A-Za-z0-9_-]{1,64}` (a UUID fits), else 422 `VALIDATION_FAILED` with field `Idempotency-Key`. Storage: `booking.client_request_id` plus `request_fingerprint` = SHA-256 of route + canonical body, one namespace per `(organization_id, subject)`. A fast read-only lookup runs after syntax and key-format checks (**before** `MAX_DURATION`, `start in past`, and `lockQuota`), and is repeated inside the transaction after `lockQuota` (still **before** `MAX_DURATION` recheck and `"start in the past"`), so retries after `maxDuration` drops or past start times still replay. On `23505`, roll back the aborted transaction and re-read in a fresh read-only transaction (never query in an aborted `25P02` tx). Logs carry only a hash of the key. `POST /trips` (WW-87) shares the namespace; the route is part of the fingerprint, so one key on both routes is `IDEMPOTENCY_KEY_REUSED`.

Success **201** `Location: /api/v1/bookings/{id}`:
```json
{ "id": "uuid", "status": "CONFIRMED", "hubId": "uuid", "destinationHubId": null, "type": "ELECTRIC_BIKE",
  "vehicle": { "id": "uuid", "identifier": "WW-TEST-0001" },
  "start": "2026-12-14T13:00:00Z", "end": "2026-12-14T15:00:00Z", "version": 0, "warnings": [] }
```
For `CANCELLED` rows the body also carries `cancelledAt` (= `status_changed_at`) and `cancelReason` (`USER` or `PERSON_UNAVAILABLE`); for `RELEASED` and `STARTED` rows, `statusChangedAt` is not exposed. `GET /bookings` and `GET /bookings/{id}` return the same body.

Replay of the same `Idempotency-Key` with the same fingerprint: **200**, current booking representation (if cancelled/swapped since creation, reflects current `status` / `vehicle` — clarify with PO/QA if an immutable initial-response snapshot is required instead), header `Idempotent-Replayed: true`. Refusals are never stored, so the same key is decided again once the cause is gone.

### Refusals, in the order they are decided (first failure wins)

| # | Status | `code` | When | Notes |
|---|---|---|---|---|
| 1 | 401 | `UNAUTHENTICATED` | no session | existing |
| 2 | 403 | `ACCESS_DENIED` | role is not `EMPLOYEE`, or no booking department (`bookingDepartmentOf` empty), or the department is unknown (fail-closed). **Also a plain deactivated token**: the role gate joins `account.status = 'ACTIVE'` (`JdbcMembershipService.java:28,38,49`), so it never reaches step 7 | existing |
| 3 | 400 | `MALFORMED_REQUEST` | body is not parseable JSON | existing (fleet/hub/rules convention; the code registry names it per route family, the registry owner decides) |
| 4 | 422 | `VALIDATION_FAILED` + `fields[{field,message}]` | missing or wrong-typed field; unknown `type` (not in `VehicleTypeCatalogue`); `durationMinutes` not a positive integer; `start` without offset, in the past, strictly future but less than five minutes after the request reference instant, or later than `now + 30 days` (exactly +5 minutes and exactly 30 days are accepted); `Idempotency-Key` with a wrong format | invalid fields reported together. `start: "now"` and an explicit instant equal to the single injected-Clock reference instant are immediate and use immediate battery validation. A strictly future start is never converted to immediate. The fixed five-minute minimum is a PO decision dated 2026-12-16, not a configurable parameter. |
| 5 | 422 | `MAX_DURATION` + `fields[{field:"durationMinutes"}]` | `durationMinutes` > organization maximum (120 accepted, 121 refused) | only when every syntax check of step 4 passed (otherwise `VALIDATION_FAILED` listing all fields). PO approved this status and code under RQ-02; PR #123 comment #7744042452 records the decision, and #102 comment #7744043540 consolidates it. XD-14 permits specific validation codes. Same rule where the shared policy is applied. |
| 6 | 404 | `HUB_NOT_FOUND` | `hubId` or `destinationHubId` unknown **or of another organization** | identical body for both cases |
| 7 | 409 | `ACCOUNT_DEACTIVATED` | the account row is not `ACTIVE` when locked: only the race between authentication and the account lock (step 2 already refuses a deactivated token) | existing code, existing status **409** (`DepartmentsExceptionHandler`: `ACCOUNT_DEACTIVATED … -> CONFLICT`); meaning here is "caller's account", on admin routes "target account" (documented in the code registry) |
| 8 | 409 | `QUOTA_EXCEEDED` | peak simultaneity + 1 > effective quota | carries `alternatives.nextFreeStart` |
| 9 | 409 | `OVERLAP` | no vehicle is ranked and at least one candidate's only failing rule is `TIME_CONFLICT` (buffer included). Also SQLSTATE 23P01 raised after the classifier accepted (only through a bug, or a leftover booking of another organization on a re-allocated vehicle, which the constraint also blocks and which is never disclosed: RQ-31): `workwheels.booking.exclusion_violations` +1; when no candidate is left | carries `alternatives`. This is the official BR1 text; PO-approved decision RQ-01 |
| 10 | 409 | `VEHICLE_UNAVAILABLE` | no vehicle is ranked and no candidate fails on time alone (none at the hub, type mismatch, inactive, maintenance, not allocated, relocating, battery below minimum or unknown for "now") | carries `alternatives` |
| 11 | 409 | `IDEMPOTENCY_KEY_REUSED` | same key with another fingerprint (other body or other route) | **Proposed**; 409 on every route (WW-87 too) |
| 12 | 503 | `BOOKING_BUSY` + `Retry-After: 1` | a lock wait exceeded `lock_timeout` (SQLSTATE 55P03, `SET LOCAL lock_timeout`) or a deadlock was detected (40P01) | **New code, new mapping**: Spring's `PessimisticLockingFailureException`/`CannotAcquireLockException` are caught in booking; `VehicleBusyException` (409 `VEHICLE_BUSY`, optimistic version conflict) is unrelated. Counted as a technical error in SLO1 |

The refusals 8-10 come from **one** pure function, `booking.domain.RefusalClassifier`, shared by create, WW-31's change and WW-87's `POST /trips`: first `QUOTA_EXCEEDED`; then, if no vehicle is ranked, `OVERLAP` when at least one candidate's only failing rule is `TIME_CONFLICT`, otherwise `VEHICLE_UNAVAILABLE`. Starting an existing booking (`POST /bookings/{id}/trip`) is not a request for a range: no usable vehicle there is `VEHICLE_UNAVAILABLE`. Xray WW-111, WW-112 and WW-114 expect `VEHICLE_UNAVAILABLE` for time-blocked cases: this contract follows BR1 and asks QA for the correction (RQ-28).

Every refusal from step 7 on rolls back completely: no booking row, no vehicle change, no history entry ("nothing changes", AC3).

Refusal body, extra members. `alternatives` has the shape and semantics owned by WW-29 (`branch WW-29-availability-search, specs/WW-29-availability-search/contracts/availability-query.md`): `nextFreeStart {start, end, vehicleCount}` and `otherHubs [{hubId, name, distanceMeters, vehicleCount}]`; next-free candidates are checked against both quota release times and vehicle `blocked_until` release times, so the returned interval is reservable under the current state. Every proposed start also satisfies the fixed five-minute future lead and 30-day horizon. The same object is put in the 409 bodies here (RQ-14):
```json
{ "type": "about:blank", "title": "No vehicle available", "status": 409, "code": "VEHICLE_UNAVAILABLE",
  "detail": "...", "instance": "/api/v1/bookings",
  "alternatives": { "nextFreeStart": { "start": "2026-12-14T15:10:00Z", "end": "2026-12-14T16:10:00Z", "vehicleCount": 1 },
                    "otherHubs": [ { "hubId": "uuid", "name": "Main Building", "distanceMeters": 850, "vehicleCount": 1 } ] } }
```
`otherHubs` is empty for `QUOTA_EXCEEDED` (a quota is independent of the hub). Empty or absent members mean "none found". Alternatives are advice, never a reservation, and are computed after the rollback in a read-only transaction, without a time limit of their own (plan.md §4). A per-subject rate limit on refused requests (they trigger a search) is open: RQ-30.

## GET /bookings?mine=true&status=&limit=&offset=

Caller's own bookings, newest start first (`start_at DESC, id`). `mine` defaults to `true` and `false` is a 422 in I4. `limit` default 50, max 200; `offset` an integer from 0 to 10 000; `status` one of `CONFIRMED`, `STARTED`, `CANCELLED`, `RELEASED`; anything else is 422 `VALIDATION_FAILED`. All SQL uses bound parameters. (The pagination style is checked against the existing list endpoints in the plan.) Response: `{ "items": [ <booking as above plus "status"> ], "total": n }`. Never returns another user's or another organization's rows. `warnings[]` may carry `VEHICLE_WITHDRAWN` derived at read time (XD-11, pending PO, RQ-05).

## GET /bookings/{id}

Owner only. Another user's booking, another organization's booking and an unknown id all answer **404 `BOOKING_NOT_FOUND`** with identical bodies (`instance` differs, as in ADR 0016's addendum).

## Not in this contract
`PATCH /bookings/{id}` and `POST /bookings/{id}/cancel` (WW-31); `POST /bookings/{id}/trip` and `POST /trips` (WW-87); `GET /availability` (WW-29).

## Status table per endpoint
| Endpoint | 200/201 | 400 | 401 | 403 | 404 | 409 | 422 | 503 |
|---|---|---|---|---|---|---|---|---|
| POST /bookings | 201 (200 replay) | yes | yes | yes | `HUB_NOT_FOUND` | yes (incl. `ACCOUNT_DEACTIVATED`, `IDEMPOTENCY_KEY_REUSED`) | yes | yes |
| GET /bookings | 200 | no | yes | yes | no | no | `mine=false`, bad `limit`, `offset` or `status` | no |
| GET /bookings/{id} | 200 | no | yes | yes | yes | no | no | no |
