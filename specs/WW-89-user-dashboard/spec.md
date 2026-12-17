# Feature Specification: WW-89 — My trips and charges dashboard

**Feature branch:** `WW-89-user-dashboard`
**Created:** 2026-12-17 | **Status:** Draft for approval (not approved) | **Assignee:** Nuno Costa
**Input:** [WW-89](https://work-wheels-tqs.atlassian.net/browse/WW-89) (read 2026-12-17, last updated 2026-12-16): description, acceptance criteria and *Implementation details*. Decisions: [ADR 0012](../../doc/content/architecture/decisions/0012-deposit-overtime-and-overdue-trips.md) ("User dashboard: always shows charges, minimally"), [ADR 0007](../../doc/content/architecture/decisions/0007-charges-billed-to-departments.md). Rules: [product baseline](../../doc/content/requirements/product-baseline.md) BR13, BR17, BR19 and SLO5.

Read models this builds on are proposals that are **not on `main` and not agreed yet**:
- branch `WW-87-88-implementation`: `TripReads.historyOf`, `GET /api/v1/trips/active` and `TripView`, plus `specs/WW-88-end-use/contracts/completed-trip-facts.md` (the WW-89 row);
- branch `WW-30-booking` (PR #123): `GET /api/v1/bookings?mine=true`;
- WW-118 (PR #159): the `OVERTIME` ledger operation.

Drafted by Claude Code at Nuno's request ("Começa", 2026-12-17). A person must approve this spec and its plan before `/speckit-implement` (QA Manual §2.3, D01/D05/D16).

**Scope.** In the employee area ("My mobility", `/app/employee`, today a placeholder), an employee sees three things:
- their **active trip**;
- their **upcoming bookings**;
- their **past trips**, each with **one** charge line.

**Not in scope:**
- client KPIs (WW-90);
- changing or cancelling bookings (WW-31);
- the overtime calculation itself (WW-118);
- warnings by push or e-mail (ADR 0017).

**Depends on:** WW-30, WW-87 and WW-88, none of them on `main` yet. The charge line also needs WW-118. Until WW-118 lands, every past trip honestly reads "no charge", because no overtime is computed (Jira: "The overtime line appears once WW-118 is done").

## User scenarios & testing

Every scenario runs as an `EMPLOYEE`, on a phone-sized screen first. The independent fixture has known trips and charges for two employees in the same organization and one in another organization.

### US1 — My active trip (P1)

1. *(Jira AC1)* **Given** I have an `IN_PROGRESS` trip, **When** I open My mobility, **Then** I see:
   - the vehicle;
   - the start hub (by name);
   - the start time;
   - the elapsed time, which updates while the page is open;
   - "Return by HH:MM", where HH:MM is the end of the grace (`TripView.returnBy`; BR13).
2. *(Jira AC1, BR13 warning)* **Given** the trip has warnings (5 minutes before the end, at the end, or overtime running; ADR 0012), **Then** the latest one is shown as text, not by colour only.
3. **Given** my trip is `OVERDUE`, **Then** it is still shown as my active trip, with "Overdue" stated. *Proposal, Q-04.*

### US2 — My past trips and what they cost (P1)

1. *(Jira AC2)* **Given** past trips, **Then** each one shows its start and end hubs and times, and **one** charge line:
   - "No charge", or
   - the overtime amount (for example "€4.00 — billed to department").
2. *(Jira AC2, ADR 0012)* **Given** any trip, **Then** the deposit hold and its release are **never** shown, and never as two lines.
3. *(Jira AC6)* **Given** more trips than a page holds, **Then** the history is newest first, by actual start, and the next page continues without repeating or skipping any trip, even when a new trip ends in between (cursor, not offset).
4. **Given** a `RECOVERED` trip (closed by the operator, WW-118), **Then** it is listed with "Closed by the operator" instead of an end hub. Its charge line: Q-02.

### US3 — My upcoming bookings (P1)

1. *(Jira AC3)* **Given** `CONFIRMED` bookings in the future, **Then** each one shows the hub (by name), the vehicle type and the start time, soonest first.

### US4 — Privacy and the empty state (P1)

1. *(Jira AC4, BR17)* **Given** another user's bookings and trips, in my organization or in another one, **Then** they never appear: not on the page, not through the API, not through a cursor that points into another user's history.
2. *(Jira AC5)* **Given** I have no trips and no bookings, **Then** an empty state explains it and links to the vehicle search (WW-29).
3. **Given** a role other than `EMPLOYEE`, **Then** the endpoints answer 403; without a session, 401.

## Edge cases

- **Department transfer (BR19):** an overtime charge stays "billed to department", meaning the booking's department, not my current one. The label does not name the department. *Q-03.*
- **Overtime still being sent to Stripe** (ledger row `PENDING`): the line shows the amount. The ledger is the record and the provider state is not shown to employees (`TripView`: "provider data never appear here").
- **A trip with 0 blocks:** there is no `OVERTIME` row (WW-118 FR-002), so the line reads "No charge".
- **A hub deleted or renamed later:** the hub name is read at display time. A missing hub shows "Unknown hub", as the technician list already does for an unknown location.
- **Clock skew:** elapsed time is computed from the server's `actualStart` and the browser clock. The server's `returnBy` is the authority for the deadline.

## Requirements

- **FR-001** One read for the page, `GET /api/v1/me/mobility`, for `EMPLOYEE` only. It returns the active trip, the upcoming bookings (first 10) and the first history page. History pages follow with `GET /api/v1/me/trips?cursor=…`. *Proposal: one call keeps SLO5 to one round trip; Q-01.*
- **FR-002** The module is `reporting`, which is read-only and uses only the public `api` of other modules (Jira; Spec Table 4.4). It reads:
  - `booking.api.TripReads.activeTripOf` and `historyOf`;
  - a booking read of the subject's upcoming bookings, to be added to `booking.api` because WW-30's list is a controller, not an `api` (Q-05);
  - a new billing read, `billing.api.TripCharges.overtimeOf(Collection<UUID> tripIds)` → amount per trip (WW-118/WW-89);
  - hub names through `organization.api`.
- **FR-003** The owner is always the authenticated subject, never a parameter. The cursor is opaque (actual start + trip id) and is checked against the subject: a cursor from another history gives an empty page, not another user's trips.
- **FR-004** Page size 20, newest first by `actual_start DESC, id DESC` (the order of `historyOf`).
- **FR-005** The charge line is derived **only** from the `OVERTIME` operation. Deposit operations are never read for this page (ADR 0012, `completed-trip-facts.md` rule).
- **FR-006** UI:
  - the employee area replaces today's "Available vehicles" placeholder;
  - phone first; state is shown by text and not by colour alone;
  - the elapsed time is announced politely, at most once a minute;
  - there are no axe violations (T8).
- **FR-007** Performance: p95 < 800 ms with 25 concurrent users (SLO5), measured by WW-84's k6 scenario. Reads stay bounded: one page, and a batched charge lookup with no per-trip query.

**Key entities:** `MobilityView` (active trip, upcoming, history page); `TripLine` (hubs, times, charge line); `ChargeLine` ("no charge" or the amount, "billed to department").

## Success criteria

- **SC-001** Every AC holds in API tests and in Playwright with axe, on the independent fixture.
- **SC-002** The privacy test: with three users' data loaded, every response contains only the caller's trips and bookings, including when the request carries a cursor from someone else.
- **SC-003** Pagination property: for any number of trips and any page size, walking every page returns each trip exactly once, newest first, even with trips added between pages.
- **SC-004** SLO5 as above, in WW-84.

## Proposed Xray Tests

WW-96 is the umbrella. These per-criterion Tests are **to be created by Nuno**; no key is assumed here:

- AT-US20-AC1: active trip;
- AT-US20-AC2: one charge line;
- AT-US20-AC3: upcoming bookings;
- AT-US20-AC4: privacy;
- AT-US20-AC5: empty state;
- AT-US20-AC6: pagination.

Tags: `@REQ_WW-89`.

## Review questions (owner named; no outcome assumed)

| Id | Question | Owner | Proposal |
|---|---|---|---|
| Q-01 | One combined read for the page, or the existing trip and booking endpoints called separately by the page? | Nuno, Afonso | One read in `reporting` (FR-001) |
| Q-02 | A `RECOVERED` trip where the deposit was **captured** (WW-118): does the dashboard show the capture? ADR 0012 says the deposit hold and release are not listed, but does not mention capture | PO | Show "Deposit kept (vehicle not returned)" as the only line; ADR 0012 to be clarified |
| Q-03 | Should the charge line name the department it was billed to (useful after a transfer, BR19)? | PO | No: "billed to department", as in Jira and ADR 0012 |
| Q-04 | How an `OVERDUE` trip appears to its user | PO | As the active trip, marked "Overdue", with the "return by" time already past |
| Q-05 | A `booking.api` read of a subject's upcoming bookings: WW-30 has only the web controller | Afonso (WW-30) | `booking.api.MyBookings.upcoming(subject, limit)` |
| Q-06 | Gap N3 (cited by Jira): its text is not in the repository copy | Nuno | Look it up in the Product Specification (Google Doc) before the plan |

## Assumptions

- Amounts are sandbox values (ADR 0012), shown in EUR with two decimals.
- The WW-30/87/88/118 interfaces may still change before they reach `main`. The plan pins them once they are merged.
