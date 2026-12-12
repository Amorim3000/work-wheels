> Status: Draft — review consolidated 2026-12-07; not approved. Pending: see [spec.md](spec.md) status line.

# Traceability: WW-23

**The tables below are the planned test design.** No Xray execution exists for WW-23. Local execution on 2026-12-12 is recorded in the last section; it is not an Xray result. Per-criterion Tests are proposed titles only, to be created by QA; their keys are "pending". Tags follow the QA Manual: `@REQ_WW-23 @TEST_<key>`.

Umbrella Xray Test: [WW-38](https://work-wheels-tqs.atlassian.net/browse/WW-38) "AT-US03 — Department quota validation and concurrent booking" (To Do, not executed, no `split-per-ac` label).

| Jira AC | FR / BR / UC / XD | Proposed Gherkin scenario | Umbrella case (WW-38) | Proposed per-criterion Test (to be created by QA) | Tags |
| --- | --- | --- | --- | --- | --- |
| AC1 quota ≤ allocated, higher refused | FR-001..004a; BR2; FR-C2; UC9; XD-07, XD-14 | Given an organization with 3 allocated vehicles, When the client manager saves quota 3 for "Administration", Then it is stored; When they save 4, Then it is refused with 409 `QUOTA_ABOVE_ALLOCATION` and the quota stays 3; When they save 0, Then it is stored | cases 1, 2 (+ refinement "independent quota boundary") | AT-US03-AC1 — Quota 0 and F saved; F + 1 refused; effective quota follows F | `@REQ_WW-23 @TEST_pending` |
| AC2 rules within limits; new bookings only | FR-005..009, FR-016; BR3, BR4, BR21, BR22; FR-C1; ADR 0010; XD-09 | Given a new organization, Then its rules are 120 / 20 / 10 / 15 and deposit €10; When the client manager sets maximum duration to a value within its limits, Then the rules query returns it with a new version; When outside its limits, Then 422 per field `[product limits pending RQ-01..04]` | case 5 (partly) | AT-US03-AC2 — Defaults, change, out-of-domain refused; rules version increases | `@REQ_WW-23 @TEST_pending` |
| AC3 type not allowed never seen or given | FR-010..012; BR4; FR-C1; N9; XD-10 | Given "Administration" restricts CARGO_BIKE, When eligibility is read for it, Then the allowed set is {ELECTRIC_BIKE}; Given no restrictions, Then both types; Given both restricted, Then the empty set | refinement "eligibility" | AT-US03-AC3 — Department restrictions stored and resolved set published | `@REQ_WW-23 @TEST_pending` |
| AC4 hub limit vs physical, fleet and margin | FR-013..015; BR11, BR23; ADR 0011; XD-01, XD-03 | Given a hub with physical capacity 5, When rule capacity 6 is set, Then 409; Given 3 vehicles at the hub, When rule capacity 2 is set, Then 409; Given 60 allocated vehicles, When rule capacities sum to 80 / 79 / 60 / 59, Then saved / saved with `HUB_MARGIN_LOW` / saved with `HUB_MARGIN_LOW` / refused | refinement "capacity rules" | AT-US03-AC4 — Rule capacity above physical or below occupancy refused; BR23 refusal and margin warning | `@REQ_WW-23 @TEST_pending` |
| AC5 lower quota keeps bookings, blocks new | FR-004; BR2; UC9 | Given "Administration" has 3 simultaneous bookings and quota 3, When the quota is set to 1, Then it is saved and the 3 bookings are unchanged | case 5 | AT-US03-AC5 — Quota lowered below use is saved; existing bookings untouched | `@REQ_WW-23 @TEST_pending` |
| AC6 only the organization's client manager | FR-017, FR-018; BR17; ADR 0016; XD-14, XD-16 | Given organizations A and B, When a client manager of B, an employee, a technician, a fleet manager or an admin changes A's rules, Then refused (404 for B's manager, 403 for the others) and nothing changes; B's manager gets no data | — (not in WW-38) | AT-US03-AC6 — Only the organization's client manager can change rules; two-tenant isolation | `@REQ_WW-23 @TEST_pending` |

## Parts of an AC that only another story can prove

| AC part | Proven by | Existing Test |
| --- | --- | --- |
| AC2 "new values only apply to new bookings" (existing booking unaffected, own turnaround kept) | WW-30 (snapshot, XD-09), WW-87 (values at start) | none yet |
| AC3 "members never see or get that type" | WW-29 (search), WW-30 (booking) | WW-44 (umbrella), [WW-113](https://work-wheels-tqs.atlassian.net/browse/WW-113) AT-US10-AC6 |
| AC5 "blocks new ones until use drops" | WW-30 (effective quota, peak simultaneity) | [WW-110](https://work-wheels-tqs.atlassian.net/browse/WW-110) AT-US10-AC3 |

## Conflicts between WW-38 and the story's scope

- **Case 3** "booking duration exceeding the configured maximum … refused" is booking enforcement: WW-30, covered by [WW-109](https://work-wheels-tqs.atlassian.net/browse/WW-109) (AT-US10-AC2). Not testable in WW-23.
- **Case 4** "simultaneous bookings for the last quota slot … only one succeeds" is [WW-112](https://work-wheels-tqs.atlassian.net/browse/WW-112) (AT-US10-AC5), as the WW-23 Design says. Not in WW-23.
- **Case 5** "existing bookings remain and new bookings obey the new rules": WW-23 covers the save and the untouched bookings (AC5) and the published new values (AC2); "new bookings obey" is WW-30 (WW-110, WW-109).
- **Coverage refinement** "turnaround buffer excluded from quota" is WW-30 (BR1/BR2 counting; WW-110/WW-111).
- **Title** "… and concurrent booking" no longer matches the story; AC6 (authorization) has no umbrella case.
- Proposal for QA: reconcile WW-38 with WW-109, WW-110 and WW-112 (move cases 3 and 4 there, keep case 5's WW-23 part), preserving WW-38's history (jira-xray.md). QA decides; this table only proposes.

## Test design 2026-12-11 (independent agent)

Designed from the requirements before implementation; not executed, not approved. Scenarios are in [test-design/WW-23.feature](test-design/WW-23.feature); integration-level concurrency and isolation cases in [test-design/concurrency-and-isolation.md](test-design/concurrency-and-isolation.md); findings in [test-design/README.md](test-design/README.md). One Xray Test per criterion, several scenarios under the same `@TEST_` key. Titles reuse the per-criterion Tests proposed above.

| AC id | Scenarios in WW-23.feature | Integration cases | Proposed Xray Test title |
| --- | --- | --- | --- |
| AC1 | "A quota between 0 and the allocated vehicles is stored, above is refused" (outline 0/3/4); "The refusal names the allocated vehicle count"; "A malformed quota is a field error and changes nothing" (outline, 4 rows); "Every allocated vehicle counts in F, whatever its state or active flag"; "The sum of department quotas may exceed the allocated vehicles"; "The quota read returns configured, allocated and effective values"; `@pending_po` "The quota applied never exceeds the allocated vehicles, and the configured value is kept" (outline 6/8/9, XD-07); `@pending_po` "A new organization's General department starts with quota 0" (XD-07); `@needs_WW-22` "A department created later starts with quota F and does not follow the fleet afterwards" | C-1, C-2, C-3, I-2, I-6 | AT-US03-AC1 — Quota 0 and F saved; F + 1 refused; effective quota follows F |
| AC2 | "A client organization starts with the Table 3.1 defaults"; "Changing a rule stores it, returns it in the rules query and increases the version"; "Technical domain of the four rules (until the PO sets product limits)" (outline, 11 rows); "A rules change is all or nothing"; "A rules change with a stale version is refused and the other change is kept"; `@pending_po` "The deposit is not changed by a rules change" (RQ-05); `@needs_WW-30` "A rule change applies only to bookings accepted after it" | C-4 | AT-US03-AC2 — Defaults, change, out-of-domain refused; rules version increases |
| AC3 | `@pending_po` "Department restrictions resolve to the allowed vehicle types (pairwise department x configuration)" (outline, 6 rows; RQ-08); "A restriction on one department does not affect another"; "An unknown vehicle type is refused and the restrictions are unchanged"; "Setting the same restrictions again returns the current state"; `@needs_WW-29 @needs_WW-30` "A member never sees or gets a vehicle of a type not allowed for the department (Jira AC3)" | C-9, I-3, I-5 | AT-US03-AC3 — Department restrictions stored and resolved set published |
| AC4 | "Rule capacity at most the physical capacity" (outline 5/6/−1); "Rule capacity never below the vehicles parked at the hub (BR11)" (outline 5/4/0); "Rule capacity change against 60 allocated vehicles (Product Specification §3.2.4)" (outline 80/79/70/60/59); "Rule capacity 0 only for an empty hub, and only if BR23 still holds" (outline, 3 rows); "Clearing the rule capacity makes the effective capacity the physical one, still warning if the margin is low" | C-5, C-6, C-7, C-8 | AT-US03-AC4 — Rule capacity above physical or below occupancy refused; BR23 refusal and margin warning |
| AC5 | `@needs_WW-30` "A quota lowered below current use is saved and existing bookings are untouched" | C-1 | AT-US03-AC5 — Quota lowered below use is saved; existing bookings untouched |
| AC6 | "Callers other than the organization's client manager are refused and nothing changes" (outline, 12 rows); "Another organization's ids give the same not found as random ids" (outline, 4 rows) | I-1, I-2, I-3, I-4, I-5 | AT-US03-AC6 — Only the organization's client manager can change rules; two-tenant isolation |

## Executed locally (2026-12-12, before the §2.3 approval; not Xray)

Run on branch `WW-23-rules-of-use` (commands and counts in [handoff.md](handoff.md)). Tags stay `@TEST_pending` until QA creates the per-criterion Tests.

| AC | Executed | Where |
| --- | --- | --- |
| AC1 | quota 0 / F / F + 1, refusal names F, malformed quota, F counts every state, sum may exceed F, configured vs effective (`@pending_po` XD-07, provisional behaviour), General at 0 (`@pending_po`) | `rules-of-use.feature`; `QuotaPolicyTest`; `UseRulesIT`; C-1, C-2, C-3, C-10 in `UseRulesConcurrencyIT`; Playwright `rules-of-use.spec.ts` |
| AC2 (partial) | defaults, change with new version, technical domain (11 rows), all-or-nothing, stale version, deposit unchanged (`@pending_po` RQ-05). **Not run:** "applies only to new bookings" (WW-30) | `rules-of-use.feature`; `RuleChangeTest`; `RuleDefaultsTest` (against Table 3.1 of the baseline); `UseRulesIT`; C-4; Playwright |
| AC3 (partial) | restrictions resolve to the allowed set (`@pending_po` RQ-08, deny-list as provisional), isolation between departments, unknown type, idempotent repeat, fail-closed eligibility. **Not run:** the Jira AC3 sentence itself, "a member never sees or gets" a restricted type (WW-29/WW-30); only the published allowed set is proven | `rules-of-use.feature`; `EligibilityTest`; `UseRulesIT`; C-9 |
| AC4 | rule ≤ physical, ≥ parked, §3.2.4 80/79/70/60/59, 0 only on an empty hub, clear | `rules-of-use.feature`; `UseRulesIT`; C-5, C-6, C-7, C-8; Playwright (rule above physical, set, clear) |
| AC5 | **not executed** (needs WW-30 booking rows) | test design only |
| AC6 | role × organization matrix (12 rows), other organization's ids = random ids, nothing changes after a refusal | `rules-of-use.feature`; `UseRulesIT` I-1, I-3, I-5, I-6; `RulesApiIT` (malformed numbers and overlong types are 422); Playwright (other organization 404, employee and fleet manager 403, nothing applied) |

Stay in the test design, not executed: "A department created later starts with quota F…" (`@needs_WW-22`; runs in the integrated stack on #110 through WW-22's own scenario), "A rule change applies only to bookings accepted after it" (`@needs_WW-30`), "A member never sees or gets a vehicle of a type not allowed" (`@needs_WW-29 @needs_WW-30`), "A quota lowered below current use is saved and existing bookings are untouched" (`@needs_WW-30`). C-10 (mixed-load lock-order watch, 30 s) runs as `UseRulesConcurrencyIT.c10_mixedLoadOnOneOrganizationNeverDeadlocks`.

WW-13 allocation and WW-30 booking do not exist yet: the concurrency cases stand them in with their contracts (`HubCapacity.admitAllocation` plus vehicle rows; `UseRulesApi.lockQuota`). This proves the contracts, not an integration with those stories.

