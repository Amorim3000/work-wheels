> Status: Draft / Pending independent approval. Independent test design, 2026-12-13. Designed only: not executed, not approved, not imported to Xray. Nothing here changes a requirement.

# WW-88 — Independent test design

## Current decision reconciliation — 2026-12-17

Published PO decisions in PRs #126 and #115 resolve several pending labels retained in this original independent design: XD-05 keeps physical capacity hard; XD-19 excludes recovered trips; XD-22 shortens only `quota_end`; Q88-1 selects the grace end for the final warning; Q88-3 accepts an overdue return and releases the deposit; Q88-5 treats any blocking fault code as blocking even without a ticket; Q88-11 retains P-2b; PR #80 Q2/Q3 preserve the overdue cap and one-extension rule; T043 follows PO-24-2. The corresponding feature and oracle expectations have been synchronized. Remaining `@pending_po` tags refer to unresolved questions only. These updates do not constitute independent QA approval or Xray execution.

Designed before any implementation, from requirements and public contracts only. Expected values come from the Jira criteria, the Product Specification rules and the approved or pending decisions, never from an algorithm.

| File | What |
| --- | --- |
| [features/WW-88-end-use.feature](features/WW-88-end-use.feature) | 78 scenarios (outlines counted once, 45 example rows = 112 pickles) for AC1-AC6, the hand-off and isolation |
| [oracle-matrix.md](oracle-matrix.md) | requirement -> AC -> scenario -> Xray -> level -> data -> oracle -> expected result |
| [concurrency-and-isolation.md](concurrency-and-isolation.md) | race, failure-injection and isolation designs; ArchUnit and contract-level check for "capacity rule not re-implemented"; jqwik properties; metamorphic and model-based sketches; PIT targets |
| [return-matrix.pict](return-matrix.pict) | PICT model for the return outcome matrix and its expected-outcome rule |

## Independence statement

Read: Product Specification (live document, read 2026-12-13), Quality Manual (rules only), Jira WW-88 and the Xray Tests of its links (read 2026-12-13), the decisions of PR #80 and PR #102, this story's `spec.md` and `contracts/` (public), the shape of Francisco's WW-33 test design.
Not read: `plan.md`, `research.md`, `data-model.md`, `test-strategy.md`, `tasks.md`, `quickstart.md`, `handoff.md`, `review-questions.md`, `traceability.md`, `checklists/` of this story, other stories' plans. No code was read or run.
Caveat: `contracts/` is written by the spec author. Where a contract proposes a code, field or number that no official source fixes (error codes, `returnBy` formula, `alternatives` ordering) the scenario says so and the oracle is flagged for human approval below.
Gherkin syntax & consolidation: parsed with `io.cucumber:gherkin:43.0.0` (1 file, 78 scenarios, 112 pickles, 0 parse errors). Audit note (2026-12-13): 5 scenarios (`L0366` ArchUnit -> `ArchitectureTest`, `L0488` 10x duplica `L0480`, `L0654`, `L0716` WW-118, `L0730` WW-24) are flagged for consolidation (target 73 scenarios / 107 pickles) upon QA sign-off; split `@TEST_TBD-new-split-of-WW-95` into 5+ distinct AC tags before Xray import.

## Method

Scenario per Jira criterion with boundary and negative cases; one fixed fixture (hubs North 5/5, South 3/4, Central 1/4, East 2/6, West 3/3, Far 0/10, Org-B hub) so every count is computed from the fixture. Concurrency and failure cases are separate designs with invariants asserted on committed data. Capacity rule independence is tested at three levels: behaviour with stubs, ArchUnit, mutation targets.

## Coverage per Jira acceptance criterion

