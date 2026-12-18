> Status: Draft — review consolidated 2026-12-07; not approved. Pending: XD-07, XD-19, XD-22, PO-24-1 to PO-24-4; developer contracts with WW-30, WW-23, WW-22, WW-88.

# WW-24 — Traceability

**Update 2026-12-12.** The implementation and its tests exist (see [handoff.md](handoff.md)); no per-criterion Xray Test exists and no Xray execution is recorded. AC1–AC4 with real bookings and trips are **not** demonstrated: they are covered by unit tests and by integration tests over test doubles (`DepartmentUsageQueryTest`, `DepartmentUsageApiIT`, `reporting/domain/*Test`). AC5 is shown through HTTP for departments and quotas (`DepartmentUsageApiIT`).

**Planned per-criterion scenarios, not executed as written.** Umbrella Xray Test [WW-39](https://work-wheels-tqs.atlassian.net/browse/WW-39) is "Not executed". Per-criterion Tests do not exist yet; QA creates them and their `@TEST` key is pending.

| Jira AC | Phase | FR / BR / UC / XD | Gherkin scenario ([test-strategy.md](test-strategy.md)) | Umbrella Xray Test | Proposed per-criterion Test (QA to create) | Tags |
| --- | --- | --- | --- | --- | --- | --- |
| AC1 current usage next to quota | 1 | FR-C2; BR2, BR19; UC10; FR-001–004, FR-007; XD-07, XD-08 | 1 | WW-39 case 1 | "AT-US04-AC1: Current quota usage per department matches the booking predicate (incl. transfer)" | `@REQ_WW-24 @TEST_pending` |
| AC2 historical usage for a period, separate, period stated | 2 | FR-C2, FR-C4 (partial); UC10; FR-008–010; XD-19 | 5 | WW-39 case 2 | "AT-US04-AC2: Vehicle-hours and completed trips for a selected period, separate from current usage" | `@REQ_WW-24 @TEST_pending` |
| AC3 full quota highlighted | 1 | BR2; FR-005; WCAG 1.4.1 | 2 | WW-39 case 3 | "AT-US04-AC3: Department at full quota is highlighted (not colour only)" | `@REQ_WW-24 @TEST_pending` |
| AC4 no bookings shows 0 and its quota | 1 | FR-C2; FR-006, FR-014 | 3 | **none** | "AT-US04-AC4: Department without bookings shows 0 and its quota" | `@REQ_WW-24 @TEST_pending` |
| AC5 only my organization, incl. API | 1 | BR17; ADR 0002/0016; FR-011–012; XD-14, XD-16 | 4 | WW-39 case 4 (wording to fix) | "AT-US04-AC5: Department usage returns only my organization's departments through the API" | `@REQ_WW-24 @TEST_pending` |

## Corrections needed in WW-39 (for QA; Jira changed only by humans)

- **AC4 has no case** (I-1). Add an atomic Test for it.
- **Case 4 says another organization's request "is refused"** (I-2). The endpoint has no organization parameter, so nothing is refused: the response contains only the caller's departments. Reword to "only my organization's departments are returned".
- **Title and case 2 say "utilization"** (I-3). WW-24's figures are "current quota usage", "vehicle-hours" and "completed trips"; "utilization" is WW-90's KPI.
- Keep WW-39's history; create the five atomic Tests next to it, coordinated with QA.

## Test design 2026-12-11 (independent agent)

Independent test design written from the requirements before any implementation, by an agent in the QA role. Not executed; Test keys pending (`@TEST_pending`). Files: [test-design/WW-24-department-usage.feature](test-design/WW-24-department-usage.feature), [test-design/concurrency-and-isolation.md](test-design/concurrency-and-isolation.md), findings in [test-design/README.md](test-design/README.md). The table above is kept; one Xray Test per criterion, several scenarios each.

| AC id | Scenarios in the feature (titles abbreviated) | Concurrency / isolation cases | Proposed Xray Test (QA to create) | Tags |
| --- | --- | --- | --- | --- |
| AC1 | E1 Radiology 3 / 3; single-booking boundaries at 10:00 (outline ×8: starts now 1, ends now 0, inside buffer 0, no-show window 1, cancelled 0, released 0, future 0, in progress 1); transfer (BR19): A-Transfer 1, A-Pharmacy 1; every department once, by name; percentage one decimal (outline ×4); quota lowered 4 / 3, 133.3 % (E3); extension counts; early/late returns (`@pending_po` XD-22: official 1, proposed 0); configured above allocated (`@pending_po` XD-07, E4); panel vs enforcement cross-check | Q1–Q6; I4, I5, I8 | AT-US04-AC1 Current quota usage per department matches the booking predicate (incl. transfer) | `@REQ_WW-24 @TEST_pending @AC1` |
| AC2 | Separate historical section with the stated period; changing the period never changes current usage; invalid periods 422 (outline ×7); accepted boundaries incl. exactly one year (outline ×3); E6 November (`@pending_po` PO-24-2/XD-19: proposed 16200 s, 3 trips); E7 attribution (`@pending_po`); trip counted in the period of its end (`@pending_po`); DST 25-hour day (`@pending_po` PO-24-3); default last month (`@pending_po` PO-24-3) | Q7; I9 | AT-US04-AC2 Vehicle-hours and completed trips for a selected period, separate from current usage | `@AC2` |
| AC3 | Full only when usage equals quota (outline: 2 / 3 not FULL, 3 / 3 FULL); other states (`@pending_po` PO-24-4: BELOW, OVER, NO_CAPACITY, OVER at quota 0); E4 (shared with AC1) | Q4 | AT-US04-AC3 Department at full quota is highlighted (not colour only; UI part in Playwright + axe) | `@AC3` |
| AC4 | No booking rows: 0 / 2, 0.0 %; quota 0: 0 / 0 with no percentage (E5); source unavailable, never 0 (outline ×2, per section); empty department list | U4 | AT-US04-AC4 Department without bookings shows 0 and its quota | `@AC4` |
| AC5 | `organizationId` of B ignored, only A returned; each manager sees only their organization; B's trips never in A's history; roles (outline ×5: fleet manager, technician, employee, admin 403; no token 401); read-only | I1–I10; U5 | AT-US04-AC5 Department usage returns only my organization's departments through the API | `@AC5` |
