> Status: Draft — review consolidated 2026-12-07, team answers incorporated 2026-12-11; not approved. Pending: human approval of this spec and its plan (QA Manual §2.3), XD-07 (initial quota consequence), XD-08 (BR19 wording fix), XD-19 (Recovered trips), XD-22 (quota interval vs actual trip times, with PO-24-1), PO-24-1 (shared counting predicate), PO-24-2 (historical measure and trip-count convention), PO-24-3 (periods and time zone), PO-24-4 (panel states); developer contracts with WW-30, WW-23, WW-22, WW-88.

# Feature Specification: WW-24 — Department usage vs quota

**Feature branch:** `WW-24-department-usage`
**Created:** 2026-12-07 | **Review consolidated:** 2026-12-07 | **Status:** Draft, not approved
**Input:** Jira [WW-24](https://work-wheels-tqs.atlassian.net/browse/WW-24) (read 2026-12-07, last updated 2026-11-29), [Product Specification](https://docs.google.com/document/d/18p4Uql2_2QI4oAJW3QtpVEb1s9XcJhCKSQe9QsCZ5wk/edit) (Drive revision 2026-11-30), `doc/content/requirements/product-baseline.md` (2026-11-27), ADR 0001, 0002, 0003, 0010, 0012, 0013, 0016 on `origin/main` @ cf86b0f, PO decisions recorded in WW-107 (PR #80, not merged yet), the cross-story decision register (XD-nn, 2026-12-07) and the WW-24 review (2026-12-07).
**Requirements:** FR-C2, FR-C4 (partial), BR2, BR19, UC10; SLO5 (crosswalk). MoSCoW: Must.

## Summary

A client manager opens one page and sees two separate things for each department of their organization:

1. **Current quota usage**: how many of the department's bookings are simultaneous right now, next to the department's quota.
2. **Historical usage**: for a period they choose, how many **vehicle-hours** the department actually used and how many **completed trips** it had.

The view is read-only and lives in the `reporting` module. It is not WW-90's fleet utilization KPI (time in use ÷ time active, ADR 0013, Table 4.3), and it does not use the word "utilization" for its own figures.

The story stays one story, delivered in two phases:

- **Phase 1, current quota usage** (AC1, AC3, AC4, AC5): needs WW-22 (departments), WW-23 (quota) and WW-30 (bookings and the shared counting predicate).
- **Phase 2, historical usage** (AC2): also needs WW-87 and WW-88 (trips with actual start and end).

Implementation cannot start yet: none of the data it reads exists on `main`, and the counting predicate must first be agreed with the WW-30 owner. The review answered every open product question with a reviewer decision; the ones that add product behaviour still need PO approval and are listed in [review-questions.md](review-questions.md).

## Clarifications

### Session 2026-12-07 (review consolidated)

Each line states its provenance. "Pending PO approval" means the spec is written that way but the PO has not approved it.

- **Quota is simultaneous bookings, not vehicles on the road.** Official requirement (BR2, Spec §3.2.3). Half-open `[start, end)`, turnaround buffer excluded (BR2, BR22, ADR 0010). XD-07.
- **Current usage counts with WW-30's BR2 predicate, read through `booking.api`; WW-24 never copies booking logic.** Engineering recommendation; Developer contract with WW-30 (Afonso Amorim, as WW-30 developer). If WW-30's enforced predicate ends up different from the list below, WW-24 follows WW-30 and this spec is corrected.
- **What that predicate counts** (PO-24-1, register XD-22). Pending PO approval (Afonso Amorim, as PO), because the Product Specification does not define the early-return and late-return cases:
  - a Confirmed booking counts while its planned interval contains the instant, even before the trip starts;
  - cancelled bookings and no-shows released after 15 minutes free the quota (Official requirement: Table 3.8, D-10);
  - a trip completed before its planned end frees the quota at its actual end;
  - a late or Overdue trip does **not** extend the counted interval past the planned end;
  - an accepted extension (BR26, D-09) counts over the updated interval.
- **Effective quota.** The panel compares against the **effective quota** = min(configured quota, allocated vehicles `F`) and also shows the configured quota when the two differ. Reviewer decision (XD-07), built on BR2 ("quota at most the organization's allocated vehicles"). There is no "unconfigured quota" state: every department has a quota (WW-23, XD-07).
- **Attribution by the booking's stored department.** Official requirement (BR19, Spec §3.1, XD-08). Both current and historical usage use `department_id` stored on the booking at acceptance, never the employee's current department.
- **Historical usage = vehicle-hours plus completed trips, from actual start and end.** Reviewer decision, pending PO approval (PO-24-2). No historical percentage of quota, no quota history.
- **A trip counts once, in the period where it actually ended.** Reviewer decision, pending PO approval (PO-24-2). Its duration is clipped to each period it overlaps.
- **Recovered trips are excluded from historical usage.** Reviewer decision changed during the review, pending PO validation (XD-19). The first review version included them; see [review-questions.md](review-questions.md#xd-19-recovered-trips-changed-decision).
- **Periods:** presets Last 7 days, Last 30 days, This month, Last month (default) and a custom range; calendar Europe/Lisbon; at most one year per request. Reviewer decision and engineering recommendation, pending PO approval of the zone and default (PO-24-3).
- **Panel states:** Below quota, Full quota, Over quota, No capacity, Unavailable. Reviewer decision, pending PO approval of the labels (PO-24-4). AC3's highlight is Official requirement.
- **Access:** `CLIENT_MANAGER` only, own organization only, organization taken from the authenticated identity. Reviewer decision consistent with Jira AC5, UC10 and ADR 0016 (XD-14, XD-16).
- (on main) Lowering a quota keeps existing bookings, so usage can exceed the quota (BR2). Official requirement.
- (PO decision recorded in WW-107, PR #80 not merged yet) D-15: a trip can start from the booking start until start + 15 minutes; D-06 / P-2: a full hub adds 15 minutes once per trip; D-10: deactivation cancels future bookings and frees quota. They shape the input data only.

## User scenarios and testing

### User story 1 — Current quota usage (Priority: P1, Phase 1)

Rui, a client manager, opens the department usage page and sees, for each department, its current quota usage next to its quota. Departments at their full quota are highlighted with text and an icon, so he knows where capacity is short.

**Why this priority:** it is FR-C2's "views usage against them" and the core of the story. It needs only WW-22, WW-23 and WW-30.

**Independent test:** synthetic fixture with two organizations, several departments, booking intervals around a fixed "now" and one department transfer. Call the API as each organization's client manager and compare every department's (usage, effective quota, state) with values counted by hand.

**Acceptance scenarios** (one per Jira AC, same meaning):

1. *(AC1)* **Given** my organization has departments with quotas and some bookings that are simultaneous right now, **when** I open the department usage view, **then** each department shows its current quota usage next to its quota.
2. *(AC3)* **Given** a department whose current quota usage equals its quota, **when** the view loads, **then** that department is highlighted as at full quota.
3. *(AC4)* **Given** a department with no bookings, **when** the view loads, **then** it shows 0 and its quota.
4. *(AC5)* **Given** another organization also has departments, quotas and bookings, **when** I request department usage through the UI or directly through the API, **then** only my organization's departments are returned.

### User story 2 — Historical usage for a period (Priority: P2, Phase 2)

Rui picks a period (by default last month) and sees, for each department, the vehicle-hours used and the number of completed trips. The page states the exact period and keeps these figures apart from current quota usage.

**Why this priority:** it needs completed trips (WW-87 and WW-88).

**Independent test:** same fixture plus completed trips inside, outside and across the period boundaries, one Recovered trip, one trip by a transferred employee and one trip of the other organization. Compare each department's figures with hand-calculated values.

**Acceptance scenarios:**

1. *(AC2)* **Given** completed trips of my departments in a selected period, **when** I select that period, **then** historical usage (vehicle-hours and completed trips) is shown for each department separately from current quota usage, and the period is stated.

### Worked examples (inputs to the hand-calculated oracles)

**E1. Current usage, quota 3, at 10:00.** Radiology has effective quota 3.

| Booking | Planned interval | Counts at 10:00? | Why |
| --- | --- | --- | --- |
| A | 09:00–11:00, trip in progress | yes | interval contains 10:00 |
| B | 09:30–10:30, Confirmed, trip not started yet | yes | confirmed bookings count inside their window |
| C | 10:00–12:00, Confirmed | yes | starts exactly now (half-open) |
| D | 08:00–10:00, completed | no | ends exactly now; its 10-minute buffer does not count |
| E | 11:00–13:00, Confirmed | no | future |

Result: **3 / 3, 100 %, Full quota.**

**E2. Early return and late return.** Booking F 09:00–11:00 ends its trip at 09:45: from 09:45 it no longer counts. Booking G 08:00–09:50 is still out at 10:00 (grace period or Overdue): it does not count at 10:00, because lateness does not extend the counted interval. A manager may therefore see a vehicle physically out that is not in the quota figure. That is the intended meaning (PO-24-1, pending PO approval).

**E3. Quota lowered.** Quota 5 with usage 4, then lowered to 3: **4 / 3, 133.3 %, Over quota.** The four bookings stay valid (BR2). The bar is full; the number is not capped at 100 %.

**E4. Effective vs configured quota (XD-07).** Its own small organization C, with one department, Laboratory, so that every other example keeps quota ≤ `F` (XD-07). Configured quota 5; organization C's allocated vehicles drop from 6 to 4 (the two vehicles removed were idle). Effective quota is 4. With 4 simultaneous bookings the row shows **4 / 4, 100 %, Full quota (configured 5)**. When `F` rises back to 6, the row returns to 4 / 5 with no action from anyone.

**E5. Quota 0.** A new organization's General department starts with quota 0 while `F = 0` (XD-07), and keeps it when vehicles are allocated later, because quota is never raised automatically (WW-23 FR-003). In organization A (`F` = 20) General is therefore still 0 / 0. With no bookings: **0 / 0, No capacity**, no percentage. If the quota is lowered to 0 while 2 bookings are still running: **2 / 0, Over quota**, no percentage.

**E6. Historical usage, November 2026, Radiology.**

| Trip (actual times, Lisbon) | Status | Vehicle-hours in November | Completed trips in November |
| --- | --- | ---: | ---: |
| 5 Nov 09:00–11:00 | Completed | 2.0 | 1 |
| 10 Nov 14:00–15:30 | Completed | 1.5 | 1 |
| 15 Nov 10:00–10:30 | Completed | 0.5 | 1 |
| 30 Nov 23:30 – 1 Dec 00:30 | Completed | 0.5 | 0 (ends in December) |
| 20 Nov 14:00 – closed by operator 20:00 (booked 14:00–16:00) | Recovered | 0 (excluded, XD-19) | 0 |
| Cancelled booking, no-show | — | 0 | 0 |

Result: **4.5 vehicle-hours, 3 completed trips.** December gets the remaining 0.5 h and the fourth trip. Three vehicles used together for two hours make 6 vehicle-hours.

**E7. Transfer (BR19).** 10 Nov: an employee of Radiology books. 12 Nov: moved to Pharmacy. 15 Nov: makes that booked 2 h trip. 20 Nov: books and makes a 1 h trip. Result: Radiology 2 h, Pharmacy 1 h. The transfer changes nothing that was already attributed.

**E8. Daylight saving time.** In 2026, Lisbon moves to summer time on 29 March (that day has 23 hours) and back on 25 October (25 hours). A custom range covering only 25 October 2026 (`from=2026-10-25`, `to=2026-10-26`, exclusive) is `[2026-10-24T23:00Z, 2026-10-26T00:00Z)` = 25 hours; a trip 00:30–02:30 local time on 25 October lasts 3 real hours and counts 3 vehicle-hours. November is the easy case: Lisbon is on UTC, so `[2026-11-01, 2026-12-01)` = `[2026-11-01T00:00Z, 2026-12-01T00:00Z)`.

### Text mock of the panel

```text
Department usage — Hospital São João (organization A, 20 allocated vehicles)   as of 07 Dec 2026, 10:00

CURRENT QUOTA USAGE  (simultaneous bookings right now)
  Department     Usage / Quota                      State
  Radiology      3 / 3   [##########] 100 %         (!) Full quota
  Logistics      4 / 3   [##########] 133.3 %       (!!) Over quota (quota lowered)
  Pharmacy       1 / 5   [##--------]  20 %         Below quota
  Garden         0 / 2   [----------]   0 %         Below quota
  General        0 / 0   —                          No capacity

HISTORICAL USAGE  Period: [ Last month v ]  1 Nov 2026 – 30 Nov 2026 (Europe/Lisbon)
  Department     Vehicle-hours                      Completed trips
  Radiology      4.5   ######                       3
  Pharmacy       1.0   #                            1
  Garden         0.0                                0
  ...
  Recovered (unreturned) trips are not included.

Department usage — organization C (4 allocated vehicles; spec E4)
  Laboratory     4 / 4   [##########] 100 %         (!) Full quota (configured 5)

  If a source cannot be read, its section shows "Unavailable — try again later", never 0.
```

### Edge cases

- **Booking boundaries:** a booking starting exactly now counts; one ending exactly now does not; a booking that ended less than the turnaround buffer ago does not (BR2, BR22).
- **Inside the no-show window:** a Confirmed booking whose start has passed and whose trip has not started counts until it is released (BR21, D-15).
- **Trip running past its planned end, or Overdue:** does not count after the planned end (PO-24-1).
- **Trip ended early:** stops counting at its actual end (PO-24-1).
- **Accepted extension (BR26):** counts over the updated interval.
- **Quota lowered below usage:** Over quota; nothing is hidden or capped (BR2, E3).
- **Allocated vehicles below the configured quota:** compared against the effective quota; configured shown too (XD-07, E4).
- **Quota 0:** No capacity when usage is 0; Over quota when preserved bookings remain (E5).
- **Department transfer (BR19):** bookings keep their stored department (E7).
- **Department with no bookings:** 0 and its quota (AC4). Zero is shown only when the source answered and found nothing.
- **Organization with only the General department, or none listed:** the page shows what the department list returns; an empty list gets an empty-state message, not an error.
- **Period edges:** a trip crossing a boundary is clipped; it is counted as a completed trip only in the period where it ended; trips still running, Overdue and not closed, or Recovered are excluded; a range entirely in the future, `from >= to`, or longer than one year is refused (422).
- **DST:** periods are calendar dates in Europe/Lisbon converted to UTC instants; days can be 23 or 25 hours (E8).
- **Caller roles:** only `CLIENT_MANAGER`. Other roles get 403, including `FLEET_MANAGER` and `TECHNICIAN`, who have cross-organization scope in `TenantContextFilter`.
- **Source unavailable:** the affected section is marked unavailable; it never shows 0.

## Requirements

### Functional requirements

| ID | Requirement | Provenance and source |
| --- | --- | --- |
| FR-001 | The system MUST show, for each department of the caller's organization, its current quota usage and its effective quota, and its configured quota when different. | Official requirement (Jira AC1; FR-C2; UC10). Effective/configured: Reviewer decision, XD-07 |
| FR-002 | Current quota usage MUST be the number of the department's bookings that consume quota at one instant `asOf`, computed by WW-30's BR2 counting predicate through `booking.api`. WW-24 MUST NOT re-implement it. | Official requirement (BR2; ADR 0003, 0010; Spec §3.2.2–3.2.3). Reuse: Engineering recommendation; Developer contract with WW-30 |
| FR-003 | The shared predicate counts: Confirmed bookings whose planned interval contains `asOf` (also before trip start), in-progress trips within their planned or extended interval; it does not count cancelled bookings, released no-shows, trips after their actual end, or any time after the planned end of a late or Overdue trip. The turnaround buffer never counts. | BR2, BR21, BR22, BR26 (Official requirement) + early/late cases: Pending PO approval (PO-24-1; XD-22, Pending PO approval, Developer contract with WW-30) |
| FR-004 | Both current and historical usage MUST be attributed to the department stored on the booking at acceptance, never to the employee's current department. | Official requirement (BR19; Spec §3.1; WW-22 AC3; XD-08) |
| FR-005 | Each department MUST show one state: Below quota (usage < effective quota), Full quota (usage = effective quota > 0), Over quota (usage > effective quota), No capacity (effective quota = 0 and usage = 0). Full and Over MUST be highlighted with text and an icon, never colour alone. | Full highlight: Official requirement (Jira AC3; WCAG 2.2 AA 1.4.1 per QA Manual). Over, No capacity: Reviewer decision, Pending PO approval (PO-24-4) |
| FR-006 | A department with no bookings MUST show 0 together with its quota. | Official requirement (Jira AC4) |
| FR-007 | Percentage = usage ÷ effective quota × 100, one decimal, not capped at 100 %; no percentage when effective quota is 0. | Reviewer decision |
| FR-008 | For a selected period the system MUST show, per department, vehicle-hours = Σ max(0, min(actualEnd, periodEnd) − max(actualStart, periodStart)) over its completed trips, summed in whole seconds and converted to hours only for display, and completed trips = number of its completed trips with periodStart ≤ actualEnd < periodEnd. Shown separately from current usage, with the period stated. | Jira AC2 (Official requirement). Measure and convention: Reviewer decision, Pending PO approval (PO-24-2) |
| FR-009 | Historical usage MUST include only Completed trips. It MUST exclude trips still in progress, Overdue trips not closed, Recovered trips, cancelled bookings and no-shows. | Reviewer decision, Pending PO validation (XD-19, PO-24-2) |
| FR-010 | Periods: presets Last 7 days, Last 30 days, This month, Last month (default) and a custom date range; dates are Europe/Lisbon calendar dates, half-open `[from, to)`, converted to UTC instants; `from < to`; at most one year; a range entirely in the future is refused. The UI turns every preset into `from`/`to`; the backend has one period logic. Changing the period never changes current usage. | Reviewer decision + Engineering recommendation, Pending PO approval of zone and default (PO-24-3) |
| FR-011 | The view and its API MUST return only the caller's organization's data. The organization comes from the authenticated identity; no request parameter selects it. | Official requirement (Jira AC5; BR17; ADR 0002, 0016; XD-16) |
| FR-012 | Only `CLIENT_MANAGER` MAY view department usage. | Reviewer decision (Jira summary, UC10), XD-14 |
| FR-013 | The feature MUST NOT change any data. | Official requirement (Jira "`reporting` is read-only"; ADR 0001) |
| FR-014 | When a source cannot be read, the affected section MUST be shown as unavailable, never as 0. | Reviewer decision (rule of ADR 0013 applied by analogy) |
| FR-015 | The endpoint SHOULD meet p95 below 800 ms with 25 concurrent users on the SLO population. | SLO5 (Official requirement for "dashboard and KPI endpoints"); applying it to this endpoint is an Engineering recommendation (I-6). Target, not a measured result |

### Key entities (read, never written here)

- **Department** (owned by `organization`, WW-22): id, organization, name.
- **Department quota** (owned by `organization`, WW-23): configured value and effective value (XD-07).
- **Booking** (owned by `booking`, WW-30): stored department, planned interval, status, actual end when the trip ended.
- **Trip** (owned by `booking`, WW-87/WW-88): actual start, actual end, final status, booking department.
- **Department usage** (computed by `reporting`, this story): see [data-model.md](data-model.md).

## Success criteria

- **SC-001:** On the shared synthetic fixture, every department's usage, effective quota and state match the hand-counted oracle, including boundary, buffer, release, early-return, late-return and transfer rows.
- **SC-002:** On the same fixture, organization A's client manager receives none of organization B's data through the API, and B's none of A's.
- **SC-003:** Full and Over quota are perceivable without colour, and the page has no axe violations at WCAG 2.2 AA.
- **SC-004:** Historical vehicle-hours and completed trips match the hand-calculated values (E6, E7, E8) for every department and period of the fixture.
- **SC-005:** The endpoint's p95 is below 800 ms for 25 concurrent users on 3 organizations, 6 departments, 60 vehicles and 10,000 bookings (SLO5 target).

## Out of scope / owned by other stories

- Creating and editing departments and moving employees: WW-22.
- Setting quotas, effective-quota rule and rules: WW-23.
- Enforcing quotas in booking, the counting predicate itself, the "last quota slot" case (WW-112) and refusal codes: WW-30 (WW-31 for changes).
- Starting and ending trips: WW-87 and WW-88. Closing Recovered trips: WW-118.
- Fleet KPIs (utilization = time in use ÷ time active, availability, uses per vehicle per day, mean time to repair): WW-90.
- Technical metrics: WW-117. Charges per department: WW-118 and billing.
- Quota history, historical quota percentages, monthly snapshots, exports, alerts, editing quotas from this page.

## Dependencies

Shapes are defined by the producer story. This spec cites them and does not redefine them.

| Contract | Direction | Owner | Status | Needed for |
| --- | --- | --- | --- | --- |
| Departments of the caller's organization (id, name) in `organization.api`, tenant-scoped, with RLS on `department` | consumed | WW-22 (RLS per XD-16) | Not built. `department` table exists (`V3__identity.sql`) without RLS (V7 covers only vehicle tables) | Phase 1, 2 |
| Department quota read, **configured and effective** (XD-07) | consumed | WW-23 | Published in WW-23 `contracts/organization-api-rules-and-quota.md` (commit f8bf3c0): `UseRulesApi.quotaOf(departmentId)` → `DepartmentQuota{configuredQuota, allocatedVehicles, effectiveQuota}`, read-only, no lock. Not built (Developer contract with WW-23) | Phase 1 |
| Quota usage per department at an instant, with the BR2 enforcement predicate | consumed | WW-30 (Afonso Amorim) | Not built; to agree (Developer contract with WW-30) | Phase 1 |
| Booking stores `department_id` at acceptance (BR19) | consumed | WW-30, with WW-22 for the transfer | Not built (XD-08, XD-09) | Phase 1, 2 |
| Completed trips overlapping a period: actual start, actual end, booking department, final status | consumed | WW-88 (in the booking module owned by WW-30) | Not built; to agree (Developer contract with WW-88) | Phase 2 |
| Tenant scope (`TenantContext`, `TenantContextFilter`, RLS) | consumed | existing (ADR 0016) | On main | all |
| `GET /api/v1/department-usage` ([contract](contracts/department-usage-api.md)) | **provided** | WW-24 | Proposed, pending review | frontend |

**Order (XD-20):** WW-22, WW-23 and WW-30 → **Phase 1**; WW-87 and WW-88 → **Phase 2**. WW-118 is not needed, because Recovered trips are excluded (XD-19).
