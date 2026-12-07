> Status: Draft for review, not approved. Prepared 2026-12-07.

# WW-24 — Test strategy

These are test designs, not executed tests. Tags: `@REQ_WW-24`, and `@TEST_<KEY>` once QA creates the per-criterion Tests (key pending).

## Test levels per acceptance criterion

| AC | Unit (`make test`) | Integration, Testcontainers PostgreSQL (`make integration`) | Cucumber (`make integration`) | Playwright with axe (`make e2e`) |
| --- | --- | --- | --- | --- |
| AC1: current use next to quota | Assembling `DepartmentUsage` from given inputs; every department appears exactly once | API call on the shared fixture compared with hand-counted values; cross-check against booking enforcement (below) | Scenario 1 | Page shows "In use now / Quota" per department |
| AC2: historical use for a period | Period validation; clipping to the period (once Q2 is decided) | Trips inside, outside and across the period boundaries; a trip by a transferred employee | Scenario 5 (blocked by Q2) | Period selector; the period is stated; historical use is shown separately |
| AC3: highlight at full quota | `level` at use = quota − 1, quota and quota + 1 | Department at full quota returned as `FULL` | Scenario 2 | Text label present (not colour only); axe passes |
| AC4: no bookings shows 0 and its quota | A department with no input rows gives 0 | A department with no bookings is still listed, with its quota | Scenario 3 | "0 / quota" visible |
| AC5: only my organization, including the API | — | **Two-tenant test** through HTTP as `workwheels_app` | Scenario 4 | A client manager of B never sees A's department names |

## Cross-check with booking (prevents the view and enforcement from diverging)

This integration test needs WW-30. Book department D up to its quota through `POST /api/v1/bookings`, then call the view and expect `FULL`. The next booking for an overlapping interval must be refused with `QUOTA_EXCEEDED`. Release one booking (cancel it, using WW-31, or set up the fixture that way), then call the view again and expect `BELOW`. The oracle is booking's own refusal, which is independent of reporting's code.

## Synthetic fixture (independent, committed intervals)

`now` is a fixed instant, `2026-12-07T10:00Z`, from an injected `Clock`. The turnaround buffer is 10 minutes.

**Organization A**

| Department | Quota | Bookings covering 10:00 | Expected use | Expected level |
| --- | --- | --- | --- | --- |
| A-Radiology | 2 | b1 09:00–11:00 InProgress; b2 10:00–10:30 Confirmed (starts exactly now) | 2 | FULL |
| A-Pharmacy | 3 | none. Also present but not counted: b3 08:00–10:00 (ends exactly now); b4 09:00–09:55 (inside its buffer until 10:05); b5 Cancelled 09:30–10:30; b6 Released 09:40–10:40 (no-show) | 0 | BELOW (AC4) |
| A-Garden | 1 | no booking rows at all (the literal case of AC4) | 0 | BELOW |
| A-Lab | 2 | b14 09:50–10:50 Confirmed, trip not started, inside the 15-minute no-show window (BR21, D-15) | 1 | BELOW |
| A-Logistics | 1, lowered from 2 | b7 and b8, both 09:30–10:30 InProgress | 2 | OVER (pending Q5) |
| A-Transfer | 2 | b9 09:00–11:00 InProgress by employee E, booked while E was in A-Transfer; E then moved to A-Pharmacy | 1 | BELOW |

After E's move, E makes a new booking b10 for 09:50–10:20, Confirmed and inside its no-show window. The expected results are then: A-Pharmacy use 1, and A-Transfer still 1 (BR19).

**Organization B**

Departments are named so that they collide with A's names (B-Radiology is named "Radiology" too). B has different quotas and counts (quota 5, use 4). Expected: A's manager never sees B's rows, and B's manager never sees A's.

**Q1-dependent rows** (expected value left open until Q1 is decided): b11 InProgress, planned end 09:50, still out at 10:00 (in grace); b12 Overdue; b13 Completed at 09:45 for a 09:00–11:00 booking (early return).

**Historical rows** (for US2, once Q2 is decided): trips of 2 h fully inside November; one trip crossing 2026-12-01T00:00; one trip of organization B in the same period; one trip by E before the transfer, attributed to A-Transfer.

## Boundary values

- Current use against quota: quota − 1, quota and quota + 1.
- Interval edges: a booking starting exactly at `now` (counts), ending exactly at `now` (does not count), and ending within the buffer (does not count).
- Period: `from == to` (422), only one of the two given (422), longer than the maximum (422, pending Q3), a trip touching each boundary.
- Quota of 0, and a quota not set (Q7).

## Concurrency

- The view is read-only. It takes no locks and must not block booking. One integration test holds a booking transaction with the department row locked (`FOR UPDATE`) and asserts that the view still answers within its timeout.
- Snapshot consistency is not asserted beyond this. The proposal to use REPEATABLE READ is covered by code review, not by a flaky timing test.
- The "last quota slot" concurrency belongs to WW-30 (WW-112) and is not tested here.

## Security and tenancy

- 401 without a session or token.
- 403 for `EMPLOYEE`, `TECHNICIAN` and `ADMIN`. `FLEET_MANAGER` is pending Q6.
- The two-tenant test runs through HTTP, with the backend connected as the non-superuser `workwheels_app` (ADR 0016).
- Query parameters such as `organizationId` are ignored. A test passes B's organization id as an extra parameter and still gets A's data.

## Performance

k6 measures SLO5 on the SLO population (3 organizations, 6 departments, 60 vehicles, 10,000 bookings) with 25 virtual users: p95 below 800 ms, with the period and without it. This runs in the WW-84 load setup, not in `make verify`.

## Which checks prove it

`make test`, `make integration`, `make frontend-build` and `make e2e` (Playwright with `@axe-core/playwright`). The k6 run is separate (WW-84).

## Not tested here, and why

- Quota enforcement and concurrent booking: WW-30 (WW-112).
- Setting quotas and moving employees: WW-23 and WW-22. WW-24 only uses their results in the fixture.
- WW-90's KPIs (vehicle utilization and others): WW-90 / WW-97.
- The trip state machine itself: WW-87 and WW-88.
- The live dashboard refresh rate: there is no requirement for it.
