> Status: Draft for review, not approved. Prepared 2026-12-07.

# Feature Specification: WW-24 — Department usage vs quota

**Feature branch:** `WW-24-department-usage`
**Created:** 2026-12-07 | **Status:** Draft for review, not approved
**Input:** Jira [WW-24](https://work-wheels-tqs.atlassian.net/browse/WW-24) (read 2026-12-07, last updated 2026-11-29), [Product Specification](https://docs.google.com/document/d/18p4Uql2_2QI4oAJW3QtpVEb1s9XcJhCKSQe9QsCZ5wk/edit) (Drive revision 2026-11-30), `doc/content/requirements/product-baseline.md` (2026-11-27), ADR 0001, 0002, 0003, 0010, 0013, 0016 on `origin/main` @ cf86b0f.
**Requirements:** FR-C2, FR-C4 (partial), BR2, BR19, UC10; SLO5 (crosswalk). MoSCoW: Must.

## Summary

A client manager sees, for each department of their organization, how many vehicles it is using right now next to its quota, and, separately, how much it used over a period they select. The view is read-only and lives in the `reporting` module.

**Implementation is blocked.** None of the data it reads exists yet: departments as a managed list (WW-22), department quotas (WW-23), bookings (WW-30) and completed trips (WW-88). The spec is as complete as the approved sources allow. The open product decisions are marked `[NEEDS CLARIFICATION]` and are written up in [review-questions.md](review-questions.md).

The most important open point is that the word "utilization" already has an approved formula: time in use ÷ time active (ADR 0013, Spec Table 4.3). That formula is about vehicles, and it belongs to WW-90's KPIs. It does not say what a *department's* historical use is. WW-24 must not invent a second formula under the same name (Q2, Q8).

## Clarifications

No decision specific to this story has been approved yet. Only the following decided inputs apply, each with its tier from the shared brief:

- (a) On main: quota is a simultaneous-use limit, not historical utilization (Spec §3.2.3; BR2). The quota counts the unbuffered, half-open booking intervals. The turnaround buffer does not count, and adjacent intervals are not simultaneous (BR2, ADR 0010, Spec §3.2.2).
- (a) On main: a booking keeps its original department for quota attribution after the employee moves (BR19; Spec §3.1 "The booking retains the original department for quota and charge attribution").
- (a) On main: a lowered quota keeps existing bookings, so current use can exceed the quota (BR2).
- (a) On main: the booking lifecycle is Confirmed → InProgress → (Overdue) → Completed/Recovered; Cancelled and Released end a booking without a trip (`doc/content/requirements/diagrams/booking-trip-lifecycle.mmd:1-15`, Spec §3.3.2).
- (a) On main: another organization's resources are never exposed. Errors use Problem Details with a stable `code` (ADR 0016).
- (b) PO decision, recorded only in PR #80: D-15 says a booked trip can start from the booking start until start + 15 minutes (no-show), with no early start.
- (b) PO decision, recorded only in PR #80: D-06 and P-2 add 15 minutes to the grace period once per trip when the trip meets a full hub. A trip that is InProgress after its planned end is therefore a real, decided case (see Q1).
- (b) PO decision, recorded only in PR #80: D-10 says that deactivating an account cancels its future bookings and frees quota. It affects the input data only, not this view.

## User scenarios and testing

### User story 1 — Current use against quota (Priority: P1)

Rui, a client manager, opens the department usage view and sees each of his departments with the number of vehicles in simultaneous use right now next to the quota. Full departments are highlighted, so he knows where capacity is short.

**Why this priority:** it is FR-C2's "views usage against them" and the core of the story. It needs only WW-22, WW-23 and WW-30.

**Independent test:** use a synthetic fixture with two organizations, several departments, committed booking intervals around a fixed "now", and one department transfer. Call the API as each organization's client manager and compare every department's (current use, quota) pair with values counted by hand.

**Acceptance scenarios** (one per Jira AC, same meaning):

1. *(AC1)* **Given** my organization has departments with quotas and some bookings that are simultaneous right now, **when** I open the department usage view, **then** each department shows its current concurrent use next to its quota.
2. *(AC3)* **Given** a department whose current concurrent use equals its quota, **when** the view loads, **then** that department is highlighted as at full quota.
3. *(AC4)* **Given** a department with no bookings, **when** the view loads, **then** it shows 0 and its quota.
4. *(AC5)* **Given** another organization also has departments, quotas and bookings, **when** I request department usage through the UI or directly through the API, **then** only my organization's departments are returned.

### User story 2 — Historical use for a period (Priority: P2)

Rui selects a period, for example last month, and sees how much each department used in it. The view states the period and keeps this figure clearly separate from current use.

**Why this priority:** it needs completed trips (WW-88), and the measure itself is an open product decision (Q2).

**Independent test:** use the same fixture plus completed trips inside, outside and across the period boundaries, including one trip by an employee who moved department. Compare each department's figure with a hand-calculated value of the formula, once the formula is decided.

**Acceptance scenarios:**

1. *(AC2)* **Given** completed trips of my departments in a selected period, **when** I select that period, **then** historical use is shown for each department separately from current use, and the period is stated. `[NEEDS CLARIFICATION: Q2 — the measure and its formula]`

### Edge cases

- **Booking boundaries:** a booking whose interval starts exactly now counts; one that ends exactly now does not (half-open, BR2). A booking that ended less than the turnaround buffer ago does not count (buffer excluded, BR2/BR22).
- **Within the no-show window:** a Confirmed booking whose start has passed but whose trip has not started counts while its interval covers now, until it is Released (BR21). Cancelled and Released bookings never count.
- **Trip running past its planned end:** a trip that is still InProgress after its planned end, or Overdue. `[NEEDS CLARIFICATION: Q1 — does it still count towards current use?]`
- **Trip ended before its planned end:** `[NEEDS CLARIFICATION: Q1 — does the slot free at the actual end or the planned end?]`
- **Extended trip** (BR26): it counts over its extended interval. This depends on how WW-30/WW-31 store the extension, and is covered by Q1's rule that the view counts exactly what booking enforcement counts.
- **Quota lowered below current use** (BR2): current use is greater than the quota. `[NEEDS CLARIFICATION: Q5 — highlighted as full, shown as over quota, or something else]`
- **Department transfer** (BR19): a booking made before the move counts in the old department until it ends. A booking made after the move counts in the new one.
- **Department with no quota configured, or a quota of 0:** depends on the WW-23 contract. `[NEEDS CLARIFICATION: Q7]`
- **Department with no bookings:** shows 0 and its quota (AC4).
- **Organization with no departments:** an empty list with an empty-state message, not an error.
- **Period edge cases:** a period whose end is before its start, a period in the future, a trip that straddles a period boundary, a trip still running at the end of the period, and which time zone defines the period. `[NEEDS CLARIFICATION: Q2, Q3]`
- **Caller roles:** a fleet manager or technician has cross-organization scope (`app/backend/src/main/java/pt/ua/workwheels/iam/TenantContextFilter.java:37-38,73-74`). `[NEEDS CLARIFICATION: Q6 — may operators see any organization's department usage?]`
- **Missing source data:** if quota or booking data cannot be read, the view says "unavailable" and never shows 0. This mirrors ADR 0013's rule for KPIs, which the team should confirm applies here (Q7).

## Requirements

### Functional requirements

| ID | Requirement | Source |
| --- | --- | --- |
| FR-001 | The system MUST show, for each department of the caller's organization, its current concurrent use and its quota. | Jira AC1; FR-C2; UC10 |
| FR-002 | "Current concurrent use" MUST be the number of the department's bookings that are simultaneous at the moment of the request, under exactly the rule booking uses to enforce the quota: unbuffered, half-open intervals, attributed to the booking's own department. | BR2; ADR 0003, 0010; Spec §3.2.2–3.2.3 |
| FR-003 | Which booking and trip states count as "in use" at that moment MUST be the same set booking counts for BR2. Confirmed bookings whose interval covers the moment, and InProgress trips within their booked interval, count. Cancelled, Released, Completed and Recovered bookings do not. `[NEEDS CLARIFICATION: Q1 — InProgress past the planned end, Overdue, and trips ended early]` | Spec §3.3.2; booking-trip-lifecycle.mmd; BR21 |
| FR-004 | A booking MUST count against the department it was made for, even after the employee moves to another department. A booking made after the move MUST count against the new department. | BR19; Spec §3.1; WW-22 AC3 |
| FR-005 | A department whose current use equals its quota MUST be visibly highlighted as at full quota. The highlight MUST NOT rely on colour alone. `[NEEDS CLARIFICATION: Q5 — display when use exceeds quota]` | Jira AC3; BR2; WCAG 2.2 AA 1.4.1 (QA Manual) |
| FR-006 | A department with no bookings MUST show 0 together with its quota. | Jira AC4 |
| FR-007 | For a selected period, the system MUST show each department's historical use, separately from current use and labelled with the period. `[NEEDS CLARIFICATION: Q2 — measure, formula and name; Q3 — period rules]` | Jira AC2; FR-C4 (partial); Spec §3.2.3 |
| FR-008 | Historical use MUST be computed from completed trips, attributed to the department of the trip's booking. `[NEEDS CLARIFICATION: Q2 — whether trips running at the end of the period count, and how a trip that crosses the period boundary counts]` | Jira "Depends on" (WW-88); BR19; Spec §3.1 |
| FR-009 | The view and its API MUST return only the caller's organization's departments and figures. Another organization's data MUST never appear, and an id belonging to another organization MUST be indistinguishable from an unknown id. | Jira AC5; BR17; ADR 0002, 0016 |
| FR-010 | Only a client manager MAY view their organization's department usage. `[NEEDS CLARIFICATION: Q6 — operator roles]` | Jira summary ("Client managers see…"); UC10; ADR 0014 roles |
| FR-011 | The feature MUST NOT change any data. | Jira "`reporting` is read-only"; ADR 0001 |
| FR-012 | When quota or booking data cannot be read, the affected value MUST be shown as unavailable, never as 0. | ADR 0013 (KPI rule, applied by analogy, pending Q7) |
| FR-013 | The view's endpoint SHOULD meet SLO5: p95 below 800 ms with 25 concurrent users on the representative population. | SLO5; crosswalk WW-24 → SLO5 (whether this counts as a "KPI endpoint" is inconsistency I-6) |

### Key entities (read, never written here)

- **Department** (owned by `organization`, WW-22): id, organization, name.
- **Department quota** (owned by `organization`, WW-23): the maximum number of simultaneous bookings for a department.
- **Booking** (owned by `booking`, WW-30): department attributed at creation, interval, status.
- **Trip** (owned by `booking`, WW-87/WW-88): actual start and end of use, linked to one booking.
- **Department usage** (computed by `reporting`, this story): department, quota, current use, full-quota indicator, and optionally the period and historical figure.

## Success criteria

- **SC-001:** On the shared synthetic fixture, every department's current use and quota match the hand-counted oracle, including the boundary, buffer, Released and transfer cases (100% of the fixture's rows).
- **SC-002:** On the same fixture, a client manager of organization A receives zero rows of organization B's data through the API, and B's manager receives none of A's.
- **SC-003:** Every department at full quota is highlighted in a way that is perceivable without colour, and the page has no axe violations at WCAG 2.2 AA.
- **SC-004:** Historical figures match the hand-calculated value of the decided formula for every department and period in the fixture (blocked by Q2).
- **SC-005:** The endpoint's p95 is below 800 ms for 25 concurrent users on the SLO population of 3 organizations, 6 departments, 60 vehicles and 10,000 bookings (SLO5).

