# Feature Specification: WW-89 — My trips and charges dashboard

**Feature branch:** `WW-89-user-dashboard`
**Created:** 2026-12-17 | **Updated:** 2026-12-19 (read models checked against `main` at `2691e726`; earlier: PO decisions of 17 Dec, Francisco's technical review of 18 Dec) | **Status:** PO decisions Q-01 and Q-05 of 19 Dec applied; Draft for approval (not approved) | **Assignee:** Nuno Costa
**Input:** [WW-89](https://work-wheels-tqs.atlassian.net/browse/WW-89) (read 2026-12-17, last updated 2026-12-16): description, acceptance criteria and *Implementation details*. Decisions: [ADR 0012](../../doc/content/architecture/decisions/0012-deposit-overtime-and-overdue-trips.md) ("User dashboard: always shows charges, minimally"), [ADR 0007](../../doc/content/architecture/decisions/0007-charges-billed-to-departments.md). Rules: [product baseline](../../doc/content/requirements/product-baseline.md) BR13, BR17, BR19 and SLO5.

Read models this builds on (state on 2026-12-19, `main` at `2691e726`):
- on `main` since #162: `TripReads.historyOf`, `GET /api/v1/trips/active` and `TripView`, plus `specs/WW-88-end-use/contracts/completed-trip-facts.md` (the WW-89 row);
- on `main` since #123: `GET /api/v1/bookings?mine=true`;
- not built yet: the `OVERTIME` ledger rows (WW-118, spec merged in #159 as a draft).

Drafted by Claude Code at Nuno's request ("Começa", 2026-12-17). A person must approve this spec and its plan before `/speckit-implement` (QA Manual §2.3, D01/D05/D16).

**Scope.** In the employee area ("My mobility", `/app/employee`, today a placeholder), an employee sees three things:
- their **active trip**;
- their **upcoming bookings**;
- their **past trips**, each with what it cost the department: no charge, an overtime charge, and, only when the deposit was actually kept, that too.

**Not in scope:**
- client KPIs (WW-90);
- changing or cancelling bookings (WW-31);
- the overtime calculation itself (WW-118);
- warnings by push or e-mail (ADR 0017).

**Depends on:** WW-30 (#123), WW-87 and WW-88 (#162), all on `main` since 19 Dec. The charge line also needs WW-118. Until WW-118 lands, every past trip honestly reads "no charge", because no overtime is computed (Jira: "The overtime line appears once WW-118 is done").

## User scenarios & testing

Every scenario runs as an `EMPLOYEE`, on a phone-sized screen first. The independent fixture has known trips and charges for two employees in the same organization and one in another organization.

### US1 — My active trip (P1)

1. *(Jira AC1)* **Given** I have an `IN_PROGRESS` trip, **When** I open My mobility, **Then** I see:
   - the vehicle;
   - the start hub (by name);
   - the start time;
   - the elapsed time, which updates while the page is open;
   - "Return by HH:MM", where HH:MM is the end of the grace, taken from `TripView.returnBy` (WW-88; BR13). Reporting does not compute it again.
2. *(Jira AC1, BR13 warning)* **Given** the trip has warnings (5 minutes before the end, at the end, or overtime running; ADR 0012), **Then** the latest one, taken from `TripView`, is shown as text, not by colour only.
3. *(PO, Q-04, 2026-12-17)* **Given** my trip is `OVERDUE`, **Then** it stays in the active-trip section, clearly labelled "Overdue", until it is closed (by my return or by the operator).

### US2 — My past trips and what they cost (P1)

1. *(Jira AC2)* **Given** past trips, **Then** each one shows its start and end hubs and times, and its charges:
   - "No charge", when there is neither an overtime charge nor a kept deposit;
   - the overtime amount due and the department billed, with its payment state (PO, W89-F-05, 20 Dec): "Overtime €4.00, paid, billed to Logistics", "…, payment in progress, …" while the provider has not confirmed it, or "…, payment failed, …" when the provider refused it (terminal, never shown as paid or in progress) (Q-03).
2. *(Jira AC2, ADR 0012)* **Given** any trip, **Then** the deposit hold and its release are **never** shown.
3. *(PO, Q-02, 2026-12-17)* **Given** a trip whose deposit was **actually captured** (WW-118, vehicle not returned), **Then** it shows "Deposit kept, €X, billed to <department>", **and** the overtime line too when there is one. A capture that is still pending is **never** shown as kept: it reads "Deposit capture in progress". A capture that failed (terminal) kept no deposit and is not shown (PO, W89-F-05, 20 Dec).
4. *(Jira AC6)* **Given** more trips than a page holds, **Then** the history is newest first, by actual start, and the next page continues without repeating or skipping any trip, even when a new trip ends in between (cursor, not offset).
5. **Given** a `RECOVERED` trip (closed by the operator, WW-118), **Then** it is listed with "Closed by the operator" instead of an end hub, and its charges follow scenarios 1 to 3.
6. **Given** a trip that is still `IN_PROGRESS` or `OVERDUE`, **Then** it is not in the history (it is the active trip, US1).

### US3 — My upcoming bookings (P1)

1. *(Jira AC3)* **Given** `CONFIRMED` bookings in the future, **Then** each one shows the hub (by name), the vehicle type and the start time, soonest first.

### US4 — Privacy and the empty state (P1)

1. *(Jira AC4, BR17)* **Given** another user's bookings and trips, in my organization or in another one, **Then** they never appear: not on the page, not through the API, not through a cursor that points into another user's history.
2. *(Jira AC5)* **Given** I have no trips and no bookings, **Then** an empty state explains it and links to the vehicle search (WW-29).
3. **Given** a role other than `EMPLOYEE`, **Then** the endpoints answer 403; without a session, 401.

## Edge cases

- **Department transfer (BR19, PO Q-03, 2026-12-17):** the label names the department of the trip's booking, which is the one billed, never my current department after a transfer.
- **Overtime payment states (PO, W89-F-05, 20 Dec):** the line always shows the amount due, because the ledger row is the record of the charge to the department (WW-118 FR-002). `SUCCEEDED` reads "paid", `PENDING` "payment in progress", and `FAILED`, which is terminal in WW-118, "payment failed".
- **Deposit capture states:** never shown as kept before the provider confirms it (Francisco, review of #160). `PENDING` reads "Deposit capture in progress"; `FAILED` (terminal) and `CLOSED` (abandoned) show nothing, because no deposit was kept.
- **"No charge"** is shown only when the trip has neither an `OVERTIME` operation nor a `DEPOSIT_CAPTURE` operation. A trip with 0 blocks has no `OVERTIME` row (WW-118 FR-002).
- **A hub deleted or renamed later:** the hub name is read at display time. A missing hub shows "Unknown hub", as the technician list already does for an unknown location.
- **Clock skew:** elapsed time is computed from the server's `actualStart` and the browser clock. The server's `returnBy` is the authority for the deadline.

## Requirements

- **FR-001** One read for the page, `GET /api/v1/me/mobility`, for `EMPLOYEE` only. It returns the active trip, the upcoming bookings (first 10) and the first history page. History pages follow with `GET /api/v1/me/trips?cursor=…`. *Proposal: one call keeps SLO5 to one round trip; Q-01.*
- **FR-002** The module is `reporting`, which is read-only and uses only the public `api` of other modules (Jira; Spec Table 4.4). It reads:
  - `booking.api.TripReads.activeTripOf`, returning the `TripView` of WW-88 with `returnBy` and the warnings (reporting reuses them and does not repeat the WW-88 timing rules; `TripFacts` does not carry them);
  - a **completed history** read, `TripReads.completedHistoryOf(subject, cursor, limit)`, with `COMPLETED` and `RECOVERED` trips only, filtered **in SQL before the limit**. The `historyOf` in #162 also returns `IN_PROGRESS` and `OVERDUE` trips, so filtering after the page would give short or empty pages (Francisco, review of #160);
  - a booking read of the subject's upcoming bookings, to be added to `booking.api` because WW-30's list is a controller, not an `api` (Q-05);
  - a new billing read, `billing.api.TripCharges.summaryOf(Collection<UUID> tripIds)`, **batched** (one query per page), that returns per trip the `OVERTIME` amount with its payment state (paid, in progress, failed) and the `DEPOSIT_CAPTURE` amount with its state (kept when `SUCCEEDED`, in progress when `PENDING`; a `FAILED` capture is not returned) (PO, W89-F-05, 20 Dec). Holds and releases are never returned (WW-118/WW-89);
  - the billed department's name, by the department id of the trip's booking, through `organization.api`;
  - hub names through `organization.api`.
- **FR-003** The owner is always the authenticated subject, never a parameter, and every query keeps the existing owner and tenant filters (RLS). The cursor is opaque: actual start, trip id, and the subject and organization it was issued for, signed with an HMAC by the server. A cursor that fails the signature, or was issued for another subject or organization, gives **400** (problem+json) and no data. The cursor is only a position: even if it were forged, the query still filters by the caller.
- **FR-003a** Pagination under concurrent changes: keyset on `(actual_start DESC, id DESC)`, both immutable. A user has at most one active trip at a time (unique index `uq_trip_active_subject`, `V25__one_active_trip_per_subject.sql`), so a trip that completes while I page through started after every trip already in my history: it appears at the top, never between pages. Walking the pages therefore never repeats or skips a trip.
- **FR-004** Page size 20, newest first by `actual_start DESC, id DESC` (the order of `historyOf`).
- **FR-005** The charges come **only** from the `OVERTIME` and `DEPOSIT_CAPTURE` operations of the trip (PO, Q-02 B). Holds and releases are never read for this page. ADR 0012 ("always shows charges, minimally") and `completed-trip-facts.md` now say that an actually captured deposit is shown (amended 20 Dec, at the PO's request of 19 Dec in #175).
- **FR-006** UI:
  - the employee area replaces today's "Available vehicles" placeholder;
  - phone first; state is shown by text and not by colour alone;
  - the elapsed time is announced politely, at most once a minute;
  - there are no axe violations (T8).
- **FR-007** Performance: p95 < 800 ms with 25 concurrent users (SLO5), measured by WW-84's k6 scenario. Reads stay bounded: one page, and a batched charge lookup with no per-trip query.

**Key entities:** `MobilityView` (active trip, upcoming, history page); `TripLine` (hubs, times, charges); `TripCharges` (overtime amount, kept deposit with its state, billed department name).

## Success criteria

- **SC-001** Every AC holds in API tests and in Playwright with axe, on the independent fixture.
- **SC-002** The privacy test: with three users' data loaded, every response contains only the caller's trips and bookings, including when the request carries a cursor from someone else.
- **SC-003** Pagination property: for any number of trips and any page size, walking every page returns each trip exactly once, newest first, even with trips completed between pages.
- **SC-005** A pending or failed deposit capture is never shown as "Deposit kept"; a failed overtime payment is never shown as paid or in progress; a trip with both a kept deposit and overtime shows both.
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

| Id | Question | Owner | Outcome or proposal |
|---|---|---|---|
| Q-01 | One combined read for the page, or the existing trip and booking endpoints called separately by the page? | Nuno, Afonso | Proposal: one read in `reporting` (FR-001). Francisco supports the architecture (18 Dec), and on 19 Dec (#175) adds: reuse WW-88's return-by and warning calculations, and filter completed and recovered history in the query before pagination. A technical direction, subject to the booking owner's interface review; Afonso still to answer **Decided 19 Dec (PO, #175):** one read-only aggregating API in `reporting`. |
| Q-02 | A `RECOVERED` trip where the deposit was **captured** (WW-118): does the dashboard show the capture? | PO | **Decided (B), 17 Dec:** show an actually captured deposit as kept, without hiding overtime; holds and releases stay hidden; charges are the department's |
| Q-03 | Should the charge line name the department it was billed to (useful after a transfer, BR19)? | PO | **Decided (B), 17 Dec:** name the department of the trip's booking, not the employee's current one |
| Q-04 | How an `OVERDUE` trip appears to its user | PO | **Decided (A), 17 Dec:** in the active-trip section, labelled Overdue, until closed |
| Q-05 | A `booking.api` read of a subject's upcoming bookings: WW-30 has only the web controller | Afonso (WW-30) | Proposal: `booking.api.MyBookings.upcoming(subject, limit)`, scoped to the tenant and the subject. Francisco supports it (18 and 19 Dec, #175); Afonso still to answer **Decided 19 Dec (PO, #175):** `booking.api.MyBookings.upcoming(subject, limit)`, only `CONFIRMED` bookings whose start is in the future, ordered by start. |
| Q-06 | Gap N3 (cited by Jira): its text is not in the repository copy | Nuno | **Answered (18 Dec, Francisco's source check):** [Product Specification](https://docs.google.com/document/d/18p4Uql2_2QI4oAJW3QtpVEb1s9XcJhCKSQe9QsCZ5wk/edit) §2.5, N3 User dashboard (WW-89, FR-U6): the user sees active and past uses and their charges; its example has two completed trips and one active, no charge on normal trips, overtime attached to its trip and labelled "billed to department", no separate deposit hold or release lines, and never another user's trips (also Appendix B, historical decision 5). The PO decisions Q-02 to Q-04 of 17 Dec refine it: a deposit actually captured is shown as kept next to overtime, the billed department is shown, and OVERDUE stays active until closure. No new scope |

**Contradiction recorded (AGENTS.md):** Jira AC2 says "one charge line", but the PO's Q-02 decision (17 Dec, later) shows both a kept deposit and overtime when both apply. This spec follows the later PO decision; the PO should update AC2 in Jira. Only the charges scenario is affected. Francisco's source check of 19 Dec (#175) confirms that Jira AC2 and ADR 0012 still need to be reconciled with the 17 Dec decisions.

**For #162, not this spec** (Francisco, review of #160, 18 Dec): `TripReads.historyOf` includes active and overdue trips; the completed history read must filter before paging. Owner: Afonso (WW-87/88). Still the case on `main` at `2691e726`: `JdbcTripRepository.history` selects `status IN ('IN_PROGRESS','OVERDUE','COMPLETED','RECOVERED')`.

## Product Specification check (19 Dec)

Checked against the [Product Specification](https://docs.google.com/document/d/18p4Uql2_2QI4oAJW3QtpVEb1s9XcJhCKSQe9QsCZ5wk/edit) (read 19 Dec): FR-U6, §2.5 N3 and US20, BR13, BR15, BR17, BR19, Appendix B historical decision 5, and SLO5.

**Matches:** active and past uses with their charges (FR-U6, N3); "no charge" on a normal trip; overtime on its trip, labelled with the department billed (N3, BR15); the deposit hold and release never shown as lines (N3, ADR 0012); another user's trips never shown (N3, BR17); the department of the booking after a transfer (BR19); SLO5 p95 below 800 ms with 25 users.

**Beyond the Product Specification, from later or other sources:** the kept deposit (Q-02, PO 17 Dec) and the overdue trip in the active section (Q-04, PO 17 Dec) refine N3, which does not cover a capture or an overdue trip; the upcoming bookings come from Jira AC3, which owns the operational criteria (§2.5). No difference conflicts with the Product Specification. The one open contradiction is still Jira AC2 ("one charge line") against Q-02, above.

## Assumptions

- Amounts are sandbox values (ADR 0012), shown in EUR with two decimals.
- The WW-30/87/88/118 interfaces may still change before they reach `main`. The plan pins them once they are merged.
