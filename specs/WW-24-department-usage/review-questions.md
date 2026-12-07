> Status: Draft for review, not approved. Prepared 2026-12-07.

# WW-24 — Open decisions and inconsistencies

Each section is one open decision. The recommendations are only recommendations. Nothing here is approved until the named decider says so.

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

## Q4. Should WW-24 be split into "current" and "historical"?

**Context.** US1 needs WW-22, WW-23 and WW-30. US2 also needs WW-87, WW-88 and Q2. The suggested estimate of 3 points is not agreed.

**Alternatives.**
1. Keep one story and deliver it after WW-88.
2. Split it: WW-24a covers AC1, AC3, AC4 and AC5, and WW-24b covers AC2.

**Recommendation.** Split. The current-use half can ship as soon as booking exists, and it is not held up by the formula question.

**Blocking?** Non-blocking.
**Who decides.** The team and the PO, in Jira.

## Q5. How is "at full quota" shown, and what about use above the quota?

**Context and source.** AC3 says "at its full quota is highlighted". BR2 allows current use to *exceed* a lowered quota.

**Alternatives.**
1. Treat `use >= quota` as one "full" state.
2. Use three states: below, full (`use == quota`) and over (`use > quota`, labelled "over quota after a quota change").
3. Highlight full only, and show over-quota without a highlight.

**Recommendation.** Alternative 2. It is accurate and costs only one label. Every state is shown as text plus an icon, never colour alone (WCAG 1.4.1).

**Blocking?** It blocks implementation of AC3's over-quota case.
**Who decides.** The PO, with the UI decided by the team.

## Q6. Who may see department usage?

**Context and source.** The Jira summary and UC10 name the client manager. UC10 also lists the operator. `TenantContextFilter` gives `FLEET_MANAGER` and `TECHNICIAN` the all-organizations scope (`app/backend/src/main/java/pt/ua/workwheels/iam/TenantContextFilter.java:37-38,73-74`). `ADMIN` gets no business access (`organization/api/Role.java`, ADR 0016).

**Alternatives.**
1. `CLIENT_MANAGER` only. Every other role gets 403.
2. `CLIENT_MANAGER` for its own organization, and `FLEET_MANAGER` for any organization through an explicit organization parameter.

**Recommendation.** Alternative 1 for this story. AC5's "only my organization's departments" only makes sense for an organization-scoped caller. Operator views can be a separate story if the PO wants them.

**Blocking?** It blocks implementation (the authorization rule).
**Who decides.** The PO.

## Q7. Departments without a quota, a quota of 0, and data that cannot be read

**Context.** AC4 assumes every department has a quota. Whether WW-23 gives every department a quota, a default, or allows "no quota" is WW-23's contract and is not yet defined. A quota of 0 would show "0 of 0": is that full? ADR 0013's rule "unavailable, never 0" is written for KPIs.

**Alternatives.**
1. Show the quota exactly as WW-23 returns it. For "no quota", show "no quota set" and no highlight. Show 0/0 as full.
2. Show 0/0 as "no capacity", without a highlight.

**Recommendation.** Follow WW-23's contract. Show "no quota set" as text. Treat 0/0 as not highlighted. Apply "unavailable, never 0" to this view as well.

**Blocking?** It blocks implementation of the edge cases. It does not block US1's main path.
**Who decides.** The WW-23 owner for the contract, and the PO for the display.

## Q8. Who owns the definition of "utilization"? (overlap with WW-90)

**Context.** WW-90 (business KPIs, another developer) computes utilization = time in use ÷ time active, using the trips from WW-88 and the active-time history from WW-91. Both stories read trips through `booking.api` in the `reporting` module. The danger is two formulas sharing one word, or two copies of the "trip time inside a period" calculation.

**Proposal.**
- **WW-90 owns the term "utilization"** and its formula, as defined in ADR 0013 and Table 4.3. WW-24 does not use the word for its own measure (see Q2).
- **One shared helper in `reporting`** clips trip intervals to a period, owned by whichever of WW-24 or WW-90 lands first, with the other reusing it. The trip query itself stays in `booking.api` (WW-88).
- WW-24's labels: "In use now" and "Quota" for current use, and "Use in period" for historical use (pending Q2).

**Blocking?** It is non-blocking for the spec. Agree it before either story implements its period computation.
**Who decides.** The team: the WW-24 and WW-90 owners. The PO only if the name changes.

## Q9. `booking.api` count operation not yet agreed with the booking owner

**Context.** WW-30's design names `QUOTA_EXCEEDED` and the department-row lock, but no read operation that other modules can call. WW-24 needs "the number of simultaneous bookings per department at an instant" for every department of an organization.

**Recommendation.** Ask WW-30 to expose the BR2 counting predicate as a read operation in `booking.api`, with the shape defined in the WW-30 plan, so that enforcement and reporting share one predicate.

**Blocking?** It blocks implementation of US1.
**Who decides.** Engineering, with the WW-30 owner.

## Inconsistencies found

- **I-1. WW-39 has no case for AC4** ("no bookings shows 0 and its quota").
- **I-2. WW-39 case 4 says another organization's request "is refused".** AC5 says "only my organization's departments are returned". With an endpoint that takes no organization parameter, there is nothing to refuse: the data is simply filtered. The umbrella Test needs rewording when it is split.
- **I-3. "Utilization" is used without a department formula.** It appears in WW-39's title ("utilization accuracy"), in WW-39 case 2, in AC2, in US04's title (`doc/content/requirements/user-stories/us04.md`) and in persona scenario S3. The only approved formula is the vehicle formula owned by WW-90 (ADR 0013, Table 4.3). The Spec crosswalk also maps WW-24 to "Table 4.3 KPIs".
- **I-4. Dependencies disagree.** Jira WW-24 says "Depends on WW-23, WW-30" and only "relates to" WW-88, with no link to WW-22. The shared ownership matrix lists WW-22 as a provider (departments, BR19), and historical use cannot be built without WW-88.
- **I-5. The `department` table has no row-level security.** It is a tenant-owned table (`V3__identity.sql:12-17`), but V7 protects only `vehicle` and `vehicle_attribute` (`V7__tenant_row_level_security.sql:8-9,17-18`). ADR 0016 says tenant-owned tables need a policy. Which story adds it (WW-22 is the natural owner) is not stated.
- **I-6. SLO5 is unclear.** It covers "the user dashboard and KPI endpoints", and the Spec crosswalk attaches SLO5 to WW-24. Whether the department-usage endpoint is a "KPI endpoint" is not stated.
- **I-7. US04 in the repo is older than Jira.** `us04.md` (AC2: "usage is recomputed for that period") and Jira AC2 ("historical utilization… shown separately from current use") read differently. Jira is the authority. The repo page is stale.
- **I-8. Early returns are undefined in the Spec.** BR2 counts booking intervals, while Table 3.8 says a no-show or cancel "releases vehicle/quota". Neither says what a trip that *ends early* does to the quota slot (Q1).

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
