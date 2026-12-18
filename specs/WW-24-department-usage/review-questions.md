> Status: Draft — review consolidated 2026-12-07; not approved. Pending: XD-07, XD-08, XD-19, XD-22, PO-24-1 to PO-24-4; developer contracts with WW-30, WW-23, WW-22, WW-88.

# WW-24 — Open decisions and inconsistencies

Each section is one open decision. The recommendations are only recommendations. Nothing here is approved until the named decider says so.

> **History note (2026-12-07).** The original questions below are kept as written. Each now has an "Outcome (2026-12-07)" block from the human review. Provenance labels and XD-nn IDs follow the cross-story decision register. Afonso Amorim is both PO and WW-30 developer; each item says which role it needs. New sections at the end: PO items (PO-24-1 to PO-24-4), the XD-19 change, the diff between the two review report versions, and where the register overrode the report.

## Q1. Which bookings count as "current concurrent use"?

**Context and source.** The quota limits *simultaneous bookings* (BR2). It counts unbuffered, half-open booking intervals (BR2, ADR 0010, Spec §3.2.2). The lifecycle runs Confirmed → InProgress → (Overdue) → Completed or Recovered, with Cancelled and Released as the other endings (`doc/content/requirements/diagrams/booking-trip-lifecycle.mmd:1-15`). The sources never say what happens to the quota slot in three cases:
- (a) a trip still InProgress after its planned end, inside the grace period or the overtime period;
- (b) an Overdue trip;
- (c) a trip completed *before* its planned end.

