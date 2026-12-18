> Status: Draft / Pending independent QA approval. The Gherkin package remains design input; generated PICT vectors and selected jqwik, API, inventory and accessibility tests now execute locally. Actual results are listed in [the results index](results/README.md) and the [handoff](../handoff.md). No QA approval or Xray import is claimed. Independent test designer, 2026-12-13; implementation evidence added 2026-12-16.

# WW-29 test design (search available vehicles by hub, type and time)

| File | Content |
|---|---|
| [features/WW-29-availability-search.feature](features/WW-29-availability-search.feature) | AC1 to AC6, battery now/future, validation, isolation, access, advisory nature |
| [features/WW-29-inventory-endpoint-unchanged.feature](features/WW-29-inventory-endpoint-unchanged.feature) | no silent change of `GET /api/v1/vehicles` (golden master against main 20e7711) |
| [features/WW-29-search-booking-agreement.feature](features/WW-29-search-booking-agreement.feature) | agreement between search and the booking-time check; consistency, advisory only |
| [oracle-matrix.md](oracle-matrix.md) | requirement, AC, scenario, Xray Test, level, data, oracle, result |
| [concurrency-and-isolation.md](concurrency-and-isolation.md) | 12 concurrency/failure cases, 11 isolation cases, jqwik properties, metamorphic relations, stateful sketch, PIT targets |
| [pict/](pict/) | two PICT models (valid states; one fault per row) and the coverage check |
| [performance-slo2-design.md](performance-slo2-design.md) | SLO2 design (60 vehicles, 10 000 bookings, 50 users, p95 < 300 ms), design only |

## Independence statement
Read: Jira WW-29 and the umbrella WW-44 (read 2026-12-13), the live Product Specification and Quality Manual, the decisions of PR #80 (D-xx) and PR #102 (XD-xx), the worktree `spec.md` and the two public contracts in `contracts/`, existing test conventions (`vehicle-registration.feature`, Francisco's test-design folders for shape). Not read: plan.md, research.md, data-model.md, test-strategy.md, tasks.md, quickstart.md, handoff.md, review-questions.md, other stories' plans, any production code. Expected results come from Jira ACs, business rules (BR1-BR5, BR17, BR20, BR22, BR26), SLO2/SLO3, decisions D-02, XD-14, XD-16 and the contracts. spec.md is itself a derived document: where its text goes beyond Jira or the Product Specification (quota, battery filter for now, alternatives limits, route, roles), the scenario is tagged `@pending_po` or `@pending_afonso`.

## Method
Gherkin per acceptance criterion with concrete times and counts; boundary-value and equivalence-class outlines; a golden-master check for the inventory route; an agreement test that runs the same state through search and booking; PICT pairwise/3-way with an independent oracle; jqwik properties and metamorphic relations; a stateful sketch; PIT targets by rule; SLO2 design.
Gherkin syntax & consolidation: validated with `io.cucumber:gherkin:43.0.0` (3 files, 74 scenarios, 162 pickles, 0 parse errors). Audit note (2026-12-13): 9 redundant scenarios (`L0130`, `L0191`, `L0202`, `L0215`, `L0253`, `L0479`, `L0501`, `L0543`, `L0613`) + 13 bloat pickles are flagged for consolidation with `WW-30` (target 65 scenarios / 134 pickles) upon QA sign-off. Steps are new vocabulary (the existing steps cover only the vehicle inventory); `app/backend/src/test/resources/features/booking/availability.feature` holds the executable subset, one or more scenarios per criterion.

## Coverage (scenarios / example rows)
| AC | Scenarios | Rows | Notes |
|---|---|---|---|
| AC1 | 15 | 32 | filter conditions, overlap by status, PO-approved quota, ranking, battery now vs future |
| AC2 | 5 | 13 | 11:09/11:10, 40/41 minutes, stored-buffer question, quota excludes buffer |
| AC3 | 5 | 13 | 49/50/51 s, never reported, two clocks, now + stale (PO-approved scope), telemetry failure |
| AC4 | 8 | 8 | next free start, gap too short, horizon, other hubs, quota cause, nothing created |
| AC5 | 13 | 43 | duration, start, malformed values, hub/type, all errors together, order 422 before 404 |
| AC6 | 10 | 14 | 404 equality, same hub name in two orgs, alternatives leak, RLS, role matrix, department |
| Advisory (no AC) | 3 | 3 | no-store, no write, repeatable, extra parameters |
| Inventory unchanged | 6 | 15 | golden master recorded on `20e7711` (`InventoryGoldenMasterIT`) |
| Agreement and advisory concurrency | 9 | 21 | iff property, ranking, next free start, stale advice, no half-seen booking |
| Total | 74 | 162 | |

Page (FR-019, SC-005): Playwright with axe, no scenario written in Gherkin because there is no existing page convention. Design: form with hub, type, start (now or date-time), duration; submit with invalid input shows an error in text beside each wrong field and announced to assistive technology (axe: no critical or serious violations); empty state shows the reason and offers to repeat the search at the suggested start or hub; battery unknown text; a visible statement that the result is not a reservation; search plus booking reachable in at most three screens (SLO8); keyboard-only operation. Xray Test: TBD-new-split-of-WW-44-E2E.

