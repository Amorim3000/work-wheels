> Status: Draft — review consolidated 2026-12-07; not approved. Pending: XD-07, XD-19, XD-22, PO-24-1 to PO-24-4; developer contracts with WW-30, WW-23, WW-22, WW-88.

# WW-24 — Traceability

**Planned tests, not executed.** Umbrella Xray Test [WW-39](https://work-wheels-tqs.atlassian.net/browse/WW-39) is "Not executed". Per-criterion Tests do not exist yet; QA creates them and their `@TEST` key is pending.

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
