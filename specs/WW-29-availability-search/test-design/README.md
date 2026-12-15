> Status: Draft / Pending independent approval. Designed only: nothing here was implemented, executed, approved or imported to Xray. Independent test designer, 2026-12-13. Not written or approved by Afonso Amorim.

# WW-29 test design (search available vehicles by hub, type and time)

| File | Content |
|---|---|
| [features/WW-29-availability-search.feature](features/WW-29-availability-search.feature) | AC1 to AC6, battery now/future, validation, isolation, access, advisory nature |
| [features/WW-29-inventory-endpoint-unchanged.feature](features/WW-29-inventory-endpoint-unchanged.feature) | no silent change of `GET /api/v1/vehicles` (golden master against main 20e7711) |
| [features/WW-29-search-booking-agreement.feature](features/WW-29-search-booking-agreement.feature) | agreement between search and the booking-time check; consistency, advisory only |
| [oracle-matrix.md](oracle-matrix.md) | requirement, AC, scenario, Xray Test, level, data, oracle, result |
| [concurrency-and-isolation.md](concurrency-and-isolation.md) | 12 concurrency/failure cases, 11 isolation cases, jqwik properties, metamorphic relations, stateful sketch, PIT targets |
| [availability.pict](availability.pict) | PICT model with the independent oracle |
| [performance-slo2-design.md](performance-slo2-design.md) | SLO2 design (60 vehicles, 10 000 bookings, 50 users, p95 < 300 ms), design only |

## Independence statement
Read: Jira WW-29 and the umbrella WW-44 (read 2026-12-13), the live Product Specification and Quality Manual, the decisions of PR #80 (D-xx) and PR #102 (XD-xx), the worktree `spec.md` and the two public contracts in `contracts/`, existing test conventions (`vehicle-registration.feature`, Francisco's test-design folders for shape). Not read: plan.md, research.md, data-model.md, test-strategy.md, tasks.md, quickstart.md, handoff.md, review-questions.md, other stories' plans, any production code. Expected results come from Jira ACs, business rules (BR1-BR5, BR17, BR20, BR22, BR26), SLO2/SLO3, decisions D-02, XD-14, XD-16 and the contracts. spec.md is itself a derived document: where its text goes beyond Jira or the Product Specification (quota, battery filter for now, alternatives limits, route, roles), the scenario is tagged `@pending_po` or `@pending_afonso`.

## Method
Gherkin per acceptance criterion with concrete times and counts; boundary-value and equivalence-class outlines; a golden-master check for the inventory route; an agreement test that runs the same state through search and booking; PICT pairwise/3-way with an independent oracle; jqwik properties and metamorphic relations; a stateful sketch; PIT targets by rule; SLO2 design.
Gherkin syntax & consolidation: validated with `io.cucumber:gherkin:43.0.0` (3 files, 74 scenarios, 160 pickles, 0 parse errors). Audit note (2026-12-13): 9 redundant scenarios (`L0130`, `L0191`, `L0202`, `L0215`, `L0253`, `L0479`, `L0501`, `L0543`, `L0613`) + 13 bloat pickles are flagged for consolidation with `WW-30` (target 65 scenarios / 134 pickles) upon QA sign-off. Steps are new vocabulary (the existing steps cover only the vehicle inventory); the step definitions are an implementation task.

## Coverage (scenarios / example rows)
| AC | Scenarios | Rows | Notes |
|---|---|---|---|
| AC1 | 15 | 32 | filter conditions, overlap by status, quota (pending PO), ranking, battery now vs future |
| AC2 | 5 | 13 | 11:09/11:10, 40/41 minutes, stored-buffer question, quota excludes buffer |
| AC3 | 5 | 13 | 49/50/51 s, never reported, two clocks, now + stale, telemetry failure (pending PO scope) |
| AC4 | 8 | 8 | next free start, gap too short, horizon, other hubs, quota cause, nothing created |
| AC5 | 13 | 41 | duration, start, malformed values, hub/type, all errors together, order 422 before 404 |
| AC6 | 10 | 14 | 404 equality, same identifiers in two orgs, alternatives leak, RLS, role matrix, department |
| Advisory (no AC) | 3 | 3 | no-store, no write, repeatable, extra parameters |
| Inventory unchanged | 6 | 15 | golden master |
| Agreement and advisory concurrency | 9 | 21 | iff property, ranking, next free start, stale advice, no half-seen booking |
| Total | 74 | 160 | |