| AC | Scenarios | `@pending_po` | `@pending_afonso` | Notes |
| --- | ---: | ---: | ---: | --- |
| AC1 completes, places, releases (incl. maintenance, effective capacity, hand-off, reports) | 16 | 0 | 0 | PO decisions Q88-5, XD-22 and XD-19 incorporated; independent oracle approval remains pending |
| AC2 full hub, extension once, alternatives | 14 | 0 | 2 | PO decisions P-2b, XD-05, PR #80 Q2 incorporated; tie order, empty list |
| AC3 last-slot concurrency | 11 | 0 | 0 | 4 `@concurrency` (+1 in AC5), 3 `@contract` |
| AC4 unknown / other-org hub, access | 9 | 0 | 0 | 4 `@isolation` |
| AC5 twice, deposit, provider, restart | 17 | 0 | 2 | Q88-3 decision incorporated; Q88-2, Q88-6 |
| AC6 warnings | 11 | 0 | 0 | Q88-9 decided (PR #126) and implemented; 1 `@e2e` |
| Total | 78 | 0 | 4 | |

Requested topics -> where: hub of own organization only AC4; effective capacity AC1 outline; last slot AC3; return during capacity change AC3 (two); return vs relocation AC3 (two); blocking vs cosmetic AC1 outline (BR18); maintenance preserved AC1; currentHub AC1; completion once AC5; release once and provider failure AC5; full hub AC2; extension once AC2; alternative AC2; warnings AC6; overdue hand-off hand-off block; double return, restart, isolation, provider failure AC5/isolation.

## FINDINGS

Findings that change or question the SPEC are marked **[SPEC]**.

1. **Umbrella WW-95 must be split.** It covers 5 items; AC4 (unknown or other-organization hub), AC6 (warnings) and the maintenance branch of AC1 have no Test. Item 3 ("no hub with space is prevented by BR23") is a rationale, not a scenario: it is covered only as the guard scenario "every other hub is full" (`@pending_afonso`). Proposed new Tests, all `TBD-new-split-of-WW-95`: AC1 maintenance/BR18; AC1 effective capacity and hand-off; AC4; AC6; AC5 provider failure and restart (item 5 only covers idempotency). Title still says "overtime charge", which belongs to WW-122.
2. **[SPEC] AC4 has no error code in any official source.** "Refused" is the requirement. The `404 HUB_NOT_FOUND` identical for unknown and other-organization hubs follows ADR 0016 and XD-14 (a proposal), plus the WW-105 precedent. Scenarios assert 404 + `HUB_NOT_FOUND` + identical bodies; a conforming alternative (409, 422) would fail them. Needs approval. The malformed id is 422 `VALIDATION_FAILED` as the contract says (QA review 2026-12-18; the oracle said 404).
3. **[SPEC] AC2 vs BR23.** AC2 shows "the nearest hub with space", BR23/D-07 guarantee a free place exists. The empty `alternatives` list is therefore a state the system should never reach; its representation is unspecified. Scenario `@pending_afonso`.
4. **Return-by arithmetic when the grace has already elapsed (P-2, AC2).** PO decision PR #126 retains P-2b: `planned end + grace + 15 min`, even if already in the past. This is now the executable oracle; independent QA approval remains separate.
5. **"return by HH:MM" (AC6):** PO decision PR #126 selects the end of grace (ADR 0012); first warning reports the planned end. The scenario now asserts that value. Display time zone still needs an independent QA oracle.
6. **Reminders every 15 minutes in overtime** are in BR13 but not in AC6 (Q88-9). PO decision PR #126 (2026-12-17): in-app reminders every 15 minutes, no push or e-mail; implemented and tested (`@Q88-9` scenario in `trip-end.feature`). WW-118 owns overtime charges.
7. **Deposit release vs capture.** AC1/BR12 release at return; BR25/BR12 capture when the operator closes after recovery; WW-118 AC4 keeps the deposit. PO decision PR #126 permits an OVERDUE return and releases the deposit. PR #80 Q2/Q3 retain the overdue cap and allow at most one full-hub extension per trip.
8. **XD-05 (exceptional capacity)** is resolved by the published PO decision; the hard physical limit remains. XD-22 is resolved: `quota_end` shrinks at early return while `blocked_until` remains unchanged.
9. **Stale or old blocking fault at return (BR18, §3.2.5).** PO decision PR #126: a blocking code without a ticket still blocks return; the test expects parking in maintenance.
10. **Provider failure net single release.** The Product Spec says release must never duplicate (BR14, SLO7) and a gateway failure leaves the ledger pending (UC4); tests assert "one idempotency key, net one release at the provider" which holds for any retry design. The idempotency key shape `trip + kind` (D-08) is used only to state the expectation, not to inspect storage.
11. **Repeat with another hub (Q88-2)** and **no hold found (Q88-6)** are engineering gaps: only invariants asserted (`@pending_afonso`).
12. **Last-slot concurrency also crosses stories**: a return and a relocation (WW-33) or a capacity change (WW-105) race on the same place. BR11 is global, so these are in this design even though two of the three actors are other stories' code. They need WW-33 and WW-105 present.
13. **Definition of "occupancy"** differs in Product Spec history (D-05: only vehicles whose current hub is the hub). Every count in the fixture uses D-05. If the in-transit relocation vehicle is counted differently in WW-33 the AC3 relocation scenario must be re-derived.
14. **Time zone of "HH:MM"** is not stated anywhere; the e2e and AC6 scenarios assume the organization's zone.
15. **No acceptance criterion for the time warning delivery channel**: the MVP shows warnings in the app only (BR13, ADR 0017). Delivery on the screen is only covered by the one `@e2e` scenario; polling interval is not an oracle.

## Oracles needing human approval

Error codes and statuses for AC4/AC2/AC5 (finding 2); the `returnBy` formula and the `alternatives` rule "nearest = straight-line distance, at most 3" (the Jira text only says nearest and deterministic: the distance metric and the limit 3 are the spec's choice); the exact warning times (-5 minutes, boundary inclusive); the 5-second reassignment bound after a return into maintenance (an invented timing, replace with the real SLO); the 2-second bound for a slow provider (SC-005 gives only "not delayed"); the 50 and 20 round counts.

## Changes after the cross-story review

Citations and pending tags only; no oracle or expected outcome was edited. Review fixes of 2026-12-13 (TD-05, TD-22, TD-25): the two AC4 rows for trips in `STARTING` and `START_FAILED` and the extended return-by scenario now carry pending tags; the status line was added to the feature, the PICT model and this file.

- Local-only sources removed from the "Read" list and from `features/WW-88-end-use.feature:10`; replaced by the original sources above.
- Local digest ids replaced by the original sources: the overdue-at-full-hub id by "PR #80 review question Q2" (feature header and scenario title, oracle matrix, PICT model), the hand-off id by "Jira WW-88/WW-118 scope, P-1".
- Contract identifiers: none renamed (the feature file names no code, method or enum that the rulings changed). The contracts now say 409 `VEHICLE_BUSY`, 503 `BOOKING_BUSY`, `requestRelease` through `onTripEnded`, `TransitionOutcome {TRANSITIONED, UNCHANGED, NOT_ACTIVE}`, `quota_end`-only shrink.
- **Oracle needs independent QA approval:** `features/WW-88-end-use.feature` XD-22 scenario. Its executable steps verify the PO decision that only `quota_end` shrinks; `blocked_until` stays unchanged.
- Findings mapped to the spec: 2 (AC4 code) and 14 (time zone of HH:MM) remain oracle approval topics; 3 (empty alternatives) remains an implementation fallback; 4 (`returnBy` after the grace) and the free extension rule follow PR #126; 5 is decided except for timezone, 7, 9, 11 map to published decisions; 6 (reminders) remains open; 8 maps to XD-05 and XD-22 decisions; 10, 15 need no spec change; 12, 13 map to Q88-12; 1 maps to `traceability.md` (WW-95 split).

## Status

| Item | designed | implemented | executed | approved | imported-to-Xray |
| --- | --- | --- | --- | --- | --- |
| Feature file, oracle matrix, concurrency design, PICT model | yes | no | no | no | no |
