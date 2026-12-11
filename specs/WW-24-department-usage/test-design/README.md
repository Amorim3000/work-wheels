> Status: independent test design, 2026-12-11. Not executed, not approved. Nothing here changes the requirements.

# WW-24 — Independent test design

Designed by an independent agent in the QA role, before any implementation, from the requirements only. Oracles are hand-counted from the worked examples E1–E8 and the test-strategy fixture (clock 2026-12-07T10:00Z, buffer 10 min, no-show 15 min).

| File | What |
| --- | --- |
| [WW-24-department-usage.feature](WW-24-department-usage.feature) | 30 Cucumber scenarios (outlines counted once) for AC1–AC5 and the decided rules |
| [concurrency-and-isolation.md](concurrency-and-isolation.md) | 9 concurrency cases, 10 tenant-isolation cases, technique and invariants |
| [../traceability.md](../traceability.md) | AC → scenarios → proposed Xray Test table (section "Test design 2026-12-11") |

The feature stays under `specs/` as a design; at implementation it moves to `app/backend/src/test/resources/features/reporting/` with real `@TEST_` keys and `@wip` on unimplemented scenarios.

## Derivation sources

- `spec.md` (clarifications, E1–E8, edge cases, FR-001…FR-015, SC-001…SC-005), `contracts/department-usage-api.md`, `data-model.md` (invariants), `test-strategy.md` (shared fixture, cross-check with WW-30).
- Register `review-decisions-i4.md`: XD-07, XD-08, XD-14, XD-16, XD-19, XD-22, story items PO-24-1…PO-24-4, and the PR answers of 2026-12-09/10 (reporting module of WW-26).
- `product-baseline.md` BR2, BR17, BR19, BR21, BR22, SLO5; ADR 0012 (Recovered trip closure), ADR 0013 ("unavailable, never 0").

## Scenario counts per criterion

| AC | Scenarios | `@pending_po` | `@phase2` | Notes |
| --- | ---: | ---: | ---: | --- |
| AC1 current usage next to quota | 10 | 2 (XD-22/PO-24-1, XD-07) | 1 | E4 scenario shared with AC3 |
| AC2 historical usage, period stated | 9 | 5 (PO-24-2 ×3, PO-24-3 ×2; XD-19 inside the E6 scenario) | 5 | AC2 has **no approved numeric oracle** (finding F-01) |
| AC3 full quota highlighted | 3 | 2 (PO-24-4, XD-07) | 0 | Text + icon is checked by Playwright + axe, not by Cucumber |
| AC4 no bookings shows 0 and quota | 4 | 0 | 0 | Includes "unavailable, never 0" (FR-014) |
| AC5 only my organization, also through the API | 5 | 0 | 1 | Includes roles and read-only |
| **Total (unique)** | **30** | **8** | **7** | |

Phase 1 (WW-22, WW-23, WW-30) can run 23 scenarios; 7 wait for phase 2 (WW-87, WW-88). Several also need WW-13, WW-23 changes or WW-31 (tagged).

## How pending PO items are written

`@pending_po` scenarios execute only what the official rule fixes and keep the proposal in `# PROPOSAL:` comments. For current usage the official rule is BR2 read literally (a booking counts over its planned half-open interval), which gives concrete numbers: in the A-Late fixture the official usage is **1** (b13, planned 09:00–11:00 but returned at 09:45) and the proposed usage under XD-22 is **0**. For E4 the official assertions are usage 4 and configured quota 5; the effective quota 4 / FULL is XD-07. Labels Below, Over and No capacity are PO-24-4; the only official state is Full (Jira AC3), so the outline asserts "is not FULL" for the other rows.

## Genuine open questions

1. **Historical measure** (PO-24-2): until the PO accepts vehicle-hours plus completed trips, AC2 can only be checked for "a separate section per department with the period stated".
2. **Is "Unavailable" a quota state or a section status?** PO-24-4 lists it with the states; FR-005 has four states and FR-014 makes unavailability a section flag. The design follows FR-014.
3. **How the "source unavailable" case is induced** in an acceptance test: it needs a test seam that makes `booking.api` (or the trip source) fail; no seam is described.
4. **Organization C fixture**: E4 needs a deallocation of idle vehicles (WW-13 or WW-91 XD-12 removal); which story's operation the fixture uses is open.

