> Status: QA test-design approval reported directly by the PO (Nuno). Designed on 2026-12-13; scenarios remain designed, not executed or imported to Xray. The approved product decisions RQ-01, RQ-03 and RQ-16 are reconciled below. Approval provenance: `../ai-log.md`.

# WW-30 (Book a vehicle, AI4 critical story): independent test design

Designed by an agent in the independent test-design role (QA Manual §2.3, D16) **before any implementation**, from requirements and public contracts only. Worktree `WW-30-booking` at `origin/main` 20e7711, Xray Tests WW-108..WW-115.

| File | What |
|---|---|
| [features/](features/) | 10 Gherkin files, **137 scenarios** (outlines counted once): AC1-AC8, cross-cutting interference, SLO journey and load |
| [oracle-matrix.md](oracle-matrix.md) | requirement -> AC -> scenario -> Xray Test -> level -> **oracle source** -> expected, and the list of oracles that need human approval |
| [concurrency-and-isolation.md](concurrency-and-isolation.md) | 200-attempt races, interference races, linearizability check, tenant isolation, idempotency/restart/failure injection, committed-state checks CS1-CS7 |
| [properties-and-stateful.md](properties-and-stateful.md) | 14 jqwik properties with generation and shrinking notes, 16 metamorphic relations, stateful model-based sketch |
| [mutation-and-comparison.md](mutation-and-comparison.md) | PIT targets by rule, the "acceptable surviving mutant" oracle, 16 seeded mutants, conventional-versus-advanced comparison design |
| [e2e-and-performance.md](e2e-and-performance.md) | Playwright journey (screens counting rule) with axe, k6 SLO1 scenario, SLO4 post-run check |
| [pict/](pict/) | three PICT models, the generated vectors and seed/coverage record (`pict/results/README.md`), the output verifier, and the expected-outcome rule |

## 1. Independence statement

**Read (allowed inputs):** the Product Specification (live Google Doc: UC2, the FR table row, S2/S4, Tables 3.1-3.3, Table 4.2, §5.2, Appendix B); the Quality Manual (§2.3, §3.3, §3.4, §5.1, §5.2, §5.4, §5.5, §6.4, T6-T8, D16/D17); Jira WW-30 and the Xray Tests WW-108..WW-115 (read 2026-12-13); the booking-related decisions of PR #80 (D-xx) and PR #102 (XD-xx); ADR 0003, 0010, 0016 in the repository; `specs/WW-30-booking/spec.md` and `contracts/` (`rest-bookings.md`, `booking-ports.md`, `booking-reassignment.md`) as they were at the time; existing conventions: `VehicleSteps`, `vehicle-registration.feature`, `app/e2e/tests/login.spec.ts`, `app/load/k6-booking-flow.js` (head), `VehicleType`, `SyntheticDataset` (excerpt); Francisco's WW-33 test design (shape and depth only).

**Not read (forbidden or not needed):** `plan.md`, `research.md`, `data-model.md`, `test-strategy.md`, `tasks.md`, `quickstart.md`, `handoff.md`, `review-questions.md`, `traceability.md`, `checklists/` and `contracts/required-api-additions.md` of this story, and other stories' plans. No production code of the booking module exists on this base.

**Caveats the reviewer should know.** (1) `spec.md` and the contracts contain design (lock order, stored columns, a proposed refusal classification). They were treated as **proposals**: where a scenario uses them it carries `contract_proposal` or `pending_po`, and no oracle takes its value from them alone. (2) I read the WW-33 test design and the recorded decisions, which mention lock orders (for example "account, department, vehicle"); no scenario depends on a lock order, and the interleaving technique only needs the row locks that ADR 0003 itself states. (3) The requirement IDs RQ-xx are used only as references to the pending list in `spec.md` §10; I did not read their text.

## 2. Method