ADR 0003 locks the department row "for any quota definition", which deliberately leaves the predicate open. Case (a) is not hypothetical: D-06 and P-2 (tier b, PR #80) let a trip that meets a full hub run up to 25 minutes past its planned end without overtime. D-15 (tier b) fixes the start of the window: no early start, and no-show at start + 15 minutes.

**Why it matters.** It blocks AC1 and AC3. If the view and booking enforcement disagree, a manager sees "2 of 3" while the next booking is refused with `QUOTA_EXCEEDED`.

**Alternatives.**
1. *Booked interval only.* Count Confirmed and InProgress bookings whose planned `[start, end)` covers now. Trips past their end and Overdue trips do not count, and an early return keeps the slot until the planned end. This is simple and matches BR2's wording ("bookings"). The cost is that a vehicle still out on an overdue trip is invisible in the department's use.
2. *Actual occupancy.* Count from the planned start until the actual end: a trip running late or Overdue counts, and an early return frees the slot. This matches what a manager intuitively expects. But if booking enforcement does not count the same way, the view and enforcement diverge.
3. *Booked interval plus overdue trips.* This is a hybrid of 1 and 2.

**Recommendation.** Whatever rule is chosen, define it **once, in booking**, as WW-30's BR2 predicate, and have WW-24 read it through `booking.api` rather than recomputing it. Which of the three rules applies is a product decision. Alternative 1 is the literal reading of BR2.

**Blocking?** It blocks implementation of US1 (the predicate). The spec is complete apart from the marker.
**Who decides.** The PO decides the rule. The WW-30 owner (engineering) exposes it.

**Outcome (2026-12-07).**
- **Decision:** the "Recommendation" above ("Booked interval only") is superseded. The review chose: count the planned interval `[start, end)`; Confirmed bookings count inside their window even before trip start; cancellations and released no-shows free the quota; **a trip completed early frees the quota at its actual end**; lateness and Overdue **do not** extend the counted interval; accepted extensions (BR26, D-09) use the updated interval. Defined once in WW-30's BR2 predicate, consumed through `booking.api`; if WW-30's enforced predicate differs, WW-24 follows WW-30.
- **Provenance:** half-open, buffer, cancellation/no-show: Official requirement (BR2, BR22, Table 3.8, D-10). Early return and lateness: Reviewer decision, **Pending PO approval** (PO-24-1, Afonso as PO). Exposing it through `booking.api`: **Developer contract with WW-30** (Afonso as WW-30 developer).
- **Evidence:** WW-24 review 2026-12-07 (both versions agree); Spec §3.2.2–3.2.3, Table 3.8; ADR 0003, 0010.
- **Example:** spec E1 (3 / 3 at 10:00) and E2 (early return at 09:45 frees; a trip still out at 10:00 after a 09:50 planned end does not count).
- **Status:** Decided by reviewer, pending PO approval. Blocks Phase 1 implementation only through the WW-30 contract.

## Q2. What is a department's "historical utilization" over a period?

**Context and source.** Jira AC2 asks for "historical utilization… with the period stated". The only approved formula for utilization is *time in use ÷ time active*, computed over vehicles while active (ADR 0013, Spec Table 4.3, N6). That denominator is vehicle active time: it cannot be attributed to a department, and it is WW-90's KPI (WW-90 AC1). Spec §3.2.3 only says that quota is *not* utilization. Persona scenario S3 says Rui "opens utilization per department" but gives no formula.

**Why it matters.** It blocks AC2 and FR-007/FR-008. Using the same word with a different formula would give the team two different "utilization" figures, so it also blocks the shared definition (Q8).

**Alternatives.**
1. *Quota usage ratio:* Σ (department trip time inside the period) ÷ (quota × period length). It is directly comparable with the quota. But the quota can change during the period, which would need quota history that WW-23 does not plan to keep. It also needs a new name, so that it is not confused with WW-90's utilization.
2. *Absolute use, no ratio:* for each department, vehicle-hours in use (from trips) and the number of trips in the period. Nothing new is needed from WW-23, and there is no clash with WW-90. The cost is that it is not a percentage, so it is less directly "against quota".
3. *The same formula as WW-90, scoped to department trips.* Time in use by the department's trips ÷ the organization's vehicle active time. This reuses the approved formula, but the result is a share of the fleet, not of the quota, and it depends on WW-91's active-time history.

**Recommendation.** Alternative 2, labelled "use in period" rather than "utilization". It is the smallest measure that answers "how much did each department use", it keeps the approved word for WW-90, and it does not depend on quota history. Alternative 1 can be added later if the PO wants a ratio, provided WW-23 keeps quota history.

Sub-questions that need answers whatever measure is chosen:
- **Trips that straddle the period:** count only the part inside the period (clipping), or attribute the whole trip by its start or end?
- **Trips still running at the end of the period:** exclude them (the Jira wording is "completed trips") or count up to now?
- **Recovered trips (BR25):** count until operator closure, or until the planned end?
- **Department attribution:** the booking's department. This follows BR19 and §3.1, which state it for "quota and charge" but not explicitly for historical use; please confirm.

**Blocking?** It blocks the spec for US2 (AC2) and its implementation. It does not block US1.
**Who decides.** The PO decides the measure, with the WW-90 owner consulted on naming.

**Outcome (2026-12-07).**
- **Decision:** Alternative 2 ("absolute use, no ratio"), renamed: **Historical usage** = **vehicle-hours** (actual start/end, clipped to the period, summed in seconds) and **completed trips** (counted once, in the period of the actual end, `periodStart <= actualEnd < periodEnd`). No historical percentage, no quota history.
- Sub-questions: straddling trips are clipped; trips still running are excluded; **Recovered trips are excluded** (changed during the review, see the XD-19 section); attribution by the booking's stored department (confirmed by XD-08, Official requirement).
- **Provenance:** Reviewer decision, **Pending PO approval** (PO-24-2); XD-19 Pending PO validation; XD-08 Official requirement.
- **Example:** spec E6: Radiology, November 2026 = 4.5 vehicle-hours, 3 completed trips.
- **Status:** Decided by reviewer, pending PO approval. Blocks Phase 2 only.

## Q3. How is the period chosen?

**Context and source.** Jira says only "a selected period". The time zone of an organization is not defined anywhere. Timestamps are stored as `timestamptz` (WW-30 design).

**Why it matters.** It affects AC2, the boundary tests, and SLO5 (the size of the query).

**Alternatives.**
1. Calendar presets only (this month, last month, last 7 days) in one fixed zone, Europe/Lisbon.
2. Any `from`/`to` date range, with a maximum length (for example 1 year) and the end exclusive.
3. Presets in the UI plus a free range in the API.

**Recommendation.** Alternative 2 in the API, half-open `[from, to)` at date granularity in Europe/Lisbon, rejecting `from >= to`. The UI defaults to the last full calendar month (scenario S3 says "at month end"). The maximum length and the zone are proposed, pending PO confirmation.

**Blocking?** It blocks implementation of US2 only.
**Who decides.** The PO decides the zone and the presets. Engineering decides the maximum range.

**Outcome (2026-12-07).**
- **Decision:** Europe/Lisbon calendar dates, half-open `[from, to)`, converted to UTC instants with DST; presets Last 7 days, Last 30 days, This month, **Last month (default)** and Custom range; the UI resolves presets to `from`/`to`, so the backend has one period logic; maximum one year; reject `from >= to`, one bound only, and ranges entirely in the future (422). Changing the period never changes current usage.
- **Provenance:** zone, presets, default: Reviewer decision, **Pending PO approval** (PO-24-3). One-year maximum and one backend logic: Engineering recommendation.
- **Example:** spec E8 (25 Oct 2026 = 25 h; 29 Mar 2026 = 23 h).
- **Status:** Decided by reviewer, pending PO approval. Blocks Phase 2 only.

## Q4. Should WW-24 be split into "current" and "historical"?

**Context.** US1 needs WW-22, WW-23 and WW-30. US2 also needs WW-87, WW-88 and Q2. The suggested estimate of 3 points is not agreed.

**Alternatives.**
1. Keep one story and deliver it after WW-88.
2. Split it: WW-24a covers AC1, AC3, AC4 and AC5, and WW-24b covers AC2.

**Recommendation.** Split. The current-use half can ship as soon as booking exists, and it is not held up by the formula question.

**Blocking?** Non-blocking.
**Who decides.** The team and the PO, in Jira.

**Outcome (2026-12-07).**
- **Decision:** the "Recommendation: Split" above is superseded. **One story, two phases**: Phase 1 current quota usage (AC1, AC3, AC4, AC5; WW-22, WW-23, WW-30); Phase 2 historical usage (AC2; also WW-87/WW-88). Intermediate PRs allowed; the story is done only when all five ACs are verified.
- **Provenance:** Reviewer decision (both review versions). Jira dependencies are updated only through the team process.
- **Status:** Decided by reviewer. Non-blocking.

## Q5. How is "at full quota" shown, and what about use above the quota?

**Context and source.** AC3 says "at its full quota is highlighted". BR2 allows current use to *exceed* a lowered quota.

**Alternatives.**
1. Treat `use >= quota` as one "full" state.
2. Use three states: below, full (`use == quota`) and over (`use > quota`, labelled "over quota after a quota change").
3. Highlight full only, and show over-quota without a highlight.

**Recommendation.** Alternative 2. It is accurate and costs only one label. Every state is shown as text plus an icon, never colour alone (WCAG 1.4.1).

**Blocking?** It blocks implementation of AC3's over-quota case.
**Who decides.** The PO, with the UI decided by the team.

**Outcome (2026-12-07).**
- **Decision:** Alternative 2, compared with the **effective quota** (XD-07): Below quota, Full quota (usage = effective > 0), Over quota (usage > effective), plus **No capacity** (effective 0, usage 0). Percentage uncapped, one decimal, absent when effective is 0. Text + icon, never colour alone.
- **Provenance:** Full highlight: Official requirement (AC3). Over / No capacity and labels: Reviewer decision, **Pending PO approval** (PO-24-4).
- **Example:** spec E3 (4 / 3 = 133.3 %, Over quota), E5 (0 / 0 No capacity; 2 / 0 Over quota).
- **Status:** Decided by reviewer, pending PO approval of the labels. Non-blocking for Phase 1 code (labels are text).

## Q6. Who may see department usage?

**Context and source.** The Jira summary and UC10 name the client manager. UC10 also lists the operator. `TenantContextFilter` gives `FLEET_MANAGER` and `TECHNICIAN` the all-organizations scope (`app/backend/src/main/java/pt/ua/workwheels/iam/TenantContextFilter.java:37-38,73-74`). `ADMIN` gets no business access (`organization/api/Role.java`, ADR 0016).

**Alternatives.**
1. `CLIENT_MANAGER` only. Every other role gets 403.
2. `CLIENT_MANAGER` for its own organization, and `FLEET_MANAGER` for any organization through an explicit organization parameter.

**Recommendation.** Alternative 1 for this story. AC5's "only my organization's departments" only makes sense for an organization-scoped caller. Operator views can be a separate story if the PO wants them.

**Blocking?** It blocks implementation (the authorization rule).
**Who decides.** The PO.

**Outcome (2026-12-07).**
- **Decision:** Alternative 1, `CLIENT_MANAGER` only, own organization, organization derived from the authenticated identity; no organization parameter. Every other role 403 (XD-14).
- **Provenance:** Reviewer decision, consistent with Jira AC5, UC10, ADR 0016 (XD-14, XD-16). Operator views would be a separate story.
- **Status:** Decided by reviewer. Not blocking.

## Q7. Departments without a quota, a quota of 0, and data that cannot be read

**Context.** AC4 assumes every department has a quota. Whether WW-23 gives every department a quota, a default, or allows "no quota" is WW-23's contract and is not yet defined. A quota of 0 would show "0 of 0": is that full? ADR 0013's rule "unavailable, never 0" is written for KPIs.

**Alternatives.**
1. Show the quota exactly as WW-23 returns it. For "no quota", show "no quota set" and no highlight. Show 0/0 as full.
2. Show 0/0 as "no capacity", without a highlight.

**Recommendation.** Follow WW-23's contract. Show "no quota set" as text. Treat 0/0 as not highlighted. Apply "unavailable, never 0" to this view as well.

**Blocking?** It blocks implementation of the edge cases. It does not block US1's main path.
**Who decides.** The WW-23 owner for the contract, and the PO for the display.

**Outcome (2026-12-07).**
- **Decision:** **there is no "no quota set" / unconfigured state.** Every department has a quota (WW-23); new departments start at `F` and General starts at 0 when `F = 0` (XD-07). The panel shows the **effective quota** and the configured one when different. Quota 0: "No capacity" (0 / 0) or Over quota if bookings were preserved. Missing data: "unavailable", never 0, per section (FR-014).
- **Provenance:** XD-07 (Reviewer decisions on initialization; Official BR2 cap). The current review report still allowed an unconfigured state "if WW-23 allows it"; the register decides there is none. Recorded below under "Register vs report".
- **Example:** spec E4 (4 / 4 Full quota, configured 5), E5.
- **Status:** Resolved by register (XD-07). Pending PO only for XD-07's own consequence (General starts at 0).

## Q8. Who owns the definition of "utilization"? (overlap with WW-90)

**Context.** WW-90 (business KPIs, another developer) computes utilization = time in use ÷ time active, using the trips from WW-88 and the active-time history from WW-91. Both stories read trips through `booking.api` in the `reporting` module. The danger is two formulas sharing one word, or two copies of the "trip time inside a period" calculation.

**Proposal.**
- **WW-90 owns the term "utilization"** and its formula, as defined in ADR 0013 and Table 4.3. WW-24 does not use the word for its own measure (see Q2).
- **One shared helper in `reporting`** clips trip intervals to a period, owned by whichever of WW-24 or WW-90 lands first, with the other reusing it. The trip query itself stays in `booking.api` (WW-88).
- WW-24's labels: "In use now" and "Quota" for current use, and "Use in period" for historical use (pending Q2).

**Blocking?** It is non-blocking for the spec. Agree it before either story implements its period computation.
**Who decides.** The team: the WW-24 and WW-90 owners. The PO only if the name changes.

**Outcome (2026-12-07).**
- **Decision:** proposal accepted. WW-90 owns "utilization" (ADR 0013, Table 4.3). WW-24 never uses the word. Labels: `Current quota usage`, `Historical usage`, `Vehicle-hours`, `Completed trips` (the earlier "In use now" and "Use in period" are dropped: "In use now" suggests physical trips only). Clipping is a few lines of domain arithmetic; reuse WW-90's helper if it exists, otherwise no shared abstraction is created.
- **Provenance:** Reviewer decision; naming coordination with the WW-90 owner is an Engineering recommendation.
- **Status:** Decided by reviewer. Not blocking.

## Q9. `booking.api` count operation not yet agreed with the booking owner

**Context.** WW-30's design names `QUOTA_EXCEEDED` and the department-row lock, but no read operation that other modules can call. WW-24 needs "the number of simultaneous bookings per department at an instant" for every department of an organization.

**Recommendation.** Ask WW-30 to expose the BR2 counting predicate as a read operation in `booking.api`, with the shape defined in the WW-30 plan, so that enforcement and reporting share one predicate.

**Blocking?** It blocks implementation of US1.
**Who decides.** Engineering, with the WW-30 owner.

**Outcome (2026-12-07).**
- **Decision:** WW-30 exposes the BR2 counting predicate as a `booking.api` read (usage per department at an instant, attributed by the stored department). WW-24 never copies booking logic.
- **Provenance:** **Developer contract with WW-30** (Afonso Amorim, as WW-30 developer). Also listed in C7.
- **Status:** Open, blocking Phase 1 implementation; owner WW-30.

## Inconsistencies found

- **I-1. WW-39 has no case for AC4** ("no bookings shows 0 and its quota").
- **I-2. WW-39 case 4 says another organization's request "is refused".** AC5 says "only my organization's departments are returned". With an endpoint that takes no organization parameter, there is nothing to refuse: the data is simply filtered. The umbrella Test needs rewording when it is split.
- **I-3. "Utilization" is used without a department formula.** It appears in WW-39's title ("utilization accuracy"), in WW-39 case 2, in AC2, in US04's title (`doc/content/requirements/user-stories/us04.md`) and in persona scenario S3. The only approved formula is the vehicle formula owned by WW-90 (ADR 0013, Table 4.3). The Spec crosswalk also maps WW-24 to "Table 4.3 KPIs".
- **I-4. Dependencies disagree.** Jira WW-24 says "Depends on WW-23, WW-30" and only "relates to" WW-88, with no link to WW-22. The shared ownership matrix lists WW-22 as a provider (departments, BR19), and historical use cannot be built without WW-88.
- **I-5. The `department` table has no row-level security.** It is a tenant-owned table (`V3__identity.sql:12-17`), but V7 protects only `vehicle` and `vehicle_attribute` (`V7__tenant_row_level_security.sql:8-9,17-18`). ADR 0016 says tenant-owned tables need a policy. Which story adds it (WW-22 is the natural owner) is not stated.
- **I-6. SLO5 is unclear.** It covers "the user dashboard and KPI endpoints", and the Spec crosswalk attaches SLO5 to WW-24. Whether the department-usage endpoint is a "KPI endpoint" is not stated.
- **I-7. US04 in the repo is older than Jira.** `us04.md` (AC2: "usage is recomputed for that period") and Jira AC2 ("historical utilization… shown separately from current use") read differently. Jira is the authority. The repo page is stale.
- **I-8. Early returns are undefined in the Spec.** BR2 counts booking intervals, while Table 3.8 says a no-show or cancel "releases vehicle/quota". Neither says what a trip that *ends early* does to the quota slot (Q1).


**Outcome for the inconsistencies (2026-12-07).**
- I-1, I-2: confirmed; correction requested from QA in [traceability.md](traceability.md) (atomic Tests, AC4 added, case 4 reworded to "only my organization's departments are returned"). Status: Open, non-blocking, owner QA.
- I-3: resolved for WW-24 by the naming in Q8 (no "utilization"). WW-39 title and US04 wording fix: Open, non-blocking, owner QA/PO.
- I-4: Phase 1 depends on WW-22, WW-23, WW-30; Phase 2 adds WW-87/WW-88 (XD-20). Jira links changed only through the team process. Open, non-blocking.
- I-5: WW-22 owns RLS on `organization`, `department`, `membership`, `invitation` (XD-16). Resolved by register; WW-24 consumes it.
- I-6: SLO5 applied to this endpoint as a target (Engineering recommendation); team confirmation Open, non-blocking.
- I-7: Jira is the authority; `us04.md` is stale. Non-blocking.
- I-8: answered by PO-24-1 (early return frees at the actual end), Pending PO approval.

## Cross-story review (2026-12-07)

Recorded after all nine I4 specs were drafted. These are coherence notes. None is a decision; each needs review with the stories named.

- C6: **Row-level security for `organization`, `department` and `membership`.** WW-22 Q10, WW-23 RQ-15 and WW-24 I-5 each found that these tables have no RLS (V7 covers only vehicle tables). Recommendation: WW-22 owns it, together with the system-scope refactor of identity lookups (WW-22 research R6), so that WW-23 and WW-24 consume it and do not each add policies.
- C7: **Requests to the booking owner (WW-30/WW-31/WW-87, another developer), to agree as one package:**
  - `reassignFutureBookings(vehicleId, reason, requestedAt)` (WW-91 C4);
  - cancel a person's future bookings free of charge with quota released, plus a `FOR SHARE` on the account row in booking and trip start (WW-86);
  - simultaneous use per department with the same predicate as quota enforcement (WW-24 Q9);
  - booking stores `department_id` at acceptance and never changes it, and reads membership `FOR SHARE` (WW-22, BR19);
  - which rule values a booking snapshots and when (WW-23 RQ-10);
  - booking calls `UseRulesApi.lockQuota` (WW-23);
  - trip start calls `VehicleHubs.leaveHub` (WW-105, D-05).

**Outcome for C6/C7 (2026-12-07).**
- C6: resolved by register XD-16: WW-22 coordinates RLS for `organization`, `department`, `membership`, `invitation`; WW-23 and WW-24 consume it. ("Q10" above is WW-22's RLS question number, quoted as history; it is not an eligibility authority.)
- C7: the WW-24 item (usage per department with the enforcement predicate) is a Developer contract with WW-30 (Q9 outcome). The other items belong to the stories named and to XD-08, XD-09, XD-11, XD-13.

## PO items for WW-24 (2026-12-07)

Each needs **Afonso Amorim as PO**. None is approved yet.

| ID | Question for the PO | Reviewer proposal | Concrete example |
| --- | --- | --- | --- |
| PO-24-1 (XD-22) | When does a booking stop consuming quota if the trip ends early or late? | Early completion frees at the actual end; lateness, grace, full-hub allowance and Overdue do not extend the counted interval; accepted extensions use the new interval. Also binds WW-30's predicate. | Booking 09:00–11:00 returned 09:45 → free from 09:45. Booking ending 09:50 still out at 10:00 → not counted at 10:00. |
| PO-24-2 | What is a department's historical usage? | Vehicle-hours from actual times, clipped to the period, plus completed trips counted once in the period of their actual end; no percentage. | Radiology, November 2026: 4.5 h, 3 trips; a trip 30 Nov 23:30 – 1 Dec 00:30 gives 0.5 h to each month and counts as a December trip. |
| PO-24-3 | Which calendar and default period? | Europe/Lisbon; presets Last 7 days, Last 30 days, This month, Last month (default), Custom; max one year. | "Last month" on 7 Dec 2026 = 1–30 Nov 2026. |
| PO-24-4 | How are states named? | Below quota, Full quota, Over quota, No capacity, Unavailable. | 4 / 3 → "Over quota (quota lowered)", 133.3 %. |
| XD-19 | Are Recovered trips in historical usage? | Excluded (see next section). | 10.5 h vs 4.5 h below. |

## XD-19 Recovered trips (changed decision)

- **Original review version (first report):** historical usage **included** Recovered trips, "after effective closure by the operator": a recovered trip counted until the operator closed it.
- **Current review version (instruction of 2026-12-07):** Recovered trips are **excluded**.
- **Reason for the change:** there is no approved definition of the actual usage time of a recovered trip. The Product Specification says a trip is "recovered when operator closes after recovery" and ADR 0012 captures the deposit on closure; the closure instant marks an administrative step, not the moment use ended (the vehicle may have been parked for hours before recovery).
- **Consequence:** a department's vehicle-hours omit long unreturned uses, which are exactly the costly ones. Example (spec E6): Radiology, November 2026, three completed trips of 2 h, 1.5 h and 0.5 h, a fourth trip 30 Nov 23:30 – 1 Dec 00:30, and one Recovered trip booked 14:00–16:00 on 20 Nov, started 14:00, Overdue from 18:00 (overdue factor 2), closed by the operator at 20:00.
  - Excluded (current): **4.5 vehicle-hours, 3 completed trips**.
  - Included (original): **10.5 vehicle-hours, 4 trips** (+6 h counted to closure).
  - The page states "Recovered (unreturned) trips are not included" so the gap is visible. WW-90 / ADR 0013 fleet KPIs are separate and not changed. Phase 2 no longer depends on WW-118.
- **Provenance:** Reviewer decision changed during the review. **Pending PO validation** (Afonso as PO).
- **Status:** Decided by reviewer, pending PO validation. Blocks only the Phase 2 acceptance, not Phase 1.

## Diff between the two review report versions

Other decisions that changed between the original report (`WW-24-relatorio-original.md`) and the current instruction:

| Topic | Original version | Current version | Spec now | Provenance |
| --- | --- | --- | --- | --- |
| Recovered trips | included until operator closure | excluded | excluded | XD-19, Pending PO validation |
| Unconfigured quota | "Not configured" state shown | only if WW-23 allows it | no such state (register XD-07) | Register wins |
| Quota compared with | "current quota" | quota (unchanged wording) | effective quota, configured shown when different | XD-07 |
| Presets | This month, Last month, Last 7 days, Custom | adds **Last 30 days** | five options, Last month default | Reviewer decision, Pending PO approval |
| Phase 2 dependencies | WW-87, WW-88, WW-118 | WW-88 | WW-87, WW-88 (actual start comes from WW-87); WW-118 dropped | follows XD-19 |
| Trip-count-by-end rule | "proposed convention, to confirm" | stated as instruction | stated, still Pending PO approval (PO-24-2) | Reviewer decision |
| Cross-check test | "view shows full when next booking refused" | equivalent intervals, all other booking conditions satisfied | as current | Engineering recommendation |
| Remaining slots (`quota − usage`) | shown | not mentioned | not shown (KISS; would suggest a future booking fits) | Engineering recommendation |
| Unchanged | one story / two increments; CLIENT_MANAGER only; Lisbon; one-year max; REPEATABLE READ; overtime cap does not cap duration; no percentage history | | kept | |

## Register vs report (2026-12-07)

- **Unconfigured quota:** report §5 keeps a conditional "not configured" state; register XD-07 and the coordinator say there is none. Spec follows the register.
- **Effective quota:** report says "quota"; XD-07 requires the effective quota, with configured shown when different. Spec follows the register. WW-23's proposed contract has a single read-only quota for reporting, so exposing effective (or `F`) is a **Developer contract with WW-23**.
  - Outcome (2026-12-07, after independent review): WW-23 now publishes WW-23's `UseRulesApi.quotaOf(departmentId)` → `DepartmentQuota{configuredQuota, allocatedVehicles, effectiveQuota}` (WW-23 contract, commit f8bf3c0). WW-24 cites it and uses `effectiveQuota` as given; the reporting-side `min(configured, F)` fallback and its risk row were removed. T003 is now a confirmation. Status: Developer contract with WW-23, agreed in the WW-23 contract text, not yet built.
- **HTTP codes:** spec follows XD-14 (401, 403, 422 `VALIDATION_FAILED` only for bad periods; no 404/409 on this endpoint).

