> Status: independent test design, 2026-12-11. Not executed. Written from the requirements only; no implementation exists.

# WW-24 — Concurrency and tenant-isolation test design

Complements [WW-24-department-usage.feature](WW-24-department-usage.feature). WW-24 is read-only (FR-013) and stores nothing (data-model.md), so its concurrency risk is not lost updates but **blocking writers** and **mixed snapshots**. Integration tests on real PostgreSQL 18 (Testcontainers); the backend connects as `workwheels_app` (checked at test start: `rolbypassrls = false`, not superuser), never as the Flyway owner.

## Technique

- **Forced interleaving.** A probe JDBC connection opens a write transaction (booking insert, cancellation, quota change, department transfer) and stops before commit; the test then calls `GET /api/v1/department-usage` and checks both what it returns and whether it waited (`pg_stat_activity.wait_event_type` of the backend serving the request must never be `Lock`). Then the probe commits and the request is repeated.
- **Free race.** 100 repetitions: one thread commits writes in a loop while 5 threads read the endpoint; each response is checked against the invariants below.
- **Oracle** computed by hand from the fixture state before and after each write (the two possible correct answers), never from the implementation.

## Invariants checked on every response

- U1: every department of the caller's organization appears exactly once in each available section; no other department appears.
- U2: `usage` is one of the two hand-counted values (before or after the concurrent write), never a third value.
- U3: within one response, `usage`, `effectiveQuota`, `configuredQuota`, `percentage` and `state` are consistent with each other (percentage = usage ÷ effective × 100 to one decimal; state from the FR-005 table).
- U4: a section is either `available: true` with numbers or `available: false` without numbers; never 0 for a failed source.
- U5: no row of any table changes because of a request (row snapshot and `pg_stat_user_tables` insert/update/delete counters unchanged except for the probe's own writes).

## Concurrency cases

| # | Race | Expected | Needs |
| --- | --- | --- | --- |
| Q1 | **Booking holds the department row** (`SELECT … FOR UPDATE`, ADR 0003) while the view is requested | The view answers without waiting (read-only, no locks; test-strategy.md:125). Bounded check: the response arrives while the lock is still held; the serving backend never shows `wait_event_type = 'Lock'` | WW-30 |
| Q2 | **Uncommitted booking** in the department's current interval | The view shows the usage without it (no dirty read); after commit, a new request shows +1 | WW-30 |
| Q3 | **Cancellation committing during the request** (WW-31) | The response shows the usage either before or after the cancellation (U2), and U3 holds. The REPEATABLE READ snapshot the spec relies on is "checked by code review, not a timing test" (test-strategy.md:126); this case adds a deterministic version: a latch in the reporting service between reading quota and reading usage, with the commit forced in between | WW-31 |
| Q4 | **Quota change committing during the request** (WW-23: 3 → 2 while usage is 3) | Either (3, 3, 100.0, FULL) or (3, 2, 150.0, OVER); never quota from one snapshot and percentage or state from the other (U3) | WW-23 |
| Q5 | **Department transfer committing during the request** (WW-22) | Attribution unchanged for existing bookings (BR19) whatever the order; only new bookings move | WW-22 |
| Q6 | **Allocation change during the request** (XD-07, pending): F drops from 6 to 4 for organization C | Effective quota consistent with the F of the same snapshot (U3) | WW-13, XD-07 |
| Q7 | **Trip ending during a historical request** (phase 2) | The trip counts or not as a whole: its seconds and its completed-trip count change together | WW-88 |
| Q8 | **25 parallel readers** (SLO5 population: 3 organizations, 6 departments, 60 vehicles, 10,000 bookings) | All responses satisfy U1–U5; p95 < 800 ms is measured with k6, not asserted here (FR-015 is a SHOULD target) | WW-84 setup |
| Q9 | **"Last quota slot" race** | Not WW-24's: WW-30 / WW-112 own it. Only the cross-check scenario of the feature compares the panel with the enforcement sequentially | — |

Repetitions: Q2–Q7 forced order (before/after commit) + 100 free races; Q1 forced only.

## Tenant-isolation cases

Fixture: organizations **A** (Radiology, Pharmacy, Garden, General…), **B** (a department also named "Radiology", quota 5, usage 4, one November trip) and **C** (Laboratory). Identities: client manager A, client manager B, client manager without organization scope, employee A, fleet manager, technician, admin, no token.

| # | Who | What | Expected |
| --- | --- | --- | --- |
| I1 | no token | `GET /api/v1/department-usage` | 401 `UNAUTHENTICATED` |
| I2 | employee A, technician, fleet manager, admin | same | 403 `ACCESS_DENIED`. Fleet manager and technician have cross-organization scope in `TenantContextFilter`; the role check must refuse them before any query runs (spec.md:161) |
| I3 | client manager with a valid role but no organization scope | same | 403 `ACCESS_DENIED` (contract) |
| I4 | client manager A | `?organizationId=<B>`, `?clientId=<B>`, `?departmentId=<B's Radiology>` and a header `X-Organization-Id: <B>` | 200 with only A's departments; unknown parameters ignored; B's figures (5 / 4) never present. There are no path or body ids, so the XD-14 404 rule has no target here |
| I5 | client manager B | same endpoint | only B's departments; A's names and ids absent |
| I6 | database as `workwheels_app`, `app.organization` = A | `SELECT` on `department` and on the booking rows the predicate reads | only A's rows. Precondition: RLS on `department` exists, which WW-22 must add (today it has none, spec.md:218) |
| I7 | database, no tenant context | the same queries | 0 rows (fail-closed) |
| I8 | reporting service with a deliberately missing organization filter (test-only seam calling the booking.api query without the organization argument) under scope A | — | RLS still returns only A's rows: the second layer of XD-16 works on its own |
| I9 | historical section, client manager A | November with B's trip on 5 Nov 09:00–11:00 | no B department and no B seconds in A's figures |
| I10 | response body | any role | no personal data beyond department names (no employee or booking ids) |

Because the endpoint has no resource id and changes nothing, there is no 404 or 409 path (contract); isolation is proven by content, not by status codes.