1. **Oracle first.** Each expected value is taken from an official statement (Product Spec Table 3.1-3.3 and worked example, UC2, SLO table, ADR 0003/0010/0016, Jira AC and Xray text) or computed by hand on the fixture's instants; recorded in the "Oracle source" column. Where sources conflict, the official Product Spec wins in the executable steps and the conflict is a finding with an `# ALT:` line.
2. **Boundaries from the official parameters:** 120/121 min; buffer 10 min (10:10 accepted, 10:09 refused, also at the second, in both directions and for buffers 5/15/20); 30-day horizon (exactly, +1 s, with offsets, across DST); battery 19/20/21 and 29/30 for another organization's rule; quota N / N+1 and quota 0; half-open adjacency at 10:00/11:00; offsets +01:00, -05:00, +05:30, -03:30, +05:45, +14:00, -12:00; DST changes of Europe/Lisbon on 2027-03-28 and 2027-10-31 (instants, never wall-clock).
3. **Negative controls.** Each refusal of AC6 has a control (the same request without the fault is accepted); the unusable vehicle is deliberately ranked first so that a removed filter is caught.
4. **Committed data, not only HTTP counts** (Product Spec §3.2.2): CS1-CS7, including the monotone "no spurious refusal" check CS4.
5. **Advanced techniques only where their fault model adds value**: PICT for the AC6 matrix (the quota/time/status and role models are small and are enumerated in full), jqwik with a boundary mixer, metamorphic relations (with their preconditions and a named trap), a stateful model, PIT with a rule-by-rule kill requirement.
6. **Syntax check & consolidation note.** The previous validation with `io.cucumber:gherkin:43.0.0` covered 10 files, 133 scenarios and 298 pickles with 0 parse errors (2026-12-13). After this PO follow-up, the same parser validated all 10 files: 137 scenarios, 303 pickles, 0 parse errors (2026-12-16). Audit note (2026-12-13): 7 scenarios (`SCN_AC6_18` PICT wrapper, `SCN_XC_12` microsecond unit check, `SCN_NF_05/06` perf, and 3 redundant `SCN_AC1_17`/`AC4_11`/`AC5_07`) + 28 bloat pickles (`SCN_AC1_15`, `AC2_01`, `AC3_06`, `AC4_01`, `XC_11`) are flagged for consolidation upon QA sign-off. The former target of 126 scenarios / 256 pickles predates the four new scenarios and must be recalculated after QA sign-off.

### Tags

`@REQ_WW-30` (Feature), `@TEST_<existing Xray key | TBD-new-...>`, `@AC<n>` (or `@XC`, `@SLO1/4/8`), `@SCN_<id>` (stable id), `@critical`, `@concurrency`, `@isolation`, `@pending_po`, `@pending_afonso`, `@pending_qa_review`, `@contract_proposal`, `@needs_fixture`, `@db_level`, `@pict`, `@e2e`, `@a11y`, `@perf`.

### Step vocabulary

Existing steps reused: "I am signed in as ...", "the response status is {int}", "the error code is {string}", "the response does not mention {string}". **New steps are needed** (they do not exist yet): `the clock is fixed at`, organization/department/employee/hub/vehicle fixtures ("an active vehicle ... allocated to ... is ... at hub ... with battery"), `I book type ... at hub ... starting ... for ... minutes`, `the booking is refused with code`, `the booking is refused with a vehicle code` (OVERLAP per PO-approved RQ-01), `the committed state is identical to the state before the request` (full snapshot), `my bookings contain exactly that booking`, `the quota usage of department ... at ... is`, and the race harness steps ("N employees ... at the same instant"). Placeholders such as `<Outpatient Clinic>` inside request bodies of SCN_AC1_15 stand for the real hub id.

## 3. Coverage per acceptance criterion

| AC | Xray Test | Scenarios | of which `pending_*` | Main techniques |
|---|---|---:|---:|---|
| AC1 create | WW-108 (+ split of WW-45 idempotency) | 25 | 13 | BR20 ranking rows include the PO-approved 2026-12-16 update (independent QA review pending), instants, validation outline, idempotency (proposal) |
| AC2 max duration | WW-109 (+ tz split) | 10 | 3 | 120/121, per-organization maximum, DST, grandfathering |
| AC3 quota | WW-110 | 17 | 2 | N/N+1, peak simultaneity, adjacency, lowering, buffer excluded, lifecycle status |
| AC4 buffer | WW-111 (+ tz split) | 13 | 11 | both directions, seconds, per-organization buffer, DST, offsets, DB constraint |
| AC5 concurrency | WW-112 | 10 | 2 | 200 attempts x 3 shapes, 2 organizations, repetition, deadlock probe |
| AC6 eligibility, battery, horizon | WW-113 (+ horizon split) | 18 | 6 | single-fault + control, battery 19/20, horizon boundary, PICT |
| AC7 alternatives | WW-114 | 13 | 5 | next start with buffer, earliest across vehicles, feasibility and minimality, tenancy |
| AC8 isolation | WW-115 | 13 | 2 | 404 without disclosure, byte equality, RLS as app role, interleaved sessions |
| Cross-cutting | TBD-new | 12 | 6 | rollback snapshots, maintenance/withdrawal/quota/relocation/deactivation races, instants |
| SLO1, SLO4, SLO8 | TBD-new | 6 | 1 | Playwright + axe, k6, post-run integrity |
| **Total** | | **137** | **51** | |

