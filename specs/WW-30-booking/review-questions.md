> Status: Draft / Pending independent approval; approver: none. Every recommendation is a recommendation, not a decision. "Blocks" says what cannot be closed without the answer. Afonso Amorim appears as PO and developer in several sources (Jira WW-107 comments 10120/10121: decisions recorded by Afonso, no separate PO approval artifact); a decision recorded only by him needs independent confirmation.

# WW-30 — Questions for reviewers
> Ids: `RQ-nn` are the questions below; `A1..A8` are in contracts/required-api-additions.md. Ruled engineering choices of this spec (single `booking` table, one `RefusalClassifier`, one adapter and `BookingCancellation`, availability code here and contract text in WW-29, one swap operation) are written as Proposed designs in the documents; only what needs a person is asked here.

## Summary

| Id | Question | Owner | Blocks |
|---|---|---|---|
| RQ-01 | `OVERLAP` or `VEHICLE_UNAVAILABLE` for a time-blocked vehicle | PO confirms; QA corrects the Xray text (RQ-28) | oracle of WW-111, WW-112, WW-114 |
| RQ-02 | Status of `MAX_DURATION`; XD-14 amendment | XD-14 editors (PR #102), QA | oracle of WW-109 |
| RQ-03 | XD-09: which values are frozen at acceptance | PO | five snapshot columns; WW-31, WW-87 |
| RQ-04 | XD-22: quota after an early return | PO | WW-88, WW-24 predicate |
| RQ-05 | XD-11: no equivalent vehicle (XD-11 vs ADR 0013 and D-17; Jira WW-91 AC3) | PO | reassignment outcome |
| RQ-06 | Future booking when every vehicle of the hub is out | PO | AC1 usefulness |
| RQ-07 | May one person hold overlapping bookings | PO | none (default: allowed) |
| RQ-08 | `Idempotency-Key`; CORS entry | Afonso, Francisco (iam), QA | FR-012 |
| RQ-09 | Lock-all-candidates, `lock_timeout`, `BOOKING_BUSY` | Afonso, Francisco | plan §3 |
| RQ-10 | `PersonBookingsPort`: cause parameter, interim `hasActiveTrip`, open window | Francisco, PO | first PR |
| RQ-11 | `VehicleBookingsQuery` predicate | PO, Francisco | WW-33 |
| RQ-12 | Fleet additions; WW-30 does not call `reserve` | Francisco | open-window reassignment |
| RQ-13 | `AccountGuard` (A5) | Francisco | create |
| RQ-14 | Availability: contract text WW-29, code WW-30 first PR; Jira link | Afonso (WW-29), team (Jira) | create |
| RQ-15 | Tie-break by identifier | Afonso, QA | WW-108 oracle |
| RQ-16 | Horizon, offsets, past start, stale battery for "now" | PO, QA | WW-113 rows |
| RQ-17 | Documentation corrections: XD-17 text, Table 4.4 | Francisco (register), PO / document owner | doc |
| RQ-18 | Sweep ownership and scope; reassignment shape; WW-91 contradiction | Francisco, Nuno, Afonso | WW-91 AC3 |
| RQ-19 | `btree_gist` privilege, range expression, migration number | engineering | migration |
| RQ-20 | TLA+/TLC pilot | QA | none |
| RQ-21 | XD-21 ranges of the four rules | PO | boundary tests |
| RQ-22 | Status names versus Figure 3.4 | PO | vocabulary |
| RQ-23 | SLO1 workload and error definition | QA, Francisco | k6 evidence |
| RQ-24 | UI ownership and SLO8 screen definition | Afonso, QA | FR-020 |
| RQ-25 | Destination hub | PO | none |
| RQ-26 | Peak reading of BR2; decision order of refusals | QA | WW-110 oracle, FR-014 |
| RQ-27 | Vehicle type names | QA, Francisco | WW-113 text, k6 |
| RQ-28 | Xray corrections and splits | QA | WW-110..WW-114, traceability |
| RQ-29 | Roles other than EMPLOYEE | PO | SCN_AC1_13, AC8_09/10 |
| RQ-30 | Composite foreign keys; per-subject limit on refusals | Francisco, Nuno | data-model §3, alternatives |
| RQ-31 | Re-allocating a vehicle with live bookings | Francisco | data-model §3, R18, booking-reassignment |

---

## RQ-01 — `OVERLAP` or `VEHICLE_UNAVAILABLE`
- **Context.** Product Specification BR1: "one minute less is refused with OVERLAP"; UC2 lists both codes; ADR 0003 and 0016 list both. Xray WW-111 expects `VEHICLE_UNAVAILABLE` at end + 9 and WW-114 expects `VEHICLE_UNAVAILABLE` when every bike is booked. An alternative design returns `OVERLAP` only when the exclusion constraint fires, so the official code would never appear in normal use.
- **Options.** A: always `VEHICLE_UNAVAILABLE` (Xray as written). B: `OVERLAP` when at least one vehicle meets every non-time rule and all such vehicles are time-blocked; otherwise `VEHICLE_UNAVAILABLE` (this spec).
- **Example.** Hub has bike 1 (booked until 10:00) and bike 2 (in maintenance); request 10:09: B gives `OVERLAP` (bike 1 would be fine but for time); with bike 1 also inactive: `VEHICLE_UNAVAILABLE`.
- **Recommendation.** B: it is the official text. WW-111, WW-112 and WW-114 change one expected code each (RQ-28), and QA has to approve oracles anyway. The classifier is engineering and single (`RefusalClassifier`, used by create, WW-31, WW-87); only the confirmation is asked. The test design (finding F-01) holds `OVERLAP` in executable steps and `@pending_po`; loser codes of the races are asserted as "a vehicle code".
- **Consequence.** `RefusalClassifier` and its PICT cases; WW-31 (modify, conflicting interval) reuses the same function.

## RQ-02 — HTTP status of `MAX_DURATION`
- **Context.** XD-14 says 422 only for `VALIDATION_FAILED` and 409 for state-dependent refusals. The earlier design draft says 422 `MAX_DURATION`. Product Specification §5.2 lists "state, version, overlap or quota" as conflicts and does not place `MAX_DURATION`.
- **Options.** 422 `MAX_DURATION` (spec default; the request is invalid for the organization's rule and a retry without change never succeeds); 409 `MAX_DURATION`; 422 `VALIDATION_FAILED` with a field (loses the official code).
- **Recommendation.** 422 with the code, and amend the XD-14 wording to "422: request invalid on its own or against organization rules". **Consequence:** one status in the OpenAPI and WW-109; the body carries `fields[{field:"durationMinutes"}]`; owner of the XD-14 amendment: its editors (PR #102). Test design finding F-03.

## RQ-03 — Which values are frozen at acceptance (XD-09)
- **Options.** Only the values that define the booking's own admission / all seven (department, type, max duration, min battery, buffer, no-show, deposit) / buffer and department only / none.
- **Example.** Maximum duration drops from 120 to 90 after a 120-minute booking: modify (WW-31) of that booking is checked against the current 90 (D-09), but its start and deposit use the accepted values.
- **Recommendation (Proposed, pending PO; the text is owned here and cited by WW-31 and WW-87).** Freeze at acceptance only the values that define the booking's own admission (the buffer, as `blocked_until`, and the rule parameters used to admit it), as the `booking` table of data-model.md §4 defines; the spec stores five extra columns, isolated. Enforcement here never reads them. The no-show formula is a separate question: WW-87 Q-01 recommends B (`min(start + no-show, end)`); this spec keeps the BR21 literal until the PO answers. **Consequence:** if rejected, drop the columns before release.

## RQ-04 — Quota after an early return (XD-22)
- **Example.** Booking 10:00-11:00 returned at 10:20. Free the **quota slot** at 10:20 (`quota_end := least(quota_end, actual_end)`, written by WW-88) or keep it until 11:00? The vehicle's `blocked_until` is not touched either way; freeing the vehicle early is not part of XD-22 or any official text and is not in I4 (a new PO question if wanted: relax the CHECK to `blocked_until >= quota_end`).
- **Recommendation.** Free the quota slot at the actual end (more capacity, matches reality). **Consequence:** WW-24's `usageAt` predicate follows `quota_end`; the column exists from day one, so no later migration; if rejected nothing is written.

## RQ-05 — No equivalent vehicle for a withdrawn vehicle (XD-11)
- Keep the booking and show a derived warning, retry at start / cancel and notify (ADR 0013: "user notified only when none exists"). **Recommendation:** keep and derive the warning (nothing stored).

## RQ-06 — Future booking when every vehicle of the hub is out
- **Context.** D-05: a vehicle in use has no hub, and returns are not predicted. A hub whose two bikes are out for the afternoon refuses a booking for tomorrow 09:00 (`VEHICLE_UNAVAILABLE`) although both will be back.
- **Options.** Accept the limit (spec default); predict returns from trips in progress (new rule, not official); a home hub (contradicts D-05).
- **Recommendation.** Accept and tell the PO; the swap at start (BR20) already covers a late return. **Consequence:** demo data should keep vehicles parked.

## RQ-07 — Overlapping bookings by one person
- No rule found in BR1..BR26. Default: allowed; the optional idempotency key covers the accidental double tap. If the PO wants a rule, a new code is needed (not invented here).

## RQ-08 — `Idempotency-Key`
- **Options.** Adopt optional header (spec); mandatory; none.
- **Design point.** An earlier draft looked the key up **before** the transaction. A concurrent duplicate then waits for the first request's department lock, finds the vehicle taken, and answers `VEHICLE_UNAVAILABLE` instead of replaying. The lookup must come **after** `lockQuota` (plan §3). The unique index is the backstop.
- **Recommendation.** Adopt optional, unique per (organization, subject, key), format `[A-Za-z0-9_-]{1,64}`, with a fingerprint of route + body (`IDEMPOTENCY_KEY_REUSED`, 409 on every route). The lookup precedes the "start in the past" check so a late retry still replays; logs keep a hash of the key. **Consequence:** two columns, one Test (`TBD-new`). CORS today refuses `PATCH` and `Idempotency-Key` cross-origin; the SPA is same-origin, so it is a request to the iam owner (Francisco), not a blocker.

## RQ-09 — Locking all candidates, `lock_timeout`, `BOOKING_BUSY`
- Lock-all serialises one hub and type; the department lock already serialises one department. Alternative rejected in research R5. `lock_timeout` and a 503 code are needed or a stuck lock becomes a 500; both are **new code** (none exists today); value 5 s to calibrate; 40P01 maps the same way. **Owner decision:** Afonso with Francisco; **measured** by SLO1.

## RQ-10 — `PersonBookingsPort` details
- (a) The port has no cause, so deactivation and role removal both write `PERSON_UNAVAILABLE`. Alternative: add a cause parameter (`ACCOUNT_DEACTIVATED`/`ROLE_REMOVED`; changes WW-86/WW-22 code; WW-31 Q9). Recommendation: keep one value; if Francisco agrees, edit the CHECK before the first release.
- (b) `hasActiveTrip` before WW-87: a real query on `STARTED` bookings, replaced by `TripReads.activeTripOf` in WW-87's PR (contracts/booking-ports.md). Alternative: WW-30 waits for WW-87 (blocks the first PR via ArchUnit). Recommendation: interim query plus a shared contract test.
- (c) Open-window bookings are cancelled (port text, XD-15b of PR #102) versus D-10 (PR #80) "future only". Recommendation: follow the port; PO confirms.

## RQ-11 — `VehicleBookingsQuery` predicate
- Spec: `CONFIRMED AND end_at > now`. Earlier draft: `CONFIRMED/STARTED AND blocked_until > now`. Mine excludes `STARTED` (early return would otherwise block relocation until the planned end) and ignores the buffer. WW-33 Q2 (does a booking 29 days ahead block relocation?) is still pending PO; booking only answers the question.

## RQ-12 — Fleet additions and `reserve`
- WW-30 needs A1, A8 (reads) and A5. It does **not** call `reserve` (A2): A2 belongs to WW-87 (Jira: "Reserved belongs to WW-87"), whose Tx1 reserves at start (immediate use included). A "now" booking shows its vehicle `AVAILABLE` until the start; the constraint protects it. Open-window bookings are swapped by WW-30 without a fleet call; WW-87 extends `reassignBooking` with `releaseReservation`/`reserve`. **Francisco** approves A1, A2, A3a/A3b, A4, A5, A8 (A3a/A3b also change the line `vehicle-current-hub.md:41-42` of WW-105, PR #109); **Nuno** A6, A7.

## RQ-13 — `AccountGuard.requireActiveShared` (A5)
- Without it booking cannot take the XD-17 "account (shared)" lock (ArchUnit forbids reading `account`). Owner: WW-86's author or WW-30 with Francisco's approval. Without it, deactivation and creation race.

## RQ-14 — Availability: contract text, code, build order (cross-story)
- Jira: "WW-29 blocks WW-30" and "build it here". Ruled design: one internal `Availability` service; contract text in WW-29 (`availability-query.md`), code in WW-30's first PR (create needs it; ArchUnit forces the ports into that PR anyway); WW-29 adds only the route. **To confirm with Afonso (WW-29):** the `AssignResult`/`ExclusionReason`/`EligibilityMode` shape and the `alternatives` object (`nextFreeStart`, `otherHubs`) written in contracts/required-api-additions.md. **Jira link:** invert or change to "relates to": a request to the team, not edited here. Test design F-08: the algorithm and field names stay `contract_proposal` until WW-29 settles.

## RQ-15 — Deterministic tie-break
- Alternatives: lowest vehicle id. Spec: lowest `identifier`, then id, decided in Java, in `VehicleSelector` only (WW-29 and WW-31 cite it). Reason: random UUIDs make oracles unreadable; DB collation can differ from Java order. QA must approve in WW-108.

## RQ-16 — Time details
- Horizon = `now + 30 × 24 h` inclusive (30 days accepted, +1 s refused); offset required; start in the past refused; microsecond truncation; no minute rounding of start. Stale or missing battery for a **"now"** booking counts as insufficient (extends D-02, which is stated for trip start; WW-45 scenario 2 conflicts with the Jira decision update; Product Specification Appendix B leaves it open). PO/QA confirm. Further points from the test design: no official code exists for the horizon (WW-113 says `VALIDATION_FAILED`, F-02); no tolerance for a form submitted seconds after the chosen minute, and whether an explicit start equal to the clock is "now" for the battery rule (F-06); the organization has no time zone in the Product Specification, so "30 days" is 720 elapsed hours and DST changes are not asserted (F-12).

- **Open reading of "30 days".** `BR26` does not say whether the limit is an instant or a calendar day (daylight saving). The rows `+1 s` and `+1 day` after exactly 30 days would be tagged `@pending_po`; `08:59:59Z` and `09:00:00Z` hold under any reading. Owner PO. Recommendation: keep the instant reading above.

## RQ-17 — Documentation corrections (no behaviour change)
- XD-17 / ADR 0003: create adds the organization SHARE (the code wins); end-trip locks booking first; ledger last; invariant I1 refined (lock-only booking read before vehicles is fine, writes after); XD-20 "next free V11" is stale (V22 in C). Owner: the register editor (PR #102) with Afonso.
- Product Specification Table 4.4 does not list booking → `telemetry.api` or `maintenance.api` (the latter is `VehicleBookingsQuery`'s direction), and its "shared kernel" wording for billing does not match the code (no such package). Owner: PO / document owner.

## RQ-18 — Reassignment: sweep and shape
- The WW-91 draft leaves maintenance to WW-28/WW-32. Spec: WW-30 owns a sweep that includes maintenance and "vehicle no longer allocated to the booking's organization", because no event exists for either (A6). **Contradiction with Jira WW-30** ("WW-91 is not needed first: booking filters `active = true`", and WW-30 blocks WW-91) versus the `VehicleWithdrawn` listener built here: resolver Afonso with Francisco; recommendation: the listener lands with whichever of WW-30/WW-91 merges second, and the Jira ACs need only the sweep. Shape (`reassignBookingsOf`, `reassignBooking`, three outcomes) copied from the WW-91 draft, "not an agreed contract". **Francisco, Nuno, Afonso.**

## RQ-19 — Engineering checks before coding
- `CREATE EXTENSION btree_gist` by the migration role on `postgres:18-alpine` and the VM; exclusion constraint on a `tstzrange` expression with a `WHERE`; planner use of the index for the repeated expression; migration number at rebase; `FlywayUpgradeIT` counts.

## RQ-20 — TLA+/TLC pilot
- Recommendation in test-strategy §11: conditional yes, narrow, 2 days, non-blocking; the independent test designer agrees (qualified yes, composition of lock classes only; test-design/README.md §6). **QA decides.**

## RQ-21 — XD-21
- Allowed ranges for max duration, battery, buffer, no-show are open; until set, only technical validation, so boundary tests beyond 120 / 20 / 10 / 15 wait. The test design uses 60/90/180, 5/15/20 and 30 as other organizations' values (F-19): rows to remove if the PO forbids them.

## RQ-22 — Status vocabulary
- The official lifecycle (Figure 3.4) was not readable as text; names `STARTED` for a booking whose trip began is Proposed. Mapping to Figure 3.4 to be checked by the PO.

## RQ-23 — SLO1
- Define the workload split (accepted vs refused) and that expected 409/422 are not errors; decide the dataset (WW-84) and the environment. Owner QA with Francisco (WW-84).

## RQ-24 — UI
- Jira lists a Playwright journey and axe scan for WW-30 but names no screens. Spec proposes home → form with availability → confirmation, plus My bookings. Confirm who builds the form (shares the result panel with WW-29) and what counts as a screen: does the identity-provider sign-in count toward the 3 (SLO8 "opening the app"; the test design counts from the first authenticated view and records the sign-in separately, F-16)? The axe gate in the spec is critical/serious (QA Manual), zero violations is a target (F-15).

## RQ-25 — Destination hub
- Stored only; no capacity or organization rule beyond "in scope". PO to confirm nothing more is expected in I4.

## RQ-26 — Peak reading of BR2 and the decision order
- **Context.** BR2: "simultaneous bookings never exceed quota; adjacent not simultaneous". The 09:30-10:30 example (accepted at quota 2 with bookings 09:00-10:00 and 10:00-11:00) and the order "validation, account, quota, vehicles" are this spec's interpretation. Jira AC3 data does not tell count from peak (test design A3); no source gives the order when several refusals apply (F-07).
- **Options.** Peak simultaneity and the order of FR-014 (spec); plain overlap count (refuses the example); another order.
- **Recommendation.** Peak and FR-014. **Owner QA** (WW-110 oracle). **Consequence:** `QuotaPolicy`, PICT rule; until answered the multi-fault scenarios assert "one of the applicable codes".

## RQ-27 — Vehicle type names
- Code and spec use `ELECTRIC_BIKE`/`CARGO_BIKE` (fleet catalogue, "PROPOSED values"); Jira and Xray say `E_BIKE`; the k6 script defaults to `e-bike`. Recommendation: the catalogue names; QA edits the Xray text and the k6 script reads the type from the seed. Owner QA, Francisco.

## RQ-28 — Xray corrections and splits (requests to QA; nobody here edits Xray)
- WW-111: end + 9 minutes expects `OVERLAP` (BR1), and WW-111 tests only "after" a booking, not a new booking before an existing one. WW-114: all time-blocked expects `OVERLAP`. WW-112: allowed loser codes add `OVERLAP`, and it merges two SLO4 shapes. WW-110: "quota 2, two bookings 10:00-11:00, book 11:00 → CONFIRMED" is true only with a third vehicle (the first two are blocked until 11:10 by the buffer; F-14); it lacks peak simultaneity and lowering. WW-113: 19 % but not 20 %, 31 days but not the 30-day boundary. Splits proposed in traceability.md (`TBD-new-...`). Further QA items from the independent test-design review: fill the provenance ("Oracle source") cell of each row of oracle-matrix.md §3 before approval, since several cells are copied per AC; the placeholders `TBD-new-split-of-WW-45-1..3` imply a split of WW-45, which has no idempotency or rollback scenario, so QA may prefer `TBD-new-WW-30-<n>` for those; no scenario says a cookie request without a CSRF token is refused, nor covers rate limiting, on `POST /bookings` (the route registry of WW-85 AC3 is the place). **Owner QA.**

## RQ-29 — Roles other than EMPLOYEE
- Spec: only `EMPLOYEE` uses booking routes; other roles get 403 (401 unauthenticated). BR17 says only operator roles cross organizations. Test design F-20 marks the role rows `pending_po`. Recommendation: keep. **Owner PO.**

## RQ-30 — Hardening that needs another developer
- **Composite foreign keys** `(hub_id, organization_id)` and so on, to make "a row references only its own organization's vehicle, hub and department" a database fact (needs `UNIQUE (id, organization_id)` on the parents; owners WW-105, WW-22, fleet). Alternative: application checks plus the planned test. Recommendation: ask for the keys. **Owner Francisco.**
- **Per-subject rate limit** on `POST /bookings` refusals and `GET /availability` (a refusal triggers a search), and the same budget and "advice only" failure rule on WW-29's route. Recommendation: reuse the limiter that WW-85/WW-87 introduce (429 `TOO_MANY_REQUESTS`). **Owner Nuno** (proxy and limiter), Afonso.

---

## RQ-31 — Re-allocation of a vehicle that still has live bookings
- **Context.** `booking_no_overlap` is tenant-independent (R18), so a vehicle moved to another organization keeps blocking its old `CONFIRMED`/`STARTED` bookings for the new organization, and RLS hides them. Until the reassignment sweep runs, the new organization may see the vehicle in a search and be refused at booking.
- **Recommendation (NEEDS-DEVELOPER-AGREEMENT).** WW-13/WW-91, when they re-allocate a vehicle that has live bookings, call `VehicleBookingsQuery` (WW-33) and trigger WW-30's reassignment before the allocation change, or in the same transaction.
- **Consequence if not agreed.** The new organization sees a vehicle it cannot book, with an `OVERLAP` it cannot explain, until the 60 s sweep has moved or flagged the old bookings. Nothing is double-booked and nothing leaks.
- **Example.** Vehicle V is allocated to org A with a booking 10:00-11:00 tomorrow. V moves to org B. B searches 10:30-11:30: V is listed; B's booking is refused with `OVERLAP` (or another vehicle is chosen) until A's booking is reassigned.
- **Owner Francisco.** Proposed, not decided.

## Cross-story contracts to confirm
Each is written here as the owner's text; the consumers point to it (branch + path under `specs/`).
- WW-29 (`branch WW-29-availability-search`): availability contract text, `AssignResult`, `alternatives`, route only (RQ-14).
- WW-31 (`branch WW-31-modify-cancel`): `BookingCancellation.cancelOne`, no adapter; `VehicleSelector`, `RefusalClassifier`, `BookingDeadlines`, `EligibilityMode` for a change (XD-09).
- WW-87 (`branch WW-87-start-use`): replaces `hasActiveTrip` with `TripReads.activeTripOf`; extends `BookingCancellation` and `reassignBooking`; `reserve` in Tx1; no-show formula and in-flight grace (PO + QA).
- WW-88 (`branch WW-88-end-use`): the XD-22 shrink writes only `quota_end` (RQ-04); `CompletedTrips`.
- WW-91, WW-28, WW-32: reassignment and the `BLOCKED` event (A6). WW-33: `VehicleBookingsQuery`. WW-24: usage read. WW-86, WW-22: `AccountGuard` (A5), port semantics.