## Status
| Item | designed | implemented | executed | approved | imported-to-Xray |
|---|---|---|---|---|---|
| Independent Gherkin design scenarios (74) | yes | no, as Gherkin | no, as Gherkin | pending QA | no |
| Acceptance criteria AC1 to AC6 and agreement, executable Cucumber | yes | yes | yes | pending QA | no |
| Concurrency, failure and isolation cases | yes | yes, see the table in [concurrency-and-isolation.md](concurrency-and-isolation.md) | yes | pending QA | no |
| PICT, two models | yes | yes | yes, as search and as booking, in memory and on PostgreSQL | pending QA | no |
| Properties P1 to P11 | yes | yes | yes | pending QA | no |
| Inventory golden master | yes | yes | yes, recorded on `20e7711` | pending QA | no |
| Page/E2E with axe | yes | yes | see [results](results/README.md) | pending QA | no |
| SLO2 workload | yes | yes | rehearsed locally only, see [performance](performance/README.md) | pending QA, WW-84 | no |

The 74 scenarios stay as design. Most of their rows run as JUnit tests against the same values; turning all of them into Gherkin waits for QA to approve the oracles and to choose the split, so that one set of steps is written once.

## Umbrella Test to split
WW-44 (AT-US09) has no atomic Tests and no scenario for AC3 or AC4. Proposed split (new keys are created by QA; placeholders in the tags): **-AC1**, **-AC2**, **-AC3**, **-AC4**, **-AC5**, **-AC6** (one per Jira criterion), plus **-INVENTORY** (no silent change), **-ADVISORY** (no-store, no write, stale advice), **-AGREEMENT** (search/booking), **-E2E** (page and axe), **-PERF** (SLO2). WW-44's own scenario 2 (adjacent 11:00 accepted) is outdated and must not be reused as an oracle (see oracle-matrix.md). Existing keys WW-108 to WW-115 are WW-30's and are only cross-referenced.

