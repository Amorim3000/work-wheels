> Status: independent test design, 2026-12-11. Not executed, not approved. Nothing here changes the requirements.

# WW-91 — Independent test design

Designed by an independent agent in the QA role, before any implementation, from the requirements only. The oracles are the numbers and rules written in the requirements, never code (none exists for WW-91).

| File | What |
| --- | --- |
| [WW-91-vehicle-activation.feature](WW-91-vehicle-activation.feature) | 47 Cucumber scenarios (outlines counted once) for AC1–AC6 and the decided rules |
| [concurrency-and-isolation.md](concurrency-and-isolation.md) | 15 concurrency cases, 13 tenant-isolation cases, technique and invariants |
| [../traceability.md](../traceability.md) | AC → scenarios → proposed Xray Test table (section "Test design 2026-12-11") |

The feature file lives under `specs/` on purpose: it is a design. When implementation starts, it moves to `app/backend/src/test/resources/features/fleet/`, each `@TEST_pending` is replaced by the real key QA creates, and unimplemented scenarios carry `@wip` (QA Manual: excluded, reported skipped, never passed).

## Derivation sources

- `spec.md` (acceptance scenarios US1–US5, FR-001…FR-021, edge cases, SC-001…SC-007, lifecycle matrix).
- `data-model.md` (30-cell decision table, history columns and constraints), `contracts/vehicle-lifecycle-api.md` (C1 codes and check order), `contracts/fleet-api-vehicle-withdrawn.md` (C2), `contracts/fleet-api-lifecycle-history.md` (C3), `contracts/booking-api-reassignment.PROPOSED.md` (C4, behaviour only).
- Decision register `review-decisions-i4.md` (WW-153 branch): XD-02, XD-09, XD-11, XD-12 (PO decision 2026-12-09), XD-14, XD-15, XD-16, XD-17 (with the maintenance advisory lock), and "Answers received in the team PRs".
- `product-baseline.md`: BR1, BR2, BR4, BR17, BR18, BR19, BR20, BR21, BR22, BR23. ADR 0003, 0011, 0013.
- Step phrasing aligned with `features/fleet/vehicle-registration.feature` (main) and the WW-35 ticket features (`origin/WW-35-update-and-resolve-maintenance-tickets`, read only for wording).

## Scenario counts per criterion

| AC | Scenarios | of which `@pending_po` | of which `@po_confirmation` | Waits for |
| --- | ---: | ---: | ---: | --- |
| AC1a activation keeps state | 7 | 0 | 0 | — |
| AC1b inactive never offered | 1 | 0 | 0 | WW-29, WW-30 |
| AC2 activation keeps maintenance | 2 | 0 | 0 | WW-116 (ticket), WW-35 (release) |
| AC3a bookings moved on deactivation | 11 | 1 (XD-09 deadline) | 3 (P2/A) | WW-30, WW-105, WW-87, WW-23 for most |
| AC3b notice when no equivalent | 3 | 2 (XD-11/P3/A, XD-09/P4/A) | 0 | WW-30, WW-87 |
| AC4a in use / reserved cannot be retired; retirement | 6 | 1 (XD-11 on retirement) | 1 (P1/B) | WW-30 and WW-105 for two |
| AC4b retired is final; removal confirmation | 7 | 1 (Q16) | 0 | WW-105, WW-116 |
| AC5 history | 5 | 0 | 0 | WW-13 (ALLOCATED row), WW-28 path for SYSTEM |
| AC6a operators only | 2 | 0 | 0 | — |
| AC6b no other organization | 3 | 0 | 0 | WW-30 for one |
| **Total** | **47** | **5** | **4** | |

Scenarios that can run as soon as WW-91 exists (no `@needs_` tag): 26. The rest wait for the stories named.

## How pending PO items are written

Each `@pending_po` scenario has executable steps only for what the official rule fixes, and the proposed behaviour in `# PROPOSAL:` comment lines. If the PO accepts, the comment lines become steps; if the PO rejects, the official steps already stand. Items: XD-11 / P3/A (two scenarios), XD-09 / P4/A, XD-09 start deadline, Q16.

## Genuine open questions

1. **Confirm-removal and the version** (C1): the removal request carries a `version`; is a repeat with the pre-deallocation version a 200 no-op or a 409 version conflict? Either is defensible; the contract says only "a repeat on a deallocated vehicle is 200".
2. **Ticket opening on a deallocated retired vehicle** (C5): which organization does the ticket get, and is the opening refused? Not defined by WW-91 or WW-116.
3. **Which organization-scoped read returns 404** for AC6 part 2: no read route is named for client managers.
4. **"Global retired total"**: the PO decision says the vehicle still counts in it, but no query or endpoint exposes it, so the assertion needs a defined source.
5. **"Notified in the app"** (official AC3) vs a warning derived when My Bookings is read (P3/A): is a read-time warning a notification? The official scenario uses neutral wording ("sees in the app a notice").

