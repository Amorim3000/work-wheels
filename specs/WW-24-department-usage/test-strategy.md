> Status: Draft — review consolidated 2026-12-07; not approved. Pending: XD-07, XD-19, XD-22, PO-24-1 to PO-24-4; developer contracts with WW-30, WW-23, WW-22, WW-88.

# WW-24 — Test strategy

**Planned tests only. Nothing here has run.** Tags: `@REQ_WW-24`, and `@TEST_<KEY>` once QA creates the per-criterion Tests. Selective TDD (QA Manual): domain rules (state, percentage, period conversion, clipping, trip counting) are written test-first. Oracles are values calculated by hand from the fixtures below, never from the implementation.

## Test levels per acceptance criterion

| AC | Unit (`make test`) | Integration, Testcontainers PostgreSQL (`make integration`) | Cucumber | Playwright + axe (`make e2e`) |
| --- | --- | --- | --- | --- |
| AC1 current usage next to quota | assembly of rows; every department once; effective vs configured | API on fixture vs hand-counted oracle; BR19 transfer | Scenario 1 | "Usage / Quota" per department |
| AC2 historical usage, period stated | period conversion and validation; clipping; trip-by-end counting; Recovered excluded | historical fixture (E6, E7), org B in the same period | Scenario 5 | period selector; stated period; separate section |
| AC3 full quota highlighted | state at eff − 1, eff, eff + 1; effective 0 | Full and Over rows returned | Scenario 2 | text + icon label; axe passes |
| AC4 no bookings shows 0 and quota | no input rows → 0 | department with no bookings listed with its quota | Scenario 3 | "0 / quota" visible |
| AC5 only my organization, also via API | — | two-tenant HTTP test as `workwheels_app` | Scenario 4 | B's manager never sees A's names |

## Gherkin (proposed)

```gherkin
@REQ_WW-24
Feature: Department usage vs quota

  Background:
    Given the time is 2026-12-07 10:00 Europe/Lisbon
    And I am a client manager of organization A

  Scenario: Current quota usage is shown next to the quota (AC1)
    Given department Radiology has effective quota 3
    And Radiology has bookings 09:00-11:00 in progress, 09:30-10:30 confirmed, 10:00-12:00 confirmed
    And Radiology has a booking 08:00-10:00 completed and a booking 11:00-13:00 confirmed
    When I open department usage
    Then Radiology shows usage 3 of quota 3

  Scenario: A department at its full quota is highlighted (AC3)
    Given Radiology shows usage 3 of quota 3
    When the view loads
    Then Radiology is marked "Full quota" with text and an icon

  Scenario: A department with no bookings shows zero and its quota (AC4)
    Given department Garden has effective quota 2 and no bookings
    When I open department usage
    Then Garden shows usage 0 of quota 2

  Scenario: Only my organization's departments are returned (AC5)
    Given organization B has a department also named "Radiology" with quota 5 and usage 4
    When I request department usage through the API with organizationId of organization B
    Then the response contains only organization A's departments

  Scenario: Historical usage for a selected period (AC2)
    Given Radiology had completed trips 5 Nov 09:00-11:00, 10 Nov 14:00-15:30, 15 Nov 10:00-10:30 and 30 Nov 23:30-1 Dec 00:30
    And Radiology had a recovered trip 20 Nov 14:00 closed by the operator at 20:00
    When I select the period 1 Nov 2026 to 30 Nov 2026
    Then Radiology shows 4.5 vehicle-hours and 3 completed trips
    And the period "1 Nov 2026 – 30 Nov 2026 (Europe/Lisbon)" is stated separately from current quota usage
```

## Shared fixture, current usage (`now` = 2026-12-07T10:00Z from an injected `Clock`; Lisbon = UTC in December; buffer 10 min)

**Organization A** (`F` = 20 allocated vehicles, so every effective quota equals its configured value)

| Department | Effective / configured quota | Bookings | Expected usage | Expected state |
| --- | --- | --- | --- | --- |
| A-Radiology | 3 / 3 | b1 09:00–11:00 in progress; b2 09:30–10:30 Confirmed, trip not started; b3 10:00–12:00 Confirmed (starts now); b4 08:00–10:00 completed (ends now, buffer to 10:10); b5 11:00–13:00 Confirmed (future) | 3 | FULL |
| A-Pharmacy | 5 / 5 | b6 Cancelled 09:30–10:30; b7 Released no-show 09:40–10:40; b8 09:00–09:55 completed (inside its buffer) | 0 | BELOW |
| A-Garden | 2 / 2 | no rows at all (literal AC4) | 0 | BELOW |
| A-Logistics | 3, lowered from 5 | four bookings 09:30–10:30 in progress | 4 | OVER, 133.3 % |
| A-General | 0 / 0 | none | 0 | NO_CAPACITY |
| A-Late | 2 / 2 | b11 planned 08:00–09:50, still out at 10:00 (grace); b12 planned 07:00–08:00, Overdue; b13 planned 09:00–11:00, completed at 09:45 | 0 | BELOW |
| A-Transfer | 2 / 2 | b9 09:00–11:00 in progress by employee E, booked while E was in A-Transfer; E then moved to A-Pharmacy | 1 | BELOW |

Then E books b10 09:50–10:20 (Confirmed, inside the no-show window): A-Pharmacy 1, A-Transfer still 1 (BR19).

The A-Late rows depend on PO-24-1 (pending PO approval) and on WW-30 and WW-88 recording actual ends. They are tested only once WW-88 exists; if the PO changes PO-24-1, only their expected values change.

