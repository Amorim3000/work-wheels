# Implementation Plan: WW-89 — My trips and charges dashboard

**Spec:** [spec.md](spec.md) | **Status:** Draft for approval (not approved); Q-01 and Q-05 decided by the PO on 19 Dec as proposed | **Written:** 2026-12-18, against the code of #162 at `f0273984` and WW-30 on `main`. **Rechecked:** 2026-12-19 against `main` at `2691e726`: every read in the table below is unchanged.

Drafted by Claude Code at Nuno's request, so the plan is ready when the spec is approved. Implementation starts only after human approval of the spec and of this plan (QA Manual §2.3); #162 is on `main`. WW-89 is not labelled critical, so the oracles need a review, not an independent design. Every interface named below was read at `f0273984` and again on `main` at `2691e726`; none changed.

## Approach

A read-only query in `reporting` assembles one view from public `api` reads of booking, billing and organization. A cursor keyset gives the history. The employee page in `/app/employee` replaces the placeholder.

Two parts, so the first can ship without WW-118:
1. **Active trip, upcoming bookings, history with "No charge"** (US1, US2.1 first bullet, US2.2, US2.4–US2.6, US3, US4). Until WW-118 lands, the charge read returns nothing, so every trip honestly reads "No charge" (spec, Depends on).
2. **Charges** (US2.1 second bullet, US2.3). This needs the `OVERTIME` and `DEPOSIT_CAPTURE` operations of WW-118. Only the billing adapter of `TripCharges` changes.

## What exists on `main` and what is added

| Read | On `main` (`2691e726`) | Added for WW-89 | Owner |
|---|---|---|---|
| Active trip with `returnBy` and warnings | `booking.application.TripReadService.activeMine(subject)` returning `booking.api.TripView`, behind `GET /api/v1/trips/active`; `TripReads.activeTripOf` returns `TripFacts`, without `returnBy` or warnings | `TripReads.activeTripViewOf(String subject)` returning `Optional<TripView>`, delegating to `activeMine` (no timing rule repeated) | WW-89; Afonso reviews (booking) |
| Completed history | `TripReads.historyOf(subject, cursorActualStart, cursorTripId, limit)`, which also returns `IN_PROGRESS` and `OVERDUE` | `TripReads.completedHistoryOf(subject, cursorActualStart, cursorTripId, limit)` with `status IN ('COMPLETED','RECOVERED')` in SQL before the limit, keyset `(actual_start DESC, id DESC)` | WW-89 (Francisco's point; the `historyOf` fix itself is Afonso's) |
| Upcoming bookings | `BookingController` `GET /api/v1/bookings?mine=true` (web only) | `booking.api.MyBookings.upcoming(String subject, int limit)`: `CONFIRMED`, start in the future, soonest first (Q-05) | WW-89; Afonso to agree |
| Charges per trip | none (`billing.api` has `Settlement` and `Deposits`) | `billing.api.TripCharges.summaryOf(Collection<UUID> tripIds)` returning per trip the `OVERTIME` amount and the `DEPOSIT_CAPTURE` amount with `SUCCEEDED` / `IN_PROGRESS`. One query per page. Holds and releases are never selected | WW-89 (part 1 returns the empty result until WW-118 writes the rows) |
| Hub names | `organization.api.Hubs.find(UUID)` and `list(organizationId)` | none; one `list` per request, mapped by id; "Unknown hub" when missing | — |
| Billed department name | `organization.api.DepartmentQuery.find(UUID)` | none; the department id comes from `TripFacts.departmentId` (the booking's department, BR19, Q-03) | — |

## API

- `GET /api/v1/me/mobility` (`EMPLOYEE`). It returns `{ activeTrip, upcoming[≤10], history: { items[≤20], nextCursor } }` (FR-001, Q-01 decided by the PO on 19 Dec).
- `GET /api/v1/me/trips?cursor=…` returns the next history page.
- The cursor is base64url of `{actualStart, tripId, subject, organizationId}` with an HMAC-SHA256 over it. The key comes from configuration (`work-wheels.reporting.cursor-key`), generated at start when absent, so a restart only invalidates open cursors. A bad signature, or another subject or organization, gives 400 problem+json `INVALID_CURSOR` (FR-003).
- Security rule: `EMPLOYEE` only; 401 without a session, 403 for other roles. OpenAPI updated.
- No migration. Every read keeps RLS and the owner filter (the subject comes from the session, never from a parameter).

## Frontend

- `/app/employee` replaces the "Available vehicles" placeholder with three sections:
  - active trip: elapsed time, return-by, the latest warning as text, and an "Overdue" label;
  - upcoming bookings;
  - history with "Load more".
- The empty state links to the vehicle search (WW-29).
- The layout is phone first and reuses the card layout of WW-243.
- The elapsed time updates every minute in an `aria-live="polite"` region.
- Money is formatted as EUR with two decimals by one helper, with a unit test.

## Tests (oracle values from the spec's independent fixture: two employees in one organization, one in another)

| Level | What | Tool |
|---|---|---|
| Unit | the charge-line rule: "No charge" only with neither row, a kept deposit only when `SUCCEEDED`, both lines when both apply (SC-005); cursor encode, sign and verify; money format | JUnit, vitest |
| Property | walking every page returns each trip once, newest first, with trips completed between pages (SC-003) | jqwik over the keyset query in an IT |
| Integration | `GET /me/mobility` and `/me/trips` on the fixture; privacy with three users' data and a foreign cursor (SC-002); roles 401/403; RLS with the application role | MockMvc, Testcontainers |
| Integration | `TripCharges` returns no hold or release, and one query for a page of 20 (query count) | Testcontainers |
| Acceptance | Cucumber `@REQ_WW-89`, one `@TEST_` per scenario after the split of WW-96 | Cucumber |
| e2e | employee page with an active trip, history and the empty state, at 360 px and on a desktop, axe 0 serious or critical | Playwright |
| Performance | p95 < 800 ms at 25 users through WW-84's k6 scenario (SC-004) | k6 (WW-84) |

Negative controls:
- the privacy test fails when the owner filter is removed;
- the pagination property fails with `historyOf` (it includes active trips) instead of `completedHistoryOf`.

## Risks

- **Interfaces agreed on 19 Dec (PO).** Q-01 (one combined read) and Q-05 (`MyBookings`, start in the future) were decided as proposed. If he prefers the page to call the existing endpoints, the reporting query shrinks to history plus charges, and the frontend makes three calls.
- **ADR 0012 and `completed-trip-facts.md` must be amended** for the kept deposit (FR-005). This is a team change, on the PO's decision.
- **Part 2 depends on WW-118.** If WW-118 slips, part 1 still meets AC1, AC3 to AC6, and AC2 for "No charge".