BR1, BR2, BR3 and BR22 (the TDD rules, T6) each have domain-level rows in the oracle matrix so that a failing test can be written before the code and its RED reason is the rule itself. The RED/GREEN **commit history is not designed here**: it must be produced genuinely during implementation (QA Manual: "never reconstruct history").

## 4. Findings (ambiguities, untestable items, conflicts)

Resolutions are for the PO, QA or Afonso; none was guessed. "Changes the SPEC" marks a finding that should change `spec.md` or the Jira/Xray text.

| # | Kind | Where | Finding | Effect on the tests | Changes SPEC |
|---|---|---|---|---|---|
| F-01 | **Conflict** | Product Spec BR1 and ADR 0003 ("refused with OVERLAP") vs Xray WW-111, WW-114, WW-112 ("VEHICLE_UNAVAILABLE"); Jira WW-30 lists both codes, no Test uses OVERLAP | Which code a time-blocked vehicle returns. spec.md proposes a classification (all candidates blocked by time -> OVERLAP, else VEHICLE_UNAVAILABLE), which neither document states | Executable steps hold OVERLAP (official document); `@pending_po`; loser codes of the races are asserted as "vehicle code, never QUOTA_EXCEEDED" so they hold either way | yes (decision and Xray text) |
| F-02 | Conflict | WW-113 (VALIDATION_FAILED for the horizon) vs the four official codes | The official list has no code for the horizon; WW-113 itself says to adjust to the contract | refusal asserted, code `@pending_po` (SCN_AC6_13) | yes |
| F-03 | Resolved decision | XD-14 wording clarified by PO on PR #123 / #102: specific validation codes may use 422 | HTTP status of MAX_DURATION | SCN_AC2_08 asserts exact 422 and `MAX_DURATION`; test ran with WW-30 Cucumber scenarios | no |
| F-04 | Mapping | Jira WW-30 links, Xray Tests | **Verified**: AC1..AC8 = WW-108..WW-115 one-to-one; WW-45 is the legacy umbrella ("for history", not one of the 8 Tests). WW-45 scenarios: 1,3,4,5 are covered by WW-108, 110/111, 112, 114; **2 (stale battery) conflicts with D-02 and has no Test; 6 (time zone) has no atomic Test** | new Tests proposed below | yes (Xray) |
| F-05 | **Conflict** | Product Spec Appendix B (stale/unknown battery: open point) vs D-02 (decided at trip start) vs Jira "decision update" (no stale rule in WW-30) vs spec.md FR-007 (stale = insufficient for "now") vs WW-45 sc.2 | Whether unknown or stale battery refuses a booking for "now" | SCN_AC6_11 `@pending_po` with the two readings written; PICT rule marks the `unknown` x `now` rows pending | yes |
| F-06 | Ambiguity | UC2 "now or a date and time up to 30 days ahead" | Past start is implied but no tolerance for a form submitted seconds after the chosen minute; whether an explicit start equal to the clock is "now" (battery check) | SCN_AC6_15 `@pending_po`; SCN_AC6_15 uses a battery that passes both ways | yes |
| F-07 | Ambiguity | no source | Order of refusals when several apply (quota vs vehicle vs duration) | multi-fault rows assert "one of the applicable codes" (SCN_AC2_09, SCN_AC6_17, PICT rule) | yes (state the order if one is wanted) |
| F-08 | Ownership | Jira ("WW-29 shares the availability query"); spec.md AC7 | Body shape and search granularity of `alternatives` belong to WW-29; Jira AC7 says "next free time **or** another hub", WW-114 expects both | scenarios assert meaning (feasible, minimal on a minute grid, tenant-safe); field names `contract_proposal` | yes (WW-29 contract) |
| F-09 | Ambiguity | BR22; XD-09 | Which buffer governs two bookings accepted under different buffers (and after the rule changes) | SCN_AC4_06 `@pending_po` with a model switch | yes |
| F-10 | Naming | Jira/Xray "E_BIKE", k6 default `e-bike`, Product Spec "e-bike", code `ELECTRIC_BIKE`/`CARGO_BIKE` ("PROPOSED values") | Type values are not confirmed | features use the enum values; the k6 script must read the type from the seed | yes (WW-113 text, k6) |
| F-11 | Xray gaps | WW-109..WW-113 | WW-111 tests only "after" (not a new booking **before** an existing one); WW-113 has 19 % but not 20 %, and 31 days but not the 30-day boundary; WW-110 lacks peak simultaneity, lowering and a refusal "nothing changes" snapshot; WW-112 merges the two SLO4 shapes; no Test for time zones, rollback, interference, SLO1, SLO8 | scenarios added; Tests to split below | yes |
| F-12 | Ambiguity | no organization time zone in the Product Spec | "30 days" across a DST change: 720 elapsed hours vs 30 calendar days differ by one hour | only the unambiguous bounds are asserted (SCN_AC6_14); durations and buffers are elapsed time (SCN_AC2_07, SCN_AC4_10) | yes |
| F-13 | Untestable until built | AC4.4, AC8 RLS | DB-level scenarios need table and column names, not a public contract | written by role, `@pending_afonso`, bound at implementation | no |
| F-14 | Fixture defect | Xray WW-110 | "quota 2, two bookings 10:00-11:00, book 11:00 -> CONFIRMED" is only true with a **third vehicle**: the two vehicles are blocked until 11:10 by the buffer | SCN_AC3_02/03 state the vehicles and show the contrast | yes (Xray data) |
| F-15 | Conflict | spec.md FR-020 (0 axe violations) vs QA Manual (no critical or serious) | Strictness of the axe gate | gate = critical/serious; moderate/minor reported; stricter value is a target | yes |
| F-16 | Ambiguity | SLO8 "opening the app" | Does the identity-provider sign-in count toward 3 screens? | SCN_NF_01 (from the first authenticated view) and SCN_NF_02 (recorded) | yes |
| F-17 | Opinion | QA Manual §5.5 TLA+ pilot | see section 6 | | no |
| F-18 | Dependency | spec.md §7 | The story cannot compile before WW-105, WW-23, WW-22, WW-86, WW-91 are on main; interference scenarios need WW-23 (quota change), WW-28/32/116 (tickets), WW-33 (relocation) | tagged `needs_*` in comments; races run with fixtures until then | no |
| F-19 | Open ranges | XD-21 | Allowed ranges for max duration, buffer, battery, no-show are open; the per-organization rows use 60/90/180, 5/15/20, 30 as values | rows marked in comments; remove those the PO forbids | yes |
| F-20 | Scope | Jira AC8 | Only EMPLOYEE can use the booking resources (spec.md); other roles are 401/403 by proposal; BR17 says only operator roles cross organizations | SCN_AC1_13, SCN_AC8_09, SCN_AC8_10 `@pending_po` | yes |
| F-21 | Gap | D-05 | A vehicle's current hub is decoupled from its allocation; a vehicle of another organization may sit at my hub | SCN_AC8_03, SCN_AC6_01 | no |
| F-22 | Gap | BR2 / XD-07 | "quota <= allocated vehicles" and the effective quota are WW-23's; not tested here | none | no |