## Findings (untestable, ambiguous or contradictory)

| # | Kind | Where | Finding | Effect on the tests |
| --- | --- | --- | --- | --- |
| F-01 | Untestable until PO decision | `spec.md:42-43`, `spec.md:177-178` (FR-008, FR-009) | The whole historical measure is "Pending PO approval (PO-24-2)", so AC2 has no approved numeric oracle: E6, E7 and the boundary numbers are proposals | AC2 numbers kept in `# PROPOSAL:` lines; AC2 cannot be marked passing on numbers before the PO answers |
| F-02 | Inconsistency | `spec.md:45`, `spec.md:179` vs register "Story-level items" PO-24-3 | The spec says only the zone and the default are pending; the register also puts "at most one year" under PO-24-3 | The one-year boundary is designed as a regular scenario (spec wording); flag for the PO |
| F-03 | Inconsistency | `spec.md:46`, `spec.md:174` (FR-005), `spec.md:183` (FR-014) | "Unavailable" is listed as a panel state but defined as a section flag | Tested as a section flag |
| F-04 | Provenance mismatch | `spec.md:40`, `spec.md:170` vs register XD-07 "Pending PO approval" | The spec labels effective vs configured quota a "Reviewer decision"; the register still has it pending | Treated as `@pending_po` (the stricter reading) |
| F-05 | Possible over-scoping of XD-19 | `spec.md:78` (Jira AC2 "completed trips"), register XD-19 | A Recovered trip is not a Completed trip by status, so Jira AC2's own wording may already exclude it from the completed-trip count; XD-19 is then only needed for vehicle-hours | Noted; no extra scenario |
| F-06 | Dependency gap | `spec.md:218` | `department` has no RLS today (V7 covers vehicle tables only); the RLS isolation case I6 cannot pass until WW-22 adds it | I6 waits for WW-22 |
| F-07 | Not acceptance-testable in Cucumber | `spec.md:174` (FR-005, WCAG 1.4.1), `spec.md:184` (FR-015) | "Highlighted with text and an icon" is visual (Playwright + axe); SLO5 p95 is a k6 target ("SHOULD") | Cucumber asserts the API `state`; UI and k6 are out of this file |
| F-08 | Minor contract difference | `contracts/department-usage-api.md:54` vs register XD-14 | The contract gives 401 a `code` (`UNAUTHENTICATED`); XD-14 and the other specs leave 401 to the security layer without a code | I1 asserts the status only |
| F-09 | Snapshot consistency left to code review | `test-strategy.md:126` | REPEATABLE READ consistency is "checked by code review, not a timing test" | Q3/Q4 add a deterministic latch-based test |
| F-10 | Fixture dependency on pending XD-07 | `spec.md:100` (E5) | General's quota 0 comes from XD-07's "initial quota = allocated vehicles at creation" (pending); the scenario sets quota 0 directly, so it holds either way | — |

## What waits for dependencies

| Dependency | What waits |
| --- | --- |
| WW-22 (departments, RLS on `department`, transfers) | Every scenario; BR19 transfer; I6 |
| WW-23 (configured and effective quota) | Every scenario; quota lowered (E3); Q4 |
| WW-30 (bookings, shared BR2 predicate in `booking.api`, stored department) | Every phase-1 scenario; cross-check with `QUOTA_EXCEEDED`; Q1, Q2 |
| WW-31 (cancellation, extension) | Extension scenario; cross-check cancel step; Q3 |
| WW-13 (allocation changes) | E4 (`@pending_po` XD-07); Q6 |
| WW-87, WW-88 (actual trip start/end, final status) | All `@phase2` scenarios; A-Late early/late returns; Q7 |
| WW-118 | Not needed: Recovered trips are excluded (XD-19) |
| WW-84 (performance setup) | Q8 / SLO5 measurement |