Vehicles held by A at 10:00 (hand count, including b10 and vehicles still inside their buffer): Radiology 4 (b1, b2, b3, b4 until 10:10), Pharmacy 2 (b8 until 10:05, b10), Logistics 4, Late 2 (b11, b12), Transfer 1 (b9) = 13 ≤ 20.

**Organization C** (spec E4, `F` = 4, dropped from 6; the two removed vehicles were idle): C-Laboratory, configured 5, effective 4; four bookings 09:30–10:30 in progress → usage 4, FULL, configured 5 shown. 4 vehicles in use ≤ 4.

**Organization B** (`F` = 10): a department named "Radiology", quota 5, usage 4. A's manager never sees it; B's manager never sees A's rows.

## Shared fixture, historical (period November 2026 = `[2026-11-01T00:00Z, 2026-12-01T00:00Z)`)

| Trip | Department (stored on booking) | Expected Nov seconds | Expected Nov trips | Expected Dec seconds / trips |
| --- | --- | ---: | ---: | ---: |
| 5 Nov 09:00–11:00 Completed | Radiology | 7200 | 1 | 0 / 0 |
| 10 Nov 14:00–15:30 Completed | Radiology | 5400 | 1 | 0 / 0 |
| 15 Nov 10:00–10:30 Completed | Radiology | 1800 | 1 | 0 / 0 |
| 30 Nov 23:30–1 Dec 00:30 Completed | Radiology | 1800 | 0 | 1800 / 1 |
| 20 Nov 14:00–20:00 Recovered (booked 14:00–16:00) | Radiology | 0 | 0 | 0 / 0 |
| 15 Nov 2 h by E, booked 10 Nov in Radiology, E moved 12 Nov | Radiology | 7200 | 1 | — |
| 20 Nov 1 h by E, booked after the move | Pharmacy | 3600 | 1 | — |
| trip still in progress on 1 Dec | Pharmacy | 0 | 0 | — |
| org B trip 5 Nov 09:00–11:00 | B-Radiology | never in A's response | | |

Radiology November: 7200 + 5400 + 1800 + 1800 + 7200 = 23400 s = **6.5 h, 4 trips** (E6's 4.5 h / 3 trips plus E7's 2 h / 1 trip). Pharmacy: **1.0 h, 1 trip**.

**DST rows:** custom period `from=2026-10-25&to=2026-10-26` → `[2026-10-24T23:00Z, 2026-10-26T00:00Z)`, 25 h; trip 00:30–02:30 local on 25 Oct → 10800 s. Period `from=2026-03-29&to=2026-03-30` → `[2026-03-29T00:00Z, 2026-03-29T23:00Z)`, 23 h.

## Properties (unit level, independent oracles)

- Historical seconds and trips are never negative; a trip fully outside the period adds 0.
- Adjacent periods: Nov + Dec = `[Nov 1, Jan 1)` for both seconds and trips.
- A transfer after acceptance never changes the attribution of earlier bookings.
- `state` is defined for every (usage ≥ 0, effectiveQuota ≥ 0).

## Cross-check with WW-30 enforcement (integration, needs WW-30)

Panel and enforcement must agree on the same predicate. Use **equivalent intervals** and make every other booking condition pass (vehicle free, maximum duration, battery, eligibility, horizon), so the only possible refusal is quota:

1. Department D, effective quota 2. Book two vehicles for 10:00–11:00 via `POST /api/v1/bookings`.
2. At `asOf` 10:15 the view shows 2 / 2, FULL.
3. A third booking 10:00–11:00 is refused with `QUOTA_EXCEEDED` (409).
4. Cancel one booking (WW-31); the view shows 1 / 2, BELOW, and the third booking is now accepted.

The oracle is booking's own decision. Do **not** assert that BELOW means any future booking is accepted: the panel is one instant, WW-30 checks the peak over the requested interval.

## Boundary values

- Usage vs effective quota: eff − 1, eff, eff + 1; effective 0.
- Interval edges: starts at `now` (counts), ends at `now` (does not), ends inside the buffer (does not).
- Period: one bound only, `from == to`, `to = from + 1 year` (accepted), `+ 1 day` more (422), `from` tomorrow (422), trip touching each boundary.

## Concurrency

- Read-only, no locks: a booking transaction holding the department row `FOR UPDATE` must not block the view (integration test).
- Snapshot consistency (REPEATABLE READ) is checked by code review, not a timing test.
- "Last quota slot" concurrency is WW-30's (WW-112); not tested here.

## Security and tenancy (through the API)

- 401 without session or token; 403 for `EMPLOYEE`, `TECHNICIAN`, `FLEET_MANAGER`, `ADMIN`.
- Two-tenant test through HTTP, backend as `workwheels_app` (no BYPASSRLS).
- `organizationId` parameter ignored.

## Unavailable vs empty

- Source returns nothing → 0 shown (AC4). Source fails → `available: false`, no numbers. Both cases tested separately, per section.

## Accessibility

Playwright + `@axe-core/playwright`, WCAG 2.2 AA; explicit assertions that Full / Over / No capacity are text, not colour only. Manual keyboard check of the period selector.

## Performance

k6 on the SLO population (3 organizations, 6 departments, 60 vehicles, 10,000 bookings), 25 virtual users, threshold p95 < 800 ms, with and without a period. Runs in the WW-84 setup. Target only until a real run is recorded.

## Owned elsewhere (integration tests of consumer/producer stories)

- The BR2 predicate's own tests, quota enforcement and WW-112: WW-30.
- Setting quotas, effective quota rule: WW-23. Moving employees: WW-22.
- Trip state machine, actual start/end: WW-87, WW-88. Recovered closure: WW-118.
- Fleet KPIs: WW-90.