## Findings (untestable, ambiguous or contradictory)

| # | Kind | Where | Finding | Effect on the tests |
| --- | --- | --- | --- | --- |
| F-01 | Contradiction | `contracts/vehicle-lifecycle-api.md:23` vs `:43-49` | The check order puts "Retired → 409 lifecycle conflict" second for every operation, but confirm-removal *requires* Retired. The order does not apply to confirm-removal and its own order (retired? ticket? version? no-op?) is not written | C8 and the repeat scenario accept either 200 or 409 on a stale repeat; needs a decision |
| F-02 | Contradiction | `data-model.md:57` vs `spec.md:84`, `spec.md:169` | The CHECK "the row is a real change … except REGISTER/BASELINE/ALLOCATED" would reject the DEALLOCATED row (state and flag do not change). `data-model.md:50` also omits DEALLOCATED from the cause list, while C3 lists it | The removal scenario would fail at the database; add DEALLOCATED to the exception |
| F-03 | Ambiguity | `spec.md:179`, `data-model.md:46` | "Organization at the time of the change" for DEALLOCATED: the organization before (A) or after (null)? With null, RLS hides the row from A and WW-90 cannot close A's active period | T9 asserts visibility to A; needs a decision |
| F-04 | Contradiction | `spec.md:267` (SC-003) | "Effective state/active changes = entries other than REGISTER or BASELINE" is false once ALLOCATED and DEALLOCATED entries exist (they change neither) | Invariant I2 counts ALLOCATED/DEALLOCATED apart; SC-003 should say so |
| F-05 | Ambiguity, cross-story | `spec.md:85`, `spec.md:169`; WW-33 `spec.md:105` | Q16 says "unresolved maintenance ticket". WW-33 relies on Q16 to stop deallocating a vehicle in transit, which only works if RELOCATION tickets count as unresolved tickets | Q16 scenario comment covers both kinds; needs explicit wording |
| F-06 | Gap | `spec.md:84`, `spec.md:169` | "Confirm it has physically left the hub" is undefined for a retired vehicle with no current hub (in transit on a relocation, or never placed) | No scenario; listed as open question |
| F-07 | Untestable as written | `spec.md:84` | "Still counts in the global retired total": no defined read path | Scenario uses a placeholder step; needs a source |
| F-08 | Untestable as written | `spec.md:106`, `spec.md:196` | "Any organization-scoped read returns 404" names no route; lifecycle routes are 403 for every non-operator, so the 404 branch has no concrete target in WW-91 | T3 needs the route name |
| F-09 | Convention | `traceability.md:12-21` | One Xray Test per criterion (PR #104 convention) but the proposed Tests split AC1, AC3, AC4 and AC6 in two. Splitting is fine only if the criteria get stable sub-ids | Feature uses `@AC1a/@AC1b` etc.; QA to confirm or merge |
| F-10 | Ambiguity | `spec.md:161-164`, `contracts/booking-api-reassignment.PROPOSED.md:53` | The official AC3 says "notified"; the proposal shows a derived warning, stored nowhere, visible only when My Bookings is read. Whether that satisfies "notified" is a product question bundled into XD-11 | Official scenario asserts only that the owner sees a notice |
| F-11 | Dependency on other story's AC | `spec.md:45` | AC1 second half ("never offered") is enforced by WW-29/WW-30 | Scenario tagged `@needs_WW-29 @needs_WW-30`; AC1 cannot be fully green before them |
| F-12 | Lock-order risk | register XD-17 "Open point (WW-28)" | Telemetry taking the vehicle row before the advisory lock would deadlock against the removal confirmation | C15 deadlock probe |

## What waits for dependencies

| Dependency | Scenarios / cases that wait |
| --- | --- |
| WW-30 (booking, C4 reassignment, recovery sweep) | All AC3 end-to-end scenarios, retirement reassignment, P3/A, P4/A, BR17 reassignment; C4, C10–C14, T11, T12. AC3 is never marked passing before it (SC-001) |
| WW-87 (Reserved at window open, trip start) | Open-window swap, P3/A window-open variant; C1, C2 (emulated by a fixture until then) |
| WW-88 (trip end at a hub) | C9 |
| WW-105 (`currentHub`, capacity, F count) | Capacity neutrality, removal confirmation counts, candidate location; C8, C9 |
| WW-116 / WW-35 (tickets, advisory lock, release) | AC2 scenarios, Q16; C5, C6, C7 |
| WW-13 (allocation) | ALLOCATED row in the AC5 history table |
| WW-23 (quota, type deny-list) | BR2 quota-lowered scenario, P4/A |
| WW-29 | AC1b |
| WW-28 | C15 and the SYSTEM-actor blocking-fault path |
