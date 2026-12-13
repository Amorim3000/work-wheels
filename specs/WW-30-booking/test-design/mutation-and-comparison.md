> Status: Draft / Pending independent approval. Independent test design, 2026-12-13. Designed, not executed, not approved. Mutation targets are described by **rule**, not by class names (the implementation does not exist and was not read).

# WW-30: mutation targets, the "acceptable survivor" oracle, and the conventional-versus-advanced comparison

Basis: QA Manual §3.3 (mutation score = detected / generated mutants (PIT definition); critical modules >= 80 % initial goal, line >= 90 %, branch >= 85 %: "team objectives, not universal thresholds"; "a surviving boundary mutation may indicate weak assertions, not automatically a defect"), §5.2 and D17 (PIT regularly on critical Java rules; inspect surviving, equivalent and irrelevant mutants; "strengthen tests without changing thresholds"; preserve before/after counts), §5.5 scientific comparison (conventional BDD/unit cases versus PICT, metamorphic/stateful, PIT/jqwik and the bounded TLC-derived race regression; seed faults only in isolated snapshots; no measured improvement is claimed).

## 1. PIT scope and configuration (design)

* Target: the pure domain of the booking module (decision rules, interval arithmetic, quota peak, vehicle ranking, request policy). Tests used by PIT: the fast unit and property tests only (PIT runs them thousands of times); Cucumber/Testcontainers tests are not in the PIT loop and are the safety net for the adapter, which PIT does not target.
* Mutators: PIT defaults (`CONDITIONALS_BOUNDARY`, `NEGATE_CONDITIONALS`, `MATH`, `INCREMENTS`, `INVERT_NEGS`, `RETURN_VALS`, `VOID_METHOD_CALLS`, `EMPTY_RETURNS`, `FALSE_RETURNS`, `TRUE_RETURNS`, `NULL_RETURNS`, `PRIMITIVE_RETURNS`) **plus** `REMOVE_CONDITIONALS` (to delete a tenant or status filter), `EXPERIMENTAL_ARGUMENT_PROPAGATION`, `NON_VOID_METHOD_CALLS`. The report keeps mutator, line and status per mutant.
* Thresholds (team goals, not Sonar conditions): mutation >= 80 %, line >= 90 %, branch >= 85 % for the module as a whole. **This design adds a stricter rule for the BR rules below: 100 % of non-equivalent boundary and arithmetic mutants on the listed rule methods must be killed** (the module goal would let the single most important `<` -> `<=` survive among hundreds of trivial mutants).
* JVM time zone of the PIT run differs from UTC (for example `Pacific/Auckland`) and the fork uses a fixed `Clock`: mutants that use the system zone or system clock are killed by that, not by luck.

## 2. Targets by rule (what to mutate and what must kill it)

