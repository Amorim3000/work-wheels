> Status: **Draft / Pending independent approval. Approver: none.** Not written by, and not approved by, the story assignee. Nothing in this folder has been executed. Test status vocabulary: designed / implemented / executed / approved / imported-to-Xray; at most "planned" applies today.

# Feature Specification: WW-87 — Start a trip

**Feature branch:** `WW-87-start-use` (base `origin/main` 20e7711) | **Created:** 2026-12-13
**Input:** Jira [WW-87](https://work-wheels-tqs.atlassian.net/browse/WW-87) (updated 2026-12-01), umbrella Xray Test [WW-94](https://work-wheels-tqs.atlassian.net/browse/WW-94), Product Specification (Google Doc) §3.2.2, §3.2.6 Table 3.6, §3.3.2 Figure 3.4 and Table 3.8, §4.3, ADR 0007, 0009, 0010, 0012, 0013, 0016 on main; ADR 0019 and 0020 and `product-decisions-i4.md` on branch `WW-107-open-product-decisions-for-i-4` (PR #80, open, not merged); PR #102 register `review-decisions-i4.md` (XD-xx, proposals).

At the hub, an employee starts the trip for a confirmed booking, or starts an immediate use without a booking. A refundable €10 deposit must be **held** (a card authorization, not a charge) and confirmed before the trip becomes active. Bookings not started within the no-show limit are released. This is the second critical story of I4: it handles money, concurrency and recovery after a restart.

## How to read the labels

Every rule carries one provenance: **[OFF]** official (Product Specification, accepted ADR on main, Jira AC); **[REC]** decision recorded by Afonso in WW-107 / PR #80 (D-xx, P-x; Jira WW-107 comments 10120/10121; ADR 0019/0020 are Accepted in their text but sit on an unmerged PR with changes requested, so they are "recorded, not independently approved"); **[XD]** PR #102 proposal, pending PO; **[ENG]** engineering decision proposed here, pending the named reviewer; **[CROSS]** contract with another story to confirm; **UNKNOWN** no evidence found.

## Glossary (money words are used exactly)

| Word | Meaning here |
|---|---|
| Hold | A Stripe PaymentIntent with `capture_method=manual` that reached `requires_capture`: the amount is reserved on the payment method, nothing is charged. This is what "deposit held" means (BR12). |
| Release / void | Cancelling that PaymentIntent. The reservation disappears; no money moved. |
| Capture | Turning the hold into a charge. Only when the operator closes an unreturned trip (BR25); owned by WW-118. Jira WW-118 AC4 says "deposit is kept"; that is capture. |
| Ledger entry | A row in the department ledger (BR14, BR15). It records an **intent** before Stripe is called and its **settlement** afterwards. |
| Start attempt | One try to start a booking. It has its own trip id, because the Stripe idempotency key is built from the trip (D-08). Only an attempt that reaches `IN_PROGRESS` is a trip in the product sense. |

## Scope

**In:** start from a confirmed booking; immediate use; vehicle becoming Reserved when the window opens; no-show release job; battery and eligibility check at start with substitution; deposit hold (ledger, Stripe call, reconciliation of unknown outcomes, void of an orphan hold); creation of the Trip and its `IN_PROGRESS` transition; vehicle `IN_USE` and `currentHub` cleared; the new `fleet.api` methods this needs; recovery after a restart; concurrency with every neighbouring operation.
**Out:** ending a trip, deposit release at return, warnings (WW-88); overtime, overdue, recovery, capture (WW-118); dashboard (WW-89); booking creation, quota, availability, cancellation, modification (WW-30, WW-31, referenced only); extending a trip in progress (BR26; no story owns it: Jira WW-31 and WW-88 scope).
**Not built, by decision:** a `PaymentGateway` port, a simulated gateway or any in-process fake payment provider (ADR 0019, D-01). See `research.md` R-02 and the payment-wording contradiction below.

## Actors and permissions

| Actor | Allowed | Refused |
|---|---|---|
| EMPLOYEE, owner of the booking | start own booking; immediate use; read own trip | another person's booking (404, AC5) |
| Other roles (CLIENT_MANAGER, FLEET_MANAGER, TECHNICIAN, ADMIN) | nothing in this story | 403 `ACCESS_DENIED` |
| Deactivated account | nothing | 403 `ACCESS_DENIED` at the role gate; 409 `ACCOUNT_DEACTIVATED` only in the race with the account lock |
| System (booking clock job, billing reconciler) | open windows, release no-shows, settle and void holds | never starts a trip, never confirms a hold |

Tenant isolation: every new table has `organization_id` with ENABLE + FORCE row level security (ADR 0016, XD-16). Unknown or other-organization ids return 404 without data. Jobs list in system scope in a short read-only transaction and process each row in a new transaction under that row's organization (system scope is not authorization, XD-16). The role check is the only guard for the cross-organization roles (administrator, technician), so other roles are refused by a regression test.

## Lifecycle (this story's part)

Booking states follow `WW-30`: `CONFIRMED`, `STARTED`, `CANCELLED`, `RELEASED`. Trip states: `STARTING`, `IN_PROGRESS` (this story), `COMPLETED`, `OVERDUE`, `RECOVERED` (WW-88, WW-118), `START_FAILED`. Figure 3.4 itself was not available as text, so the exact official transition set beyond Confirmed, InProgress, Overdue is UNKNOWN; the names `STARTING`, `START_FAILED`, `STARTED`, `RELEASED` are [ENG]. Who writes each transition: [contracts/trip-lifecycle.md](contracts/trip-lifecycle.md).

```mermaid
stateDiagram-v2
    direction LR
    [*] --> STARTING: start accepted: ledger PENDING, vehicle chosen
    STARTING --> IN_PROGRESS: hold SUCCEEDED, vehicle re-checked [D-16]
    STARTING --> START_FAILED: refused [D-03], booking ended [P-4], no vehicle, account deactivated
    IN_PROGRESS --> [*]: WW-88 / WW-118
    START_FAILED --> [*]
```

A booking has **at most one trip that is not `START_FAILED`** (partial unique index). After a refusal the user may start again within the window; that creates a new attempt with a new trip id and therefore a new Stripe key (Stripe replays the saved decline for a reused key, see `research.md` R-04).

Vehicle effects: window opens `AVAILABLE→RESERVED`; swap, cancel or release `RESERVED→AVAILABLE` for the old vehicle (a cancel releases only when no other `CONFIRMED` booking of the vehicle has an open window); trip start `RESERVED|AVAILABLE→IN_USE` with `currentHub` cleared (D-05).

## User scenarios and acceptance criteria

Numbering is the Jira numbering (AC1–AC8). Planned scenarios are in `traceability.md`; the independent test designer completes the oracles.

### AC1 — Start a confirmed booking: hold first, then active (P1) [OFF BR12; REC D-16, ADR 0020]
**Given** a `CONFIRMED` booking at hub H, start time reached, vehicle usable, **When** the owner starts it at H, **Then** a `DEPOSIT_HOLD` ledger entry is recorded `PENDING`, Stripe accepts the hold, the entry becomes `SUCCEEDED`, and only then the trip becomes `IN_PROGRESS`, the booking `STARTED`, the vehicle `IN_USE` with no current hub. At no instant is the trip active while the hold is not `SUCCEEDED`.

### AC2 — Battery, availability, substitution (P1) [OFF BR4, BR5, BR20; REC D-02, P-3, D-17]
**Given** the assigned vehicle has less than the organization minimum (default 20%), or its telemetry is missing or older than the BR5 limit, or it is not at the hub (previous trip not returned, in transit), is inactive or in maintenance, **When** the owner starts, **Then** the system swaps in the best eligible equivalent vehicle (same organization, hub and type, allowed for the department, active, not in maintenance, fresh battery at or above the minimum, free for the booking range, ranked as BR20) and continues. If none exists: `409 VEHICLE_UNAVAILABLE`, **no trip row, no ledger row, no Stripe call**, the booking is unchanged. Boundary: 19% refused, 20% accepted. Unknown or stale counts as insufficient.

### AC3 — Immediate use without a booking (P1) [OFF BR8, FR-U3; ADR 0010]
**Given** an eligible free vehicle at the hub, **When** the employee requests an immediate use of D minutes (D ≤ maximum duration) with an `Idempotency-Key`, **Then** a booking with `start = now` and `end = now + D` and the start attempt are created in the same request; the battery rule for "now" applies; a refused hold leaves the booking until the no-show deadline (D-03 literal; Q-06 open). A duration above the maximum is `422 MAX_DURATION` (BR3); a range with no vehicle is `OVERLAP` or `VEHICLE_UNAVAILABLE` by BR1 (contract).

### AC4 — Double tap and retry create one trip and one hold (P1) [REC D-08; OFF BR14; SLO7]
**Given** a start in progress or finished, **When** the same start is repeated (double tap, client retry after a timeout, retry after a restart), **Then** exactly one trip and one `DEPOSIT_HOLD` entry exist and at most one PaymentIntent exists at Stripe; a start already completed answers `200` with the same trip.

### AC5 — Not someone else's booking (P1) [OFF BR19; ADR 0016]
**Given** a booking of another employee (same or other organization), **When** I start it, **Then** `404`, no state change, no ledger row, no data of the other person.

### AC6 — No-show release and the race (P1) [OFF BR21; Spec §3.2.2, Table 3.8; the in-flight grace is Proposed, PO + QA]
**Given** a `CONFIRMED` booking with no trip, **When** the deadline passes, **Then** the booking becomes `RELEASED`, the vehicle returns to `AVAILABLE`, the quota slot is free, no fee is charged, and any pending or accepted hold is released exactly once (one `DEPOSIT_RELEASE` row). **Given** a start and the release at the same instant, **Then** exactly one wins: a trip is `IN_PROGRESS` xor the booking is `RELEASED`; never an active deposit on a released booking.

### AC7 — Vehicle becomes Reserved when the window opens (P1) [OFF ADR 0013, FR-O3, Appendix B decision 8]
**Given** a `CONFIRMED` booking whose start time arrives, **Then** within one clock tick (default 30 s) its vehicle is `RESERVED`; a vehicle released from maintenance while the window is open becomes `RESERVED` again at the next tick; re-running the job changes nothing.

### AC8 — Refused, timed out, reconciled (P1) [REC D-03, P-4; ADR 0020]
- **8a refused:** Stripe refuses → `409 PAYMENT_REFUSED`, no trip, ledger `FAILED`, trip attempt `START_FAILED`, booking kept until the no-show limit; a new start creates a new attempt.
- **8b timeout:** no definitive answer → `409 PAYMENT_PENDING`, no trip, ledger stays `PENDING`; a repeat of the same start resumes the same attempt with the same keys and cannot create a second hold.
- **8c booking ends without a trip** (cancellation, no-show, account deactivation) with a `PENDING` or `SUCCEEDED` hold → automatic and idempotent: the cancelling transaction records the release intent and the reconciler cancels whatever Stripe holds, once; a hold that could never have held funds is closed by the reconciler, not by the cancel. The decision is made from the **PaymentIntent id stored before any hold could exist**, not from the idempotency key alone (a key is not a lookup id, verified in `research.md` R-04; behaviour required by P-4 is unchanged).

## Functional requirements

| Id | Requirement | Origin |
|---|---|---|
| FR-87-01 | The start endpoint accepts a booking only if owned, `CONFIRMED`, and `now ∈ [start_at, no_show_deadline)`. Before: `409 START_WINDOW_NOT_OPEN` (Proposed code); after: `409 BOOKING_RELEASED`. A booking whose trip already ended: `409 BOOKING_ALREADY_USED` (Proposed). | AC1, AC6; BR21; XD-09 |
| FR-87-02 | Vehicle usability is evaluated under the vehicle lock with live data: state RESERVED or AVAILABLE, `active`, same organization, `currentHub = booking hub`, not relocating, no blocking condition, fresh battery ≥ organization minimum. | AC2; BR4, BR5; D-02, P-3 |
| FR-87-03 | If unusable, swap to the best equivalent per D-17 using the same selection function as WW-30; if none, refuse before any ledger row exists. | AC2; BR20 |
| FR-87-04 | The ledger intent (`DEPOSIT_HOLD`, `PENDING`, amount and currency frozen) is committed before the first Stripe call. | BR14; ADR 0020 |
| FR-87-05 | No Stripe call runs inside a database transaction or while any row lock is held. | ENG; lock-order rule I3 |
| FR-87-06 | The Trip becomes `IN_PROGRESS` only in a transaction that finds the hold `SUCCEEDED` and re-validates account, booking, window-of-acceptance and vehicle under fresh locks. A deactivated token is refused earlier: `403 ACCESS_DENIED`; `409 ACCOUNT_DEACTIVATED` only in the race with the account lock. | AC1; D-16 |
| FR-87-07 | A start that finds its trip `IN_PROGRESS` returns `200` with it and makes no Stripe call. | AC4 |
| FR-87-08 | At most one process calls Stripe for one ledger entry at a time (a lease with an owner token; every write is conditional on it); a concurrent start answers `409 PAYMENT_PENDING` at once. `confirm` is never sent once a release row exists. | AC4 [ENG] |
| FR-87-09 | Immediate use requires an `Idempotency-Key` (`[A-Za-z0-9_-]{1,64}`); the same key and body from the same subject return the same booking and attempt; the same key with another body or route is `409 IDEMPOTENCY_KEY_REUSED`. | AC3, AC4 [ENG] |
| FR-87-10 | The booking clock job opens windows (reserve) and releases no-shows, one transaction per booking under that booking's organization, injected `Clock`. Start and release both lock the booking row first. **The official boundary is BR21 / Jira AC6: released 15 minutes after the start time; start and release never both happen.** *Proposed (PO + QA, not engineers):* a start requested before the deadline may still activate for up to one fixed grace (45 s) after it, and the release skips that booking meanwhile. If rejected, the release happens at the deadline and a late activation answers `409 BOOKING_RELEASED`. Either way the job reads only booking's own `trip.start_requested_at`. | AC6, AC7; ADR 0010 |
| FR-87-11 | A release or cancellation never leaves a hold: the trip attempt becomes `START_FAILED` and `Deposits.requestRelease` records the release intent in the same transaction; the billing reconciler performs the cancel. | AC8c; P-4 |
| FR-87-12 | After a process restart no start is stuck: every `PENDING` entry and every `STARTING` attempt is resolved by the reconciler or by the user's retry; the reconciler never confirms a hold. | AC8; recovery [ENG] |
| FR-87-13 | The deposit amount is read once (booking snapshot if XD-09 is approved, else the organization's rule) and frozen on the ledger row; every retry reuses the row, never the current rules. | ENG; Stripe parameter match rule |
| FR-87-14 | Billing refuses to operate with a key that is not a test-mode key, and a missing configuration fails closed (`503 PAYMENT_NOT_CONFIGURED`): a trip is never started without a hold, in any profile. | ADR 0019; ENG |
| FR-87-15 | History and metrics for every transition (vehicle lifecycle causes `BOOKING_WINDOW_OPENED`, `BOOKING_RELEASED`, `TRIP_STARTED`, `TRIP_ENDED`; counters in `plan.md` §9). | ENG |
| FR-87-16 | `GET /trips/{id}` for the caller's own product trip; 404 `TRIP_NOT_FOUND` for anything else, including `STARTING` and `START_FAILED`. | AC1; ADR 0016 [ENG] |
| FR-87-17 | Both start routes are limited per subject (429); at most N concurrent Stripe calls process-wide; a booking has at most a capped number of refused attempts (`START_ATTEMPTS_EXHAUSTED`, Proposed 3, PO). | SEC (platform Stripe key shared by every organization) [ENG] |

## Business rules used (not redefined)

BR4 (battery at start; 19% refused, 20% accepted), BR5 (stale = unknown), BR8 (immediate use), BR12 (deposit held at start), BR14 (intent before call; key = trip + kind), BR15 (department attribution), BR19, BR20 (system chooses and may swap), BR21 (no-show), BR22 (turnaround), BR26 (horizon). Parameters per organization: no-show 15 min, minimum battery 20%, deposit €10 (the deposit is a constant today, not editable, until WW-23 changes it).

## Edge cases (the full race catalogue is in `plan.md` §6 and `test-strategy.md`)

- Start at the exact deadline instant: the window is half-open; refused and released (XD-09 recommendation B: deadline = `min(start + no_show, end)`; pending PO; the stored deadline comes from WW-30's `BookingDeadlines`).
- Start accepted at 09:14:59, Stripe slow past 09:15:00: with the proposed grace (FR-87-10, PO + QA) the release skips that booking and activation accepts an attempt requested inside the window; without it the booking is released at 09:15:00. See plan §4 and §6.
- Hold accepted but the user never returns: the booking is released at the deadline; the hold is voided.
- Vehicle withdrawn during the Stripe call: the activation transaction rolls back and the one swap operation (WW-30 `reassignBooking`) runs with no lock held; the hold belongs to the trip, not the vehicle.
- Account deactivated during the Stripe call: activation takes the account lock `SHARE` first and refuses; attempt `START_FAILED`; hold voided.
- Stripe key reused after refusal: never happens, a refusal ends the attempt.
- Hold authorization expiry (about 5–7 days for card payments, research S15) is irrelevant to a start (minutes) but matters for a trip that stays overdue; handed to WW-88/WW-118 (review question Q-14).

## Dependencies and contracts

| Contract | Owner | State | File |
|---|---|---|---|
| Start API and trip aggregate (start part) | **booking, this story** | proposed | `contracts/trip-start-api.md`, `contracts/trip-lifecycle.md` |
| Deposit ledger, `billing.api.Deposits`, Stripe usage | **billing, this story builds it** (WW-88 and WW-118 extend) | proposed | `contracts/billing-ledger-and-deposits.md`, `contracts/stripe-usage-and-test-layers.md` |
| `fleet.api` reserve, release, **`leaveHubForTrip`**, four lifecycle causes | fleet module (Francisco approves); this story implements | proposed; none exists | `contracts/fleet-vehicle-effects.md` |
| Booking table (one column list), `HubVehicles.candidates/candidate`, `VehicleSelector`, `RefusalClassifier`, `CreateBooking`, `BookingReassignment`, `BookingCancellation` and the one `PersonBookingsPort` adapter, `VehicleBookingsQuery`, `AccountGuard` | WW-30 (account guard needs Francisco's yes) | referenced; WW-30's first PR merges first | branch `WW-30-booking`, `specs/WW-30-booking/` (assumed, see `review-questions.md` CS-1..CS-6) |
| `telemetry.api` `LatestTelemetryQuery`, `FreshnessPolicy` | telemetry | existing | cited in plan |
| `UseRulesApi.rulesFor` | organization | existing | cited in plan |
| WW-88 consumes: trip `IN_PROGRESS`, `Settlement.onTripEnded` → `Deposits.requestRelease`, `TripReads`, ledger states; WW-118 consumes `TripLifecycle`, `overdueCandidates` | this story (text), WW-88 (`TripLifecycle`, return) | proposed | `contracts/` |

## Contradictions and gaps found (resolver in brackets)

- **Payment wording:** Product Specification FR-P1, BR12 and SLO7 (Table 4.2) say sandbox or simulated gateway / "gateway fake"; ADR 0019 and P-5 (PR #80, unmerged) say Stripe directly and an HTTP stub. [PO, after PR #80 merges]
- **When the hold happens:** ADR 0012 "held when the trip starts" and the v1 booking-trip-charge sequence (trip active first) vs D-16 / ADR 0020 (PR #80). Resolved only by merging PR #80. [team]
- **P-4 wording and Xray WW-94 item 5:** "query Stripe with the same idempotency key" cannot be a lookup (keys are not ids, expire after 24 h). This spec keeps the behaviour and changes the mechanism (durable PaymentIntent id). Oracles check the outcome, not the mechanism. [Afonso with Francisco; QA for WW-94]
- **D-08 wording:** "idempotency key also sent to Stripe". The two-step hold sends `key/create` and `key/confirm`; ledger key stays `trip:{id}:DEPOSIT_HOLD`. [Afonso]
- **"One booking produces zero or one trip"** (Product Specification §3.1, Table 3.8) vs `STARTING`/`START_FAILED` rows in `trip`: only product trips (status `IN_PROGRESS`, `OVERDUE`, `COMPLETED`, `RECOVERED`) count; one read predicate (Q-03). [PO / Afonso]
- **No-show boundary vs the in-flight grace:** BR21 / Jira AC6 vs FR-87-10's proposal. [PO + QA, Q-04]
- **AC2 "hasn't been returned yet"** has no domain definition; defined here as "not at the booking hub now" (D-05). "Starting at the booking hub" has no input in the API and cannot be verified; it is read as the same rule (test design F-05). [PO confirm, Q-13]
- **D-15 (start window) and D-17 (equivalent vehicle)** are "previously answered" but their text is not in PR #80. This spec relies on the D-17 wording quoted in XD-11 and on AC1 ("start time has arrived"). [Afonso]
- **AC8 "same idempotency key" after a refusal:** Stripe replays the saved decline; a retry after a refusal therefore uses a new attempt. [Afonso]
- **Jira "refundable deposit"** (WW-87), "deposit is kept" (WW-118 AC4) and "capture" (WW-95): a hold is not a refund; release is a cancellation; capture keeps the money. Wording only.
- **Baseline vs ledger set:** the ledger state set is defined nowhere official; `PENDING`, `SUCCEEDED`, `FAILED`, `CLOSED` is [ENG]. Tests check "final" versus `PENDING`, not the names.
- **Codes outside Product Specification §5.2 and Jira WW-87:** `START_WINDOW_NOT_OPEN`, `BOOKING_RELEASED`, `BOOKING_CANCELLED`, `BOOKING_ALREADY_USED`, `PAYMENT_PENDING`, `PAYMENT_NOT_CONFIGURED`, `START_ATTEMPTS_EXHAUSTED`, `BOOKING_BUSY`, `TOO_MANY_REQUESTS`, `TRIP_NOT_FOUND`, the 30 s clock tick and the "equivalent vehicle" extras of AC2 are all Proposed (owners in `review-questions.md`); §5.2 names `QUOTA_EXCEEDED`, `OVERLAP`, `MAX_DURATION`, `VEHICLE_UNAVAILABLE`, Jira names `PAYMENT_REFUSED`.

## Pending decisions (full text in `review-questions.md`)

| Owner | Ids |
|---|---|
| PO (decisions recorded by Afonso in WW-107 are not independently approved) | no-show deadline and snapshot (XD-09, Q-01); refused immediate use (Q-06); payment method (Q-07); planned end of a late start and quota after start (XD-22, Q-12); D-15/D-17 text and "at the hub" (Q-13); hold expiry vs overdue (Q-14); attempt cap and retry after refusal (Q-21); Q-23 oracle decisions recorded in [decisions.md](decisions.md) |
| PO + QA | in-flight start vs no-show boundary (grace; Q-04) |
| Afonso / Francisco (engineering) | two-step hold (Q-02), attempt rows (Q-03), `Idempotency-Key` on immediate use (Q-05), fleet signatures A2/A3a/A4/A8 and `AccountGuard` (Q-11), Stripe client type (Q-09), bulkhead N and limiter component (Q-21) |
| Nuno | WW-118 hooks (`TransitionOutcome`, `overdueCandidates`, `onTripEnded` extension, recovery gap), capture-from-hold (P-1, Q-14), blocking-ticket event, proxy/limiter mechanism |
| QA | WW-94 split and Xray corrections (Q-17), SLO7 setup text and negative control (Q-18), WW-94 oracle approval first (QA Manual §2.3) |

## Success criteria (measurable, planned)

SC-1 AC1–AC8 each have at least one planned atomic Xray Test. SC-2 after 100 forced retries and timeouts: 0 ledger rows with the same (trip, kind), exactly 1 PaymentIntent per trip in the stub log, 0 funds-held duplicates (SLO7), including a cancel or deactivation injected between "`create` sent" and "`create` answered". SC-3 start versus release at the deadline repeated 200 times on real PostgreSQL: never both. SC-6 a test per job (clock, reconciler) with two organizations and no web scope finds and processes both organizations' rows, each under its own scope. SC-4 after a simulated restart at each crash point of `plan.md` §7 no entry stays `PENDING` beyond its backoff and no trip is active without a `SUCCEEDED` hold. SC-5 a two-organization test shows no cross-tenant read or start.

## Requirement origin

| Requirement | Origin |
|---|---|
| FR-87-01..03 | Jira AC1, AC2, AC6; BR4, BR5, BR20, BR21; D-02, D-17, P-3; XD-09 |
| FR-87-04..08 | Jira AC1, AC4, AC8; BR14; D-03, D-08, D-16, P-4; ADR 0019, 0020; engineering for lease and no-call-under-lock |
| FR-87-09 | Jira AC3, AC4; engineering (Q-05) |
| FR-87-10..12 | Jira AC6, AC7, AC8; ADR 0010, 0013; Spec §3.2.2; P-4; the grace is engineering, pending PO + QA |
| FR-87-13..15 | ADR 0019; engineering |
| FR-87-16, 17 | ADR 0016, XD-14; engineering (security review of start and payment routes) |
| Scope split | Jira WW-87 Out of scope; WW-88, WW-118, WW-89 |

## Verification strategy (summary)

Cucumber API scenarios per AC (`@REQ_WW-87`, `@AC<n>`), real PostgreSQL integration tests for races and recovery, an HTTP stub of Stripe for refused, timeout and replay cases, an opt-in Stripe test-mode suite, one Playwright start flow with axe, ArchUnit for the new modules. Independent test design: 130 scenarios in `test-design/` (designed only, not executed or approved). Details: `test-strategy.md`.

## Approval

Draft / Pending independent approval; approver: none. Required before implementation: approval of this spec and plan (QA Manual §2.3), QA approval of the oracles for AC1–AC8, the developer contracts in `review-questions.md` (fleet and `AccountGuard`: Francisco; billing hooks: Nuno).