## Findings
| # | Finding | Effect |
|---|---|---|
| F-01 | **SLO2 route**: original product text named inventory; PO chose `GET /api/v1/availability` on PR #122. The product-owned baseline text still needs external synchronization. | Implementation, k6 step and local SLO text use `/availability`; product document owner must sync the official source. |
| F-02 | **Quota is not in Jira AC1** but spec.md adds it, together with `QUOTA_EXCEEDED` and no other-hub suggestion on quota failure. | PO approved this on PR #122 (RQ-04); tests execute the approved quota contract. Jira wording remains stale. |
| F-03 | **AC3 versus P-3 (PR #80) and BR5**: stale display is in scope as a flag; unknown/stale battery fails an immediate-start filter. | PO approved RQ-02/RQ-03 on PR #122. No department type eligibility exists in the MVP. |
| F-04 | **Spec internal conflict on turnaround change** (US2.3 vs FR-006): the earlier booking's own stored buffer governs the gap. | PO approved the frozen-at-acceptance rule (XD-09/RQ-23) on PR #122; the scenario must assert the stored buffer outcome. |
| F-05 | **AC5 "end before start"**: the request has start and duration only. | Mapped to non-positive duration (`AD-29-02`, pending PO validation). Correct the Jira wording. |
| F-06 | **WW-44 scenario 5** says "using its department identifier"; the request has no department parameter, the department comes from the caller. | The AC6 test is on the hub id plus an ignored extra parameter. Reword. |
| F-07 | **Failure behaviour**: contract section 3.2 says an exception from the eligibility read means "not eligible", section 5 says any exception is a technical error. | concurrency case C-10 asserts only "nothing listed, nothing written"; status needs a decision. |
| F-08 | **"Now" is undefined**: BR4 checks the battery only for now. | PO approved `now` as the literal request token on PR #122 (RQ-22). Changed on 2026-12-16: an instant equal to the clock is immediate too, other starts are at least 5 minutes ahead. |
| F-09 | **Stale limit**: the stale limit comes from the shared freshness policy. | PO approved the configured policy value (50 seconds in the current setup) and its boundary semantics on PR #122 (RQ-22). |
| F-10 | **Past start**: RQ-16 (a few seconds in the past) undecided; any past instant is refused in the proposal. | Boundary scenarios fix the clock; the "slightly past" case is not asserted. |
| F-11 | **Error code for too-long duration**: MAX_DURATION (BR3/WW-30 Test WW-109) or VALIDATION_FAILED (RQ-07). | `MAX_DURATION`, accepted by the PO on 2026-12-15 ([PR #102](https://github.com/Amorim3000/work-wheels/pull/102#issuecomment-7744043540)). QA validates the oracle. |
| F-12 | **Alternatives limits and ordering** (20 candidates, 3 hubs, distance order) are engineering proposals; only "next free time or another hub" is Jira. Candidate times come from candidate-vehicle bookings. | PO approved RQ-12 on PR #122; implementation and focused alternative assertions use the approved bounds. |
| F-13 | **Only vehicles parked at the hub now are candidates** (RQ-05): a vehicle on a trip that returns before tomorrow is never offered. | PO approved this MVP boundary on PR #122; no return prediction is performed. |
| F-14 | **Role gate for the route** is a recommendation (RQ-10). Jira says "an employee". | AD-29-04 provisionally allows only an active employee with a booking department; role matrix remains `@pending_po` for human validation. |
| F-15 | **Agreement property** ("accepted iff listed") is valid only without concurrent changes, with quota included in search. | Cross-story contract §6 and PO decisions condition agreement accordingly; concurrency only asserts no double-booking. |

## Oracles needing human approval
Still requiring external validation: role gate (F-14/RQ-10), error-rate target/SLO wording in the product-owned source (F-01/RQ-13), and the independent QA approval of the inventory characterization baseline. PO approvals for RQ-01/02/03/04/05/12/19/20/22/23, including no per-department type eligibility, are recorded on PR #122.

## Findings left open

- Agreement scenarios are conditioned on quota and the absence of concurrent changes: `assign` does not repeat the quota check, while `CreateBooking` does. The shared contract §6 expresses both comparisons. Independent QA approval remains pending.

## Changes after the cross-story review (2026-12-13)
Made by the spec author after review, not by the test designer; no oracle or expected outcome was edited. Review fixes TD-24 (PICT precedence wording, `RESERVED` marked pending), TD-26 (time-based items informational) and TD-22 (status line on the PICT model) are comment-level only.

| Change | Where |
|---|---|
| Local-only citations replaced by the original sources (Jira keys, PR #80, PR #102, Product Specification) | this README, `features/WW-29-availability-search.feature` header and the comment on the battery flag (now "spec US3.3, RQ-03") |
| Contract renames | none needed: the tests use neither `blocked`/`quota_range` nor the old tie-break wording. The tie-break note in `oracle-matrix.md` was reworded after the review (author edit, no oracle moved) and now cites WW-30's `VehicleSelector` (lowest identifier, then id); the ranking scenarios contain no exact tie, so no oracle moves |
| Oracles needing re-approval | none flipped by the cross-story rulings. Two can now be tightened by the approver: F-11 (a too-long duration is 422 `MAX_DURATION`, per BR3 and XD-14 as amended) and F-07 (a failing eligibility read is a 500, a missing department is "not eligible"; contract section 5) |
| Placeholder spelling | `TBD-new-split-of-WW-44-<part>` in tags and the matrix means "TBD-new (split of WW-44)"; keys are created by QA |

### What each finding became in the spec
| Finding | Disposition |
|---|---|
| F-01 route/SLO2 | route approved by PO in PR #122; product-owned SLO wording still needs synchronization |
| F-02 quota | approved by PO in PR #122 (RQ-04); conditional agreement in query contract section 6 |
| F-03 AC3 scope | approved by PO in PR #122 (RQ-02/RQ-03) |
| F-04 buffer after a rule change | approved by PO in PR #122 (RQ-23/XD-09): buffer frozen at acceptance |
| F-05 "end before start" | pending Afonso: RQ-06 |
| F-06 WW-44 scenario 5 | recorded in traceability.md |
| F-07 failure behaviour | applied: query contract 3.2 and section 5 now agree |
| F-08 "now" undefined | approved by PO in PR #122 (RQ-22), changed by the PO on 2026-12-16 (equal instant, 5 minutes) |
| F-09 stale limit | approved by PO in PR #122 (RQ-22): use shared freshness configuration |
| F-10 past start | pending Afonso: RQ-16 |
| F-11 too-long duration code | applied: `MAX_DURATION` (BR3); amendment of XD-14 accepted by the PO on 2026-12-15 ([PR #102](https://github.com/Amorim3000/work-wheels/pull/102#issuecomment-7744043540)) |
| F-12 alternatives candidates | approved by PO in PR #122 (RQ-12); candidate instants come from all bookings of the hub's candidates, not only overlapping ones (query contract 3.7) |
| F-13 vehicles on a trip | approved by PO in PR #122 (RQ-05): no return prediction in MVP |
| F-14 role gate | pending Francisco: RQ-10 |
| F-15 agreement under concurrency | applied: contract section 6 states "without concurrent change" and the quota condition |

## MVP eligibility correction (PO decision, PR #122, 2026-12-14)

The PO confirmed that the MVP has no per-department vehicle-type eligibility. The catalogue type and organization, hub, lifecycle, interval and quota rules remain effective. Scenarios formerly expecting a known type to be withheld by the caller's department now expect it to be listed when every other rule passes. QA must validate the corrected oracles before creating WW-44 split Tests. References elsewhere in this draft package to `eligibleTypes` or a department type restriction are superseded and must not be used as expectations.