| Rule | Mutation targets (by meaning) | Killing test(s) (designed) | Why a plain run would miss it |
|---|---|---|---|
| BR1/BR22 buffer boundary | `<` <-> `<=` in the interval-intersection test on either end; `+ buffer` removed, doubled, negated or applied only to the existing booking or only to the new one; buffer converted to the wrong unit (seconds vs minutes); comparison `blockedUntil` vs `end`; buffer taken from a constant instead of the booking | SCN_AC4_01 (9 rows at the second), SCN_AC4_02, SCN_AC4_03, SCN_AC4_05, P05, P01, MR2 | a boundary mutation survives unless a test sits exactly on `end + buffer`, from **both** sides and in **both** directions (new after existing, new before existing) |
| BR1 half-open | `end` inclusive instead of exclusive (adjacent bookings of **different** vehicles/dept counted as overlapping); `start` exclusive | SCN_AC3_02, SCN_AC3_06 rows at 10:30 and 11:00, P06 | |
| BR2 quota comparison | `peak + 1 > quota` -> `>=`; `peak` computed as count of overlapping bookings instead of the maximum simultaneous count; counting cancelled/released; counting the buffer; request not included in the peak (off by one); quota read as 0 on null; per-hub or per-type scope | SCN_AC3_04 (N / N+1 for quotas 1, 2, 5), SCN_AC3_05, SCN_AC3_06, SCN_AC3_07, SCN_AC3_12, SCN_AC3_11, P02, P11 | the peak-versus-count mutant is only killed by the 09:00-10:00 / 10:00-11:00 / 09:30-10:30 case |
| BR2 lowering | cancelling or rejecting existing bookings on lowering; comparing the new quota with the **total** instead of the simultaneous count | SCN_AC3_08, MR12 | |
| BR3 duration | `>` <-> `>=` against the maximum; constant 120 instead of the organization value; minutes vs hours; `int` overflow of a huge duration; end computed as `start + duration` in local time | SCN_AC2_01, SCN_AC2_03 (60/90/180), SCN_AC2_07 (DST), SCN_AC1_15 (2147483648), P07 | the per-organization rows kill the hard-coded constant |
| BR26 horizon | `>` <-> `>=` on `now + 30 d`; `plusDays(30)` vs `plus(30, DAYS)` across DST (equivalent under the approved reading, not killed, until RQ-16 / F-12 decides whether the limit is an instant or a calendar day); 31 instead of 30; past-start check removed or inclusive | SCN_AC6_12 (exact limit, +1 s, with offsets), SCN_AC6_14, SCN_AC6_15, P08 | |
| BR4 battery | `>=` <-> `>` against the minimum; check applied to future starts; check missing for "now"; constant 20 | SCN_AC6_07 (19/20/21), SCN_AC6_08, SCN_AC6_09, SCN_AC6_10, MR13 | |
| BR4/BR17 eligibility | each of the filters (active, state, allocation, type eligibility, current hub, organization) negated or removed | SCN_AC6_01, SCN_AC6_03 (the unusable vehicle ranks first), SCN_AC6_06, PICT rows | the "unusable ranks first" control is what kills a removed filter |
| BR20 ranking | comparator reversed (least slack, lowest battery); slack or battery criterion swapped; tie-break dependent on list order; `null` slack treated as zero | SCN_AC1_07 (three rows), SCN_AC1_08, SCN_AC1_09, P12, P13 | |
| Instant handling | local date-time used; offset dropped; truncation compared with untruncated value; end computed with `plusMinutes` on a zoned value | SCN_AC4_10, SCN_AC4_11, SCN_AC6_16, SCN_XC_11, SCN_XC_12, P09 | |
| Decision order and rollback | state written before the last check; early return leaves a partial update; refusal path swallows an exception | SCN_XC_01, SCN_XC_02 | |
| Alternatives | `+ buffer` missing in the proposed start; `<` for `<=`; other-organization hubs included | SCN_AC7_02, SCN_AC7_04, SCN_AC7_09, MR15 | |

## 3. Oracle: when is a surviving mutant acceptable?

A surviving mutant is **acceptable** only if one of the following is documented in the review record and approved by a person other than the mutant's analyst:

1. **Equivalent mutant, proven.** A written argument that the mutant yields the same observable result for every input of the specified domain, **or** an exhaustive enumeration over the minute (and second) lattice of the rule's domain that shows no input distinguishes them (the shared `Ref` enumeration is reused). "We could not find a test" is not a proof.
2. **Outside the rule.** The mutated line does not take part in a decision of BR1-BR4, BR19, BR20, BR22, BR26 or in a stored value: logging, metrics tags, `toString`, message text, builder defaults replaced afterwards, an unreachable defensive branch (with the argument why it is unreachable). A defensive branch that guards the **exclusion-constraint path** is not "unreachable": it is covered by SCN_AC4_13.
3. **Tool limitation.** PIT cannot observe the effect (for example a timing value, or an effect that only the database test sees). The mutant is then killed by the integration test on a seeded fault run (section 4), and that evidence is attached.

**Never acceptable**: a surviving boundary (`CONDITIONALS_BOUNDARY`, `NEGATE_CONDITIONALS`, `MATH`, `INCREMENTS`) or return-value mutant on a method listed in section 2, unless proven equivalent under (1). Such a survivor is a missing test, recorded as a finding and closed by adding a test that kills it, **never by changing the threshold, the exclusion list or the test's expected value** (QA Manual: agents may not weaken controls). The mutant list is kept before and after, with the test added.

The report records: total, killed, survived, no-coverage, timed out, equivalent (with proof ids), and the per-rule kill rate. A module score above 80 % with a surviving listed boundary mutant is **not** accepted.

## 4. Conventional versus advanced test comparison on the same SHA

Question (QA Manual §5.5, §6.4): which additional **distinct confirmed defects** do PICT, metamorphic, stateful, property and race tests find over the conventional BDD/unit suite, at what cost? No result is claimed here: this is the design of the measurement.

### 4.1 Protocol