Page (FR-019, SC-005): Playwright with axe, no scenario written in Gherkin because there is no existing page convention. Design: form with hub, type, start (now or date-time), duration; submit with invalid input shows an error in text beside each wrong field and announced to assistive technology (axe: no critical or serious violations); empty state shows the reason and offers to repeat the search at the suggested start or hub; battery unknown text; a visible statement that the result is not a reservation; search plus booking reachable in at most three screens (SLO8); keyboard-only operation. Xray Test: TBD-new-split-of-WW-44-E2E.

## Status
| Item | designed | implemented | executed | approved | imported-to-Xray |
|---|---|---|---|---|---|
| all documents and scenarios above | yes | no | no | no | no |

## Umbrella Test to split
WW-44 (AT-US09) has no atomic Tests and no scenario for AC3 or AC4. Proposed split (new keys are created by QA; placeholders in the tags): **-AC1**, **-AC2**, **-AC3**, **-AC4**, **-AC5**, **-AC6** (one per Jira criterion), plus **-INVENTORY** (no silent change), **-ADVISORY** (no-store, no write, stale advice), **-AGREEMENT** (search/booking), **-E2E** (page and axe), **-PERF** (SLO2). WW-44's own scenario 2 (adjacent 11:00 accepted) is outdated and must not be reused as an oracle (see oracle-matrix.md). Existing keys WW-108 to WW-115 are WW-30's and are only cross-referenced.

