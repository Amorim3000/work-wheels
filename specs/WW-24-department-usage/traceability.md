> Status: Draft for review, not approved. Prepared 2026-12-07.

# WW-24 — Traceability

**These are test designs, not executed tests.** Umbrella Xray Test [WW-39](https://work-wheels-tqs.atlassian.net/browse/WW-39) is "Not executed". The per-criterion Tests do not exist yet: QA creates them, and their `@TEST` key is "pending".

| Jira AC | FR / BR / UC | Proposed Gherkin scenario | Umbrella Xray Test | Proposed per-criterion Test (to be created by QA) | Tags |
| --- | --- | --- | --- | --- | --- |
| AC1: current concurrent use next to quota | FR-C2; BR2, BR19; UC10; FR-001–004 | 1. Given departments with quotas and bookings simultaneous now, when the manager opens the view, then each department shows current use next to quota | WW-39 case 1 | "AT-US04-AC1: Current concurrent use per department matches committed bookings (including a transfer)" | `@REQ_WW-24 @TEST_pending` |
| AC2: historical use for a period, separate, period stated | FR-C2, FR-C4 (partial); UC10; FR-007–008 | 5. Given completed trips in a period, when the manager selects that period, then historical use is shown separately with the period stated **(blocked by Q2)** | WW-39 case 2 | "AT-US04-AC2: Historical use for a selected period, separate from current use" | `@REQ_WW-24 @TEST_pending` |
| AC3: full quota highlighted | BR2; FR-005 | 2. Given a department at its full quota, when the view loads, then it is highlighted with a text label | WW-39 case 3 | "AT-US04-AC3: Department at full quota is highlighted (not by colour alone)" | `@REQ_WW-24 @TEST_pending` |
| AC4: no bookings shows 0 and its quota | FR-C2; FR-006 | 3. Given a department with no bookings, when the view loads, then it shows 0 and its quota | **none** | "AT-US04-AC4: Department without bookings shows 0 and its quota" | `@REQ_WW-24 @TEST_pending` |
| AC5: only my organization, including the API | BR17; ADR 0002/0016; FR-009–010 | 4. Given two organizations with departments and bookings, when A's manager calls the API, then only A's departments are returned (and vice versa) | WW-39 case 4 | "AT-US04-AC5: Department usage is tenant-isolated through the API" | `@REQ_WW-24 @TEST_pending` |

## Where the umbrella Test conflicts with the story

- WW-39 has **no case for AC4** (I-1).
- WW-39 case 4 says the request "is refused". The story's AC5 and the proposed contract filter by the caller's organization instead, so there is nothing to refuse (I-2). It should be reworded to "only my organization's departments are returned".
- WW-39's title and case 2 say "utilization". The measure is not defined for departments and must not be confused with WW-90's KPI (I-3, Q2, Q8).
- WW-39's coverage note (27 Nov) says "confirm criterion mapping with QA before implementation". This table is the proposed mapping.