1. Freeze one SHA `S` of the finished implementation that passes the full conventional suite (the 8 Jira Tests as implemented, their unit tests) and record the suites: **C** = conventional (Cucumber for AC1-AC8 as approved, unit tests of the TDD pairs BR1/BR2/BR3/BR22); **A** = advanced additions (PICT-generated cases, jqwik properties, metamorphic relations, stateful sequences, the 200-attempt and interference races, PIT-driven additions).
2. In an **isolated copy** of `S` (never on a shared branch), create the seeded mutants `M01..M16` below, each as one small patch, each manually confirmed to be a real defect (it violates a stated rule and the original suite on `S` would pass with it only if the suite is weak).
3. For each mutant run C, then C+A, in a fresh database, same seed, same clock, same hardware; record killed/not killed, the first failing test, the time to detect, and the cost.
4. Compare: (a) number of mutants killed by C only, by A only, by both, by none; (b) additional distinct confirmed defects found by A beyond C; (c) valid properties produced and rejected by the reviewer; (d) feasible tuples covered / total (464 pairs); (e) transitions covered by the stateful run; (f) execution time and review effort in person-minutes; (g) false alarms. Report the limits: mutants are artificial, one author, one SHA, small number.
5. Keep the mutant patches, the raw reports and the seeds as artifacts. Any real defect found on the unmutated `S` is recorded separately and is the more valuable result.

### 4.2 Seeded mutants (hypotheses about who should kill them, not results)

| Id | Rule | Seeded defect (isolated snapshot only) | Expected to be caught first by |
|---|---|---|---|
| M01 | BR22 | buffer boundary `<` becomes `<=`: start at end + buffer refused | C (AC4 10:10 row) |
| M02 | BR22 | buffer applied only to the **existing** booking, not to the new one (new booking before an existing one needs no gap) | A (SCN_AC4_02, P05, MR2) - the Jira AC does not test the "before" direction |
| M03 | BR2 | quota compares `peak + 1 >= quota` | C (N/N+1) |
| M04 | BR2 | quota counts overlapping bookings instead of simultaneous ones | A (SCN_AC3_05, P02) - the Jira AC3 data does not distinguish |
| M05 | BR2 | cancelled bookings are counted | A (SCN_AC3_12, stateful Cancel) |
| M06 | BR2 | the buffer is counted for quota | C/A (SCN_AC3_07, P06) |
| M07 | BR3 | `>` becomes `>=` on 120 | C (AC2) |
| M08 | BR3 | maximum hard-coded to 120 | A (SCN_AC2_03 per-organization rows) |
| M09 | BR26 | exact 30 days refused (`>=`) | A (SCN_AC6_12) - Jira WW-113 uses 31 days only |
| M10 | BR4 | battery check also applied to future starts | A (SCN_AC6_09, MR13); WW-113 tests only a "now" request, so C is expected to miss it |
| M11 | BR4 | 20 % refused (`>`) | A (SCN_AC6_07 row 20) - WW-113 only has 19 % |
| M12 | BR17 | tenant filter removed in the list read | C (AC8) and A (I8, MR5) |
| M13 | instants | start parsed ignoring the offset (local time kept) | A (SCN_AC6_16, SCN_XC_11, P09) - no atomic Test exists |
| M14 | concurrency | department lock removed (check then insert) | A (race C2; the vehicle constraint still saves C1) |
| M15 | concurrency | vehicle lock and constraint path mis-mapped: `23P01` becomes a 500 | A (SCN_AC4_13, C1 under load) |
| M16 | rollback | refusal after the vehicle was touched leaves a history row | A (SCN_XC_01 snapshot diff) |

Each M-id has a **killer-first hypothesis** that is recorded before the run so that the comparison cannot be tuned afterwards.

## 5. Independent opinion on the TLA+/TLC pilot

Findings in README F-17. Short form: a **narrow, time-boxed, non-blocking** pilot is justified for the interaction of booking creation with reassignment, relocation start, trip start and deactivation (deadlock freedom and the "no confirmed booking stays on an unusable vehicle" invariant over a bounded 2-3 transactions x 2 vehicles x 1-2 departments), and as a teaching demonstration of the deliberately non-atomic check-then-commit model. It is **not** justified for buffer arithmetic, duration, horizon or ranking (jqwik and PIT cover them better and cheaper), and it is not a precondition for claiming WW-30 works (QA Manual §6.4).
