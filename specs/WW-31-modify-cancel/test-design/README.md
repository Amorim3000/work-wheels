> Status: **Draft / Pending independent approval.** Independent test design, 2026-12-13. Designed only: nothing here was run, implemented, approved or imported into Xray. Approver: none. Does not change any requirement.

# WW-31 — Independent test design (modify or cancel a booking)

**PO alignment, 2026-12-18 (AI-assisted revision; independent QA review pending):** see [review-questions.md](../review-questions.md) for the approved decisions and [integration-notes.md](../integration-notes.md) for code reuse. Q1/Q6 now assert successful cancellation/contained shrink, Q7 asserts 404, Q18 asserts OVERLAP, Q3/Q4 assert open-window cancellation and scheduled role removal, Q19 asserts 200 after durable intent commit despite provider outage, and XD-09 adds the capped no-show oracle. Q2 and departmental deny-list designs are preserved as historical `@out_of_scope @wip`, not executable requirements. Coverage counts and original findings/review table below describe the **13 Dec historical design**, not a fresh parse or current approval. The feature in this folder has not been executed or imported; the automation that did run for the implementation is listed in [traceability.md](../traceability.md) and does not count as oracle approval. QA must independently approve every revised oracle and re-count/parse the feature before execution.

| File | What |
| --- | --- |
| [features/WW-31-modify-cancel.feature](features/WW-31-modify-cancel.feature) | 85 Gherkin scenarios (outlines counted once) |
| [oracle-matrix.md](oracle-matrix.md) | FR/BR → AC → scenario → Xray Test → level → data → oracle source → expected result |
| [concurrency-and-isolation.md](concurrency-and-isolation.md) | race harness, 14 concurrency cases, isolation cases, idempotency/failure injection, properties, metamorphic relations, stateful model, PIT targets |
| [change-matrix.pict](change-matrix.pict) | PICT model for the change request (parameters, constraints, expected-outcome rule) |

## Independence statement