## Out of scope / owned by other stories

- Creating and editing departments and moving employees: WW-22.
- Setting quotas and rules: WW-23.
- Enforcing quotas in booking, the concurrent "last quota slot" case (WW-112) and booking refusal codes: WW-30.
- Starting and ending trips: WW-87 and WW-88.
- Business KPIs, meaning vehicle utilization, availability against the SLA, uses per vehicle per day and mean time to repair: WW-90 (FR-C4). WW-24 covers FR-C4 only "partly".
- Technical metrics: WW-117.
- Charges per department: WW-118 and the billing stories.
- Exports, alerts, notifications, and moving quota from this screen. "Move capacity where it's needed" happens in WW-23's screen.
- Telemetry detail and history: WW-27, outside I4.

## Dependencies

Shapes are defined only by the producer story. This spec cites them and does not redefine them.

| Contract | Direction | Owner | Status | Needed for |
| --- | --- | --- | --- | --- |
| List of the caller's organization's departments (id, name) in `organization.api` | consumed | WW-22 | Not built. Today only `MembershipService` exists in `organization/api`. The `department` table exists (`V3__identity.sql:12-17`) but has **no row-level security**: V7 enables it only on `vehicle` and `vehicle_attribute` (`V7__tenant_row_level_security.sql:8-9,17-18`). | US1, US2 |
| Quota per department in `organization.api`, as the lockable row | consumed | WW-23 | Not built | US1 |
| Department simultaneous-use count at an instant in `booking.api`, using the same predicate as BR2 enforcement | consumed | WW-30 (booking module owner) | Not in WW-30's Jira design. It must be requested and agreed ("per WW-30 plan") | US1 |
| A booking keeps its original department (BR19) | consumed | WW-30, with WW-22 for the transfer | Not built | US1, US2 |
| Completed trips of a period, by booking department, in `booking.api` | consumed | WW-88 (trip end), in the booking module owned by WW-30 | Not built. WW-88 says "WW-24 uses the completed trips for historical usage" | US2 |
| Tenant scope (`TenantContext`, `TenantContextFilter`, RLS) | consumed | existing (WW-85, ADR 0016) | On main | all |
| Department usage read endpoint ([contracts/department-usage-api.md](contracts/department-usage-api.md)) | **provided** | WW-24 | Proposed, pending review | frontend |

**Dependency order:** WW-105 (hubs), then WW-23 (quotas), then WW-29 and WW-30 (bookings with department attribution and the count query). WW-22 (department list) must also be in place. After that, **US1 can be implemented**. Then WW-87 (trip start) and WW-88 (trip end), plus a decision on Q2, after which **US2 can be implemented**.