## 5. Xray Tests: reuse, and umbrella Tests to split

Reuse as they are named: **WW-108..WW-115** for AC1..AC8. Proposed new Tests (all `TBD-new`, no key invented, nothing created in Xray):

| Proposed | Why | Scenarios |
|---|---|---|
| TBD-new-split-of-WW-45-3 | WW-45 sc.6, no atomic Test | SCN_AC2_07, AC4_10, AC4_11, AC6_16, XC_11, XC_12 |
| TBD-new-split-of-WW-45-1 | retry and replay (proposal) | SCN_AC1_18..21 |
| TBD-new-split-of-WW-45-2 | "nothing changes", failure injection, restart | SCN_XC_01..03 |
| TBD-new-split-of-WW-113-1 | WW-113 bundles six conditions; boundaries missing | SCN_AC6_12..15 |
| TBD-new-WW-30-1 | maintenance, withdrawal, quota change, relocation, deactivation races | SCN_XC_04..10 |
| TBD-new-WW-30-2, TBD-new-WW-30-3 | SLO1 (k6) and SLO8 (Playwright + axe) have no Test | SCN_NF_* |
| Suggested split of WW-112 | two SLO4 shapes (last vehicle, last quota) + combined | SCN_AC5_01/02/03 |
| Suggested split of WW-110 | lowering and peak simultaneity | SCN_AC3_05, 06, 08 |