**Read:** the Product Specification (live document: BR1, BR2, BR3, BR9, BR19, BR20, BR21, BR22, BR26, FR-U5, UC5, parameter table), Jira WW-31 and the Xray umbrella WW-46 (read 2026-12-13), the decision records D-09, D-10, D-14, P-4 (PR #80) and XD-09, XD-14, XD-15b/c, XD-22 (PR #102), the Quality Manual test-design rules; in the worktree `specs/WW-31-modify-cancel/spec.md` (acceptance criteria, scenarios, pending list) and the three files in `contracts/` (REST, port, dependencies); the shape of Francisco's WW-33 test design; the existing feature directory of the backend (only `fleet/vehicle-registration.feature` exists, no booking steps).
**Not read:** `plan.md`, `research.md`, `data-model.md`, `test-strategy.md`, `tasks.md`, `quickstart.md`, `handoff.md`, `review-questions.md`, other stories' plans, any WW-30 implementation. Where `spec.md` or `contracts/` quote a design choice (lock order, derived usage), I did not use it as an oracle. Expected results come from BR text, Jira ACs and public contracts, so they hold for any correct implementation. The `contracts/` status codes are Proposed (engineering); scenarios assert them only where the contract is the only source and tag the dependence (see findings F-5, F-9).
**Tools & consolidation:** Parsed with `io.cucumber:gherkin:43.0.0` (messages 35.0.0, 1 file, 85 scenarios, 123 pickles, 0 parse errors). Audit note (2026-12-13): 11 redundant scenarios (`25` pickles: `L0211..L0326` re-testing WW-30 rules and `L0718..L0741` re-testing WW-87 Stripe recovery) are flagged for consolidation with `WW-30`/`WW-87` (target 74 scenarios / 98 pickles) upon QA sign-off.

## Method

Per AC: official statement, then boundaries (BR parameter ±1 minute/unit), negatives, state matrix, interaction rules. Every refusal scenario asserts the same thing: all columns of the booking (including `version`), the vehicle's blocked intervals and the department usage are identical before and after. Concurrency and failure injection are designed in the second document; their oracles are read from committed data. A PICT model covers the change request combinatorially; jqwik properties and metamorphic relations are in the second document.

## Historical coverage per AC (13 Dec design, before PO alignment)

| AC | Jira text (short) | Scenarios | `@pending_po` | `@pending_afonso` | Notes |
| --- | --- | ---: | ---: | ---: | --- |
| AC1 | cancel before start is free, releases vehicle and quota once | 21 | 4 | 5 | includes the person-level (deactivation / role) cancel, no-show, deposit |
| AC2 | valid change saved; overlap/quota/max duration leaves original unchanged | 38 | 5 | 5 | includes horizon, buffer, swap, validation, states, change vs create/quota |
| AC3 | in-progress booking can't be cancelled; told to end the trip | 10 | 1 | 1 | |
| AC4 | can't change someone else's booking | 9 | 2 | 2 | role, tenant, deactivated, role removed |
| AC5 | cancelling twice never releases twice | 7 | 0 | 1 | 50-way race, replay, lost response |
| **Total** | | **85** | **12** | **11** (some in other categories) | 12 `@concurrency` here + sub-cases in the second document |

Categories (overlapping): `@critical` 18, `@concurrency` 12, `@isolation` 6, `@port` 10, `@noshow` 4, `@deposit` 5. Requirements outside the five ACs that the brief asks to cover are tagged with the closest AC and listed in the oracle matrix.

## Umbrella WW-46 proposed split (13 in-scope Tests; historical slot 7 excluded)

WW-46 has six scenarios for five ACs, all `To Do`, no run evidence. Mapping: sc1 → AC1, sc2 → AC2 valid, sc3 → AC2 conflict, sc4 → AC3, sc5 → AC4, sc6 → AC5. It names no quota or maximum-duration refusal, no "end the trip instead", no tenant case, no concurrency. Proposed atomic Tests (`TBD-new-split-of-WW-46-n`; none exists in Jira, **no key invented**):

| n | Test | AC | WW-46 scenario it refines |
| ---: | --- | --- | --- |
| 1 | Free cancel before start releases vehicle and quota | AC1 | sc1 |
| 2 | Valid change of start/duration is saved | AC2 | sc2 |
| 3 | Change that conflicts on the vehicle (incl. buffer, swap) leaves original | AC2 | sc3 |
| 4 | Change that exceeds quota leaves original | AC2 | sc3 (new) |
| 5 | Change that exceeds maximum duration leaves original | AC2 | sc3 (new) |
| 6 | Change beyond horizon / invalid input rejected | AC2 | new (BR26 first sentence) |
| 7 | Extension of a trip in progress (BR26 second sentence) | none | out of I4/MVP; no Xray Test to create |
| 8 | In-progress booking refused with "end the trip" | AC3 | sc4 |
| 9 | Another user's / organization's booking denied | AC4 | sc5 |
| 10 | Cancel replay and 50-way race release once | AC5 | sc6 |
| 11 | Concurrency pairs (cancel/create, change/create, change/quota, change/cancel, swaps) | AC1, AC2 | new |
| 12 | Cancel vs start and vs no-show; no-show deadline after a change | AC1, AC3 | new |
| 13 | Pending deposit reconciliation on cancel | AC1 | new (P-4) |
| 14 | Deactivation / role removal cancel (person port) | AC1, AC3 | new (D-10, XD-15b/c) |

## Historical findings (13 Dec; PO dispositions above)

| # | Finding | Effect on the spec / who decides |
| --- | --- | --- |
| F-1 | WW-46 says "quota and **capacity** are released" (sc1). A booking holds no hub place, so "capacity" has no meaning unless it means vehicle availability. Scenario tagged `@pending_po` states the reading under which both texts agree. | Reword WW-46 sc1; QA + PO |
| F-2 | BR26 second sentence (extend a trip in progress) has no AC in WW-31, WW-87 or WW-88. WW-46 refers to "PO Q7", but spec Q7 is the 404/403 question and WW-107 has no such Q7: name clash, source unlocatable. Extension oracle designed from the BR26 sentence only and tagged `@pending_po @EXTENSION`, not executable. | PO decides owner (Q2) |
| F-3 | "Before the start" (AC1) vs "in progress" (AC3/BR9) leaves two gaps: the instant `start_at` itself and the open start window with no trip (Q1). Scenarios assert only what both options share (deterministic, never half-cancelled). | PO (Q1) |
| F-4 | AC2 lists overlap, quota and maximum duration; the buffer (BR22), horizon (BR26), department fixed at acceptance (BR19), cancelled bookings not blocking, vehicle swap (BR20) come from D-09/BRs and the contract, not from the AC text. Covered, but the AC should say "the same rules as a new booking". | Jira wording; Afonso/QA |
| F-5 | AC4 says only "can't change". The code (404 vs 403) is Q7. The regular scenario asserts denial with no data leak; the 404 oracle is a separate `@pending_po` scenario. | PO/QA (Q7) |
| F-6 | AC3 text "told to end the trip instead" has no exact message. Oracle: detail instructs to end the trip, plus a `tripId`; not a literal string match (localisation). | spec/QA |
| F-7 | Not stated anywhere: is a cancel answered 200 while a deposit void is still owed (provider down)? Designed only the end state "voided exactly once". | Afonso (P-4/WW-87 contract) |
| F-8 | Shortening above a lowered quota (Q6) is undecided; scenario asserts the common invariant and tags `@pending_po`. | PO |
| F-9 | **Contradiction inside the spec set:** `contracts/` and spec propose 422 `MAX_DURATION` (Q16) and 422 `VALIDATION_FAILED` for the 30-day horizon, while XD-14 says 422 is only `VALIDATION_FAILED` and rule-dependent refusals are 409. Maximum duration and horizon are per-organization rules, so they are state-dependent. Scenarios assert the **code** for `MAX_DURATION` and the status class only; the horizon row asserts 422 as the contract states (candidate to move to 409). | Afonso + QA (Q16, XD-14) |
| F-10 | No booking steps exist on main; this feature uses new step wording and must be aligned with WW-30's steps. | implementation time |
| F-11 | "no-show deadline after a change": XD-09 option B proposes `min(start + no-show, end)`; BR21 says 15 minutes after start. Scenarios use BR21 literally (row at exactly start+15 minutes releases). | PO (BR21 vs XD-09) |
| F-12 | D-10 says "future" bookings, XD-15b adds the open window; D-10 itself is "recorded, unmerged". Plain scenarios cover future bookings only; open window is `@pending_po`. | PO |
| F-13 | WW-31 Jira assigns no manager cancel; spec.md decides 403 for every non-employee role. Scenario follows spec.md. If a Client Manager should cancel for the department, AC4 and the matrix change. | PO (not a listed Q) |
| F-14 | Idempotent `PATCH` no-op (`version` unchanged) and stale `version` conflict are engineering/proposed; `@pending_afonso`. | Afonso |
| F-15 | The contract refuses a cancel with trip ended as `BOOKING_ALREADY_USED` (Q13); oracle asserts only "409, nothing changes". | Afonso (WW-87/88) |

## Historical oracle review list (QA still required; PO decisions above)

1. Q1 boundary and open-window cancel; Q6 shortening; Q5/XD-09 re-snapshot after a rule change; Q7 404 vs 403 (all `@pending_po`).
2. XD-15b/XD-15c semantics, and the "refused while trip in progress" rule for role removal.
3. The `VEHICLE_CHANGED` swap on a change (BR20/D-17) as the preferred outcome over refusing; the warning field.
4. WW-46 sc1 "capacity" reading; extension (BR26) oracle table.
5. Quota vs buffer boundary values (buffer excluded from quota, ±1 minute) come from BR1/BR2/BR22 official text; QA should confirm the 10:09/10:10 and 11:50/11:51 rows.

## Status

| Artefact | designed | implemented | executed | approved | imported-to-Xray |
| --- | --- | --- | --- | --- | --- |
| Revised feature (historical 85 plus capped-deadline case), oracle matrix, concurrency design, PICT model | yes | no | no | no | no |
| Proposed Tests 1–6, 8–14 (split of WW-46) | yes | no | no | no | no |

## Changes after the author's review fixes (2026-12-13)

Renames and citations only; no oracle or expected outcome was edited in this step; each item below names the official text or decision (PR #80, PR #102) it follows.

- Local-only citations replaced by the original sources (Product Specification, Jira, PR #80, PR #102). Two local-only ids replaced by the plain description.
- Contract names now canonical: the booking body field is `vehicle.identifier` (the feature's `vehicleIdentifier` in the non-changeable-fields body is an input the API must ignore, so it is left as written); `cancelledAt` is `status_changed_at` of the `CANCELLED` row; `voidIfHeld` is `Deposits.requestRelease(tripId, BOOKING_CANCELLED)`; `excludingBookingId` is `excludeBookingId`.
- A plain deactivated token gets 403 `ACCESS_DENIED`; 409 `ACCOUNT_DEACTIVATED` only in the race with a deactivation in flight. The scenarios tagged for the deactivated account are already `@pending`; check their status at re-approval.
- `MAX_DURATION` is 422 with `fields[{field:"durationMinutes"}]` (F-9 resolved for this code; the horizon stays 422 `VALIDATION_FAILED`; XD-14 amendment pending). Scenarios accepting "409 or 422" for `MAX_DURATION` can be narrowed at re-approval.

**Oracle needs re-approval (official-text correction).** Applied, see rows TD-05 to TD-09 in "Corrections after review" below: time-only conflicts now expect `OVERLAP`, tagged `@pending_po`. Xray WW-111, WW-112 and WW-114 still say `VEHICLE_UNAVAILABLE` and need a QA correction. Owner: QA, with PO (Q18).

## Corrections after review (independent test-design review, 2026-12-13)

Each item proves a contradiction with the official text or a syntax error; the original line is kept here so QA can diff.

| Finding | What changed | Original line | Why / source |
| --- | --- | --- | --- |
| TD-02 | Four `Or ...` steps (lines 89, 97, 260, 423 of the original) became one step `Then either X or Y` | `Or the response is 409 and ...` as a separate step | `Or` is not a Gherkin keyword; the file did not parse. Same form as the existing step in the concurrency section. Parse now OK (gherkin 43.0.0). |
| TD-03 | Scenario "no vehicle fits": expected code `OVERLAP` | `Then the response is 409 with code VEHICLE_UNAVAILABLE` (line 359) | Both candidates (joao holds both E-bikes at 16:00) fail only on time; BR1 gives `OVERLAP` when a candidate's only failing rule is time. The old note kept `VEHICLE_UNAVAILABLE` for line 359 wrongly. |
| TD-04 | Tag `@contract_proposal` added; steps assert status 409 (and detail / trip id where the AC says so); the code moved to a comment | `409 with code BOOKING_IN_PROGRESS` (448, 462, 469), `BOOKING_RELEASED` (488), `BOOKING_CANCELLED`/`BOOKING_RELEASED` outline (382-383), `BOOKING_WINDOW_OPEN` (389), `BOOKING_VERSION_CONFLICT` (403), `409 ACTIVE_TRIP` (755) | None of these codes is in the Product Specification or Jira (`ACTIVE_TRIP` only in the XD-14 proposal). The AC3 text asks only that the user be told to end the trip (F-6). The same codes remain in concurrency scenarios and `concurrency-and-isolation.md` as proposals; QA to align at re-approval. |
| TD-18 | B1 pinned to its own vehicle in "the turnaround buffer is not counted for quota"; PICT rule 3 now accepts either applicable refusal | B1 had no vehicle, joao's booking had no vehicle | Without the pin the scenario gave 200 only on a vehicle other than joao's. Rule 6 says the check order is only a proposal. |
| TD-05 | Buffer boundary outline (rows 10:09, 09:30, 08:00): expected code `OVERLAP` | `| 2026-12-15T10:09:00Z | 409 with code VEHICLE_UNAVAILABLE | ... |` (feature lines 180, 182, 183) | BR1 official text: refusal because of time only is `OVERLAP`; WW-31 REST contract and WW-30 agree. Tag `@pending_po`. Needs re-approval by QA. |
| TD-06 | Buffer before a following booking, row 111: `OVERLAP` | `| 111      | 409 with code VEHICLE_UNAVAILABLE |` (line 196) | BR1 official text: refusal because of time only is `OVERLAP`; WW-31 REST contract and WW-30 agree. Tag `@pending_po`. Needs re-approval by QA. |
| TD-07 | Refusal changes nothing, incl. the version: `OVERLAP` | `Then the response is 409 with code VEHICLE_UNAVAILABLE` (line 205) | BR1 official text: refusal because of time only is `OVERLAP`; WW-31 REST contract and WW-30 agree. Tag `@pending_po`. Needs re-approval by QA. |
| TD-08 | Swap never uses another organization, hub or type (single vehicle time-blocked): `OVERLAP` | `Then the response is 409 with code VEHICLE_UNAVAILABLE and "B1" is unchanged` (line 371) | BR1 official text: refusal because of time only is `OVERLAP`; WW-31 REST contract and WW-30 agree. Tag `@pending_po`. Needs re-approval by QA. |
| TD-09 | Concurrency C2 and C4 (feature lines 629, 637, `concurrency-and-isolation.md`), `oracle-matrix.md` BR1/BR22 row, `change-matrix.pict` rule 5: `OVERLAP` | `... refused with VEHICLE_UNAVAILABLE or QUOTA_EXCEEDED` (629); `... the other is refused with VEHICLE_UNAVAILABLE` (637); `409 VEHICLE_UNAVAILABLE / 200` (matrix); `(VEHICLE_UNAVAILABLE)` (pict) | BR1 official text: refusal because of time only is `OVERLAP`; WW-31 REST contract and WW-30 agree. Tag `@pending_po`. Needs re-approval by QA. |

Other edits: status line `Draft / Pending independent approval` added as first line of the feature and the `.pict`; tag `@contract_proposal` documented in the feature header.