## Findings
| # | Finding | Effect |
|---|---|---|
| F-01 | **SLO2 route**: the official SLO names `GET /api/v1/vehicles` with hub/type/start/duration, which Jira forbids changing and which ignores them. spec.md proposes `GET /api/v1/availability`. | PO must reword SLO2 or the route; the perf test and all `When` steps are written for the proposed route and must be rebound. Changes the SPEC/official text. |
| F-02 | **Quota is not in Jira AC1** but spec.md adds it (RQ-04), together with `QUOTA_EXCEEDED` as a reason, and "no other hub when quota blocks". | Scenarios tagged `@pending_po`; if rejected, the agreement test must allow search listing while booking refuses with QUOTA_EXCEEDED. |
| F-03 | **AC3 versus P-3 (PR #80) and BR5**: stale display may move to WW-27 (out of I4); D-02 defines only trip start. Spec treats it as in scope for a flag. With "now" not listing stale vehicles the flag is visible only for future starts. | All AC3 `@pending_po`. The Jira text "Open decisions: D-02" is stale. |
| F-04 | **Spec internal conflict on turnaround change** (US2.3 vs FR-006): after 10 -> 15 minutes, US2.3 expects 11:10 refused, FR-006 says the earlier booking's own stored buffer governs (then 11:10 is listed). Depends on XD-09 (pending). | Scenario has two outcome columns, `@pending_po`; spec.md must pick one. |
| F-05 | **AC5 "end before start"**: the request has start and duration only. | Mapped to non-positive duration (`@pending_afonso`, RQ-06). The Jira wording should be changed. |
| F-06 | **WW-44 scenario 5** says "using its department identifier"; the request has no department parameter, the department comes from the caller. | The AC6 test is on the hub id plus an ignored extra parameter. Reword. |
| F-07 | **Failure behaviour**: contract section 3.2 says an exception from the eligibility read means "not eligible", section 5 says any exception is a technical error. | concurrency case C-10 asserts only "nothing listed, nothing written"; status needs a decision. |
| F-08 | **"Now" is undefined**: BR4 says the battery is checked "only for now"; a start one minute ahead is neither. | One scenario pins only the equal instant; boundary for "now" is `@pending_po`. |
| F-09 | **Stale limit**: BR5 says five publish intervals; spec.md says 50 seconds, which needs a 10-second interval not found in the sources I read. | Tests use "the stale limit" and 49/50/51 s; if the interval differs the table moves. Equal-to-limit is fresh (BR5 "older than"). |
| F-10 | **Past start**: RQ-16 (a few seconds in the past) undecided; any past instant is refused in the proposal. | Boundary scenarios fix the clock; the "slightly past" case is not asserted. |
| F-11 | **Error code for too-long duration**: MAX_DURATION (WW-30, Test WW-109) or VALIDATION_FAILED (RQ-07). | Scenario asserts shape and field, not the code. |
| F-12 | **Alternatives limits and ordering** (20 candidates, 3 hubs, distance order) are engineering proposals; only "next free time or another hub" is Jira. Also contract says candidate instants come from bookings; a start that is free but not at a booking boundary (e.g. an earlier hole) is not covered by the candidate rule. | Oracle P10 asserts soundness, and "the earliest passing within the candidate bound"; the unbounded "earliest" would differ. |
| F-13 | **Only vehicles parked at the hub now are candidates** (RQ-05): a vehicle on a trip that returns before tomorrow is never offered. | No test of return prediction; scenario kept out. |
| F-14 | **Role gate for the route** is a recommendation (RQ-10). Jira says "an employee". | Role matrix `@pending_po`. |
| F-15 | **Agreement property** ("accepted iff listed") is only valid without concurrency and if quota is in search (F-02). WW-30's own AC list does not state it. | Tests stay advisory-safe: only the no-double-booking invariant is asserted under concurrency. |

## Oracles needing human approval
Quota in search (F-02), battery filter for now and the flag scope (F-03), turnaround-after-rule-change (F-04), alternatives rules and limits (F-12), role gate (F-14), MAX_DURATION code (F-11), SLO2 route and the error-rate limit (F-01), the golden-master baseline for the inventory route (must be captured from main 20e7711 by QA before the WW-29 change).

## Findings left open

- Agreement scenarios must be conditioned on quota: with a full department quota `search` refuses and `assign` alone would not (it does not repeat the quota check), so the "iff" holds between `search` without the quota decision and `assign`, and separately between `search` with quota and `CreateBooking` (contract §6). Oracle design needs QA approval; no oracle was changed here.

## Changes after the cross-story review (2026-12-13)
Made by the spec author after review, not by the test designer; no oracle or expected outcome was edited. Review fixes TD-24 (PICT precedence wording, `RESERVED` marked pending), TD-26 (time-based items informational) and TD-22 (status line on the PICT model) are comment-level only.

| Change | Where |
|---|---|
| Local-only citations replaced by the original sources (Jira keys, PR #80, PR #102, Product Specification) | this README, `features/WW-29-availability-search.feature` header and the comment on the battery flag (now "spec US3.3, RQ-03") |
| Contract renames | none needed: the tests use neither `blocked`/`quota_range` nor the old tie-break wording. The tie-break note in `oracle-matrix.md` was reworded after the review (author edit, no oracle moved) and now cites WW-30's `VehicleSelector` (lowest identifier, then id); the ranking scenarios contain no exact tie, so no oracle moves |
| Oracles needing re-approval | none flipped by the cross-story rulings. Two can now be tightened by the approver: F-11 (a too-long duration is 422 `MAX_DURATION`, per BR3; XD-14 amendment pending, spec RQ-07) and F-07 (a failing eligibility read is a 500, a missing department is "not eligible"; contract section 5) |
| Placeholder spelling | `TBD-new-split-of-WW-44-<part>` in tags and the matrix means "TBD-new (split of WW-44)"; keys are created by QA |

### What each finding became in the spec
| Finding | Disposition |
|---|---|
| F-01 route/SLO2 | pending PO: spec RQ-01, RQ-13 |
| F-02 quota | pending PO: RQ-04 (agreement property relaxed if rejected, query contract section 6) |
| F-03 AC3 scope | pending PO: RQ-02, RQ-03 |
| F-04 buffer after a rule change | spec US2.3 now shows both outcomes; pending PO: RQ-23 (XD-09) |
| F-05 "end before start" | pending Afonso: RQ-06 |
| F-06 WW-44 scenario 5 | recorded in traceability.md |
| F-07 failure behaviour | applied: query contract 3.2 and section 5 now agree |
| F-08 "now" undefined | spec edge case Proposed, pending: RQ-22 |
| F-09 stale limit | pending: RQ-22 |
| F-10 past start | pending Afonso: RQ-16 |
| F-11 too-long duration code | applied: `MAX_DURATION` (BR3); XD-14 amendment pending: RQ-07 |
| F-12 alternatives candidates | applied: candidate instants now come from all bookings of the hub's candidates, not only the overlapping ones (query contract 3.7); limits pending PO: RQ-12 |
| F-13 vehicles on a trip | pending PO: RQ-05 |
| F-14 role gate | pending Francisco: RQ-10 |
| F-15 agreement under concurrency | applied: contract section 6 states "without concurrent change" and the quota condition |

## MVP eligibility correction (PO decision, PR #122, 2026-12-14)

The PO confirmed that the MVP has no per-department vehicle-type eligibility. The catalogue type and organization, hub, lifecycle, interval and quota rules remain effective. The two designed scenarios in the availability feature that formerly expected a known type to be withheld by the caller's department now expect it to be listed when every other rule passes. QA must validate the corrected oracles before creating the WW-44 split Tests. References elsewhere in this draft package to `eligibleTypes` or a department type restriction are superseded by this decision and must not be used as test expectations.