WW-113 stays the PICT pairwise Test (label `pairwise`) for SCN_AC6_01 and SCN_AC6_18 only if its boundary part is split off.

## 6. Independent opinion: is a bounded TLA+/TLC pilot justified?

**Qualified yes, narrow, time-boxed and non-blocking.** The AC1-AC8 mechanisms (department row lock, vehicle lock, exclusion constraint as last guard) are standard, and the bugs a TLC run on "two competing requests plus one quota" would find (check-then-commit) are found cheaper by the 200-attempt race, the constraint test (SCN_AC4_12) and the seeded fault M14. A pilot on that alone would be a teaching demonstration, not a new defence. **What TLC does better** is the composition the integration tests only sample: booking creation with reassignment after a withdrawal, relocation start, trip start and account deactivation, which together involve several lock classes (the digest lists a global order of eight) where a deadlock or a lost invariant needs a specific interleaving. A model with 2-3 transactions, 2 vehicles and 1-2 departments, checking (a) deadlock freedom, (b) CS1/CS2, (c) "no confirmed future booking stays on an unusable vehicle after recovery", is small and gives a counterexample that can be translated to the barrier tests of `concurrency-and-isolation.md` (the Manual's own protocol). **Not justified** for buffer arithmetic, duration, horizon, ranking or quota-by-peak: jqwik + PIT cover them with an oracle that is executable on the real domain. **Conditions:** (1) start after the RED tests of the invariants exist, so the model checks a stated invariant list approved by QA; (2) a deliberate non-atomic variant must produce a violation (otherwise the model proves nothing); (3) record bounds and states explored; (4) the model does not gate the story; (5) the TLC result is evidence about the model only. Estimated at 1-2 days; skip it if the stack is late, the QA Manual itself says TLA+ "remains a bounded pilot, not a precondition".

## 7. Status of the artefacts

| Artefact | designed | implemented | executed | approved | imported-to-Xray |
|---|---|---|---|---|---|
| Gherkin features (137 scenarios) | yes | no | no | no | no |
| Oracle matrix | yes | no | no | no | no |
| Concurrency and isolation design | yes | no | no | no | no |
| jqwik properties, metamorphic relations, stateful sketch | yes | no | no | no | no |
| PICT models and expected-outcome rule | yes | no | no | no | no |
| PIT targets, seeded mutants, comparison protocol | yes | no | no | no | no |
| Playwright + axe journey, k6 SLO1 design | yes | no | no | no | no |

## 8. Hand-off

* Features stay in `specs/WW-30-booking/test-design/features/` and are **not** under `app/backend/src/test/resources/` (the executable suites must not receive unimplemented scenarios). At implementation they move to `app/backend/src/test/resources/features/booking/` with real `@TEST_` keys; `@pending_*` scenarios stay `@wip` until decided.
* Before implementation: QA approves the oracles in `oracle-matrix.md` §5, the PO decisions remain required only for the unresolved `@pending_po` items (F-01 first), Afonso confirms the seams of §7 of the concurrency design.
* No commit was made.

## 9. Changes after the independent test design (spec fixer, 2026-12-13; cross-story review of the same date)

Renames of contract identifiers to the canonical names:

| Where | Was | Now |
|---|---|---|
| `features/ac7-refusal-alternatives.feature` header comment | `nextStart` | `nextFreeStart` (the `alternatives` object of the availability contract: `nextFreeStart {start, end, vehicleCount}`, `otherHubs [{hubId, name, distanceMeters, vehicleCount}]`) |
| Features, this README, `oracle-matrix.md`, `../traceability.md` | Xray placeholders `TBD-new-split-of-WW-45-idempotency`, `-rollback`, `-tz`, `TBD-new-split-of-WW-113-horizon`, `TBD-new-WW-30-interference`, `-slo1`, `-slo8`, `TBD-new-split-of-WW-xx` | `TBD-new-split-of-WW-45-1`, `-2`, `-3`, `TBD-new-split-of-WW-113-1`, `TBD-new-WW-30-1`, `-2`, `-3`, `TBD-new-split-of-WW-<umbrella>-<n>`; `xray-preflight.py` needs real keys before merge to main |
| First line of every `.feature` and `.pict` | no status line | design approval reported by PO; execution status remains separate |
| This README and `oracle-matrix.md` | citations of local-only coordination files | the original sources (Product Specification, Quality Manual, Jira keys, Xray keys, PR numbers) |

**Oracle needs re-approval** (an official-text or code-fact ruling flips the expected value; the scenario was not edited):
- `SCN_AC1_14` and the sentence "(403 ACCOUNT_DEACTIVATED)" of `SCN_XC_09`: a deactivated token is refused by the role gate with **403 `ACCESS_DENIED`**; 409 `ACCOUNT_DEACTIVATED` appears only when deactivation commits between authentication and the account lock (existing code maps `ACCOUNT_DEACTIVATED` to 409; spec.md X1, contracts/rest-bookings.md steps 2 and 7).
- `SCN_AC4_01..11`, `SCN_AC3_03`, `SCN_AC5_01`, `SCN_AC7_01, 04, 08, 11, 12`: they hold `OVERLAP`, which now matches the single classifier (BR1). RQ-01 is PO-approved; the Xray Tests WW-111, WW-112 and WW-114 are the ones to correct (RQ-28).
- `SCN_AC2_08`: RQ-02 is PO-approved: `MAX_DURATION` returns HTTP 422. Keep the executable API oracle at exactly 422, not merely any 4xx.

**Corrections after review** (an oracle proven to contradict the official text; independent test-design review of 2026-12-13):
- `features/ac3-quota.feature` `SCN_AC3_06`. Was: `| 2026-12-15T08:00:00Z | 120 | the booking is refused with code "QUOTA_EXCEEDED" |`. Now: that row expects `the response status is 201`, and a new row `08:01:00Z, 120` expects `QUOTA_EXCEEDED`. Why: 08:00 + 120 min ends at 10:00 (half-open), so only booking A (09:00-10:30) overlaps the request, peak 1 + 1 = 2 <= quota 2; 08:01 ends at 10:01 and meets the 10:00 start of B, peak 3. Source: Product Specification BR2 ("N accepted, N+1 refused; adjacent not simultaneous") and the file's own comment. The PO reported QA approval of the design; the scenario has not been executed.

**Other changes** (no expected outcome altered): `SCN_AC4_09` now `@pending_po` and its ALT comment names the Examples cells; `concurrency-and-isolation.md` §2.2 "no contention" is a warning when the pair's linearizability check passes, and §4.4 uses only "request sent after the lowering response returned" as happens-before; the 30-day elapsed-time reading is approved under RQ-16.

**Findings left open** (recorded in `../review-questions.md`): oracle design gap: leftover booking of the previous organization after re-allocation (isolation vs BR1) — needs a scenario approved by QA (RQ-31; no oracle added or changed here); provenance cells of `oracle-matrix.md` §3 filled per row for review; the `+1 s` boundary under the approved 720-hour elapsed-time reading of RQ-16; the `WW-45`-split placeholder names (QA); a CSRF and abuse scenario per state-changing route (QA).

**Findings mapped** (F-nn → where the spec side was applied): F-01 RQ-01 and RQ-28; F-02, F-05, F-06, F-12 RQ-16; F-03 RQ-02; F-04 and F-11 traceability.md and RQ-28; F-07 and A3 FR-014 and RQ-26; F-08 RQ-14; F-09 RQ-03 (tag [XD-09]); F-10 RQ-27; F-13 data-model.md now names tables and columns; F-14 RQ-28; F-15 and F-16 FR-020, SC-005, RQ-24; F-17 RQ-20; F-18 handoff.md and test-strategy.md; F-19 RQ-21; F-20 RQ-29; F-21 and F-22 no change.
