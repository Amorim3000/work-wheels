# Test design: WW-90 — Business KPIs

**Status:** Draft. Jira asks for an independent oracle: this fixture and its expected values must be **checked by hand by someone other than the implementer** (QA Manual D16) before the implementation is written against it.

## Oracle: hand-computed fixture

Organization A, period `from` = 2026-12-01 00:00, `to` = 2026-12-03 00:00 (Europe/Lisbon, 48 h). Hours below are offsets from `from`.

| Vehicle | Org | Timeline inside the period | Active h | In use h | `AVAILABLE` h | Serviceable h (Q-01 B) | Trip starts |
|---|---|---|---|---|---|---|---|
| V1 | A | active all period. AVAILABLE 0–10, IN_USE 10–12, AVAILABLE 12–30, IN_USE 30–31, MAINTENANCE 31–37, AVAILABLE 37–48 | 48 | 3 | 39 | 42 | 2 |
| V2 | A | inactive 0–24 (AVAILABLE); activated at 24. AVAILABLE 24–40, RESERVED 40–41, IN_USE 41–43, AVAILABLE 43–48 | 24 | 2 | 21 | 24 | 1 |
| V3 | A | inactive the whole period | 0 | 0 | 0 | 0 | 0 |
| V4 | B | IN_USE the whole period (other organization: must not count) | — | — | — | — | — |
| **A total** | | | **72** | **5** | **60** | **66** | **3** |

Repair tickets:

| Ticket | Org | Kind | Opened | Resolved | Counted (resolved in period, Q-05) | Repair h |
|---|---|---|---|---|---|---|
| T1 | A | REPAIR | 31 | 37 | yes | 6 |
| T2 | A | REPAIR (cosmetic) | 20 | 44 | yes | 24 |
| T3 | A | RELOCATION | 2 | 5 | no: not a fault | — |
| T4 | A | REPAIR | −10 (before the period) | 3 | yes | 13 |
| T5 | A | REPAIR | 40 | unresolved | no | — |
| T6 | B | REPAIR | 1 | 2 | no: other organization | — |

Expected values for organization A:

| KPI | Formula | Expected |
|---|---|---|
| Utilization | 5 h ÷ 72 h | **0.0694** (6.9 %) |
| Availability, Q-01 A (literal, not chosen) | 60 h ÷ 72 h | 0.8333 (83.3 %) |
| Availability, Q-01 B (serviceable, **PO decision 19 Dec**) | 66 h ÷ 72 h | **0.9167** (91.7 %); target 90 % (Q-03 default) is met |
| Uses per active vehicle per day | 3 ÷ (72 h ÷ 24 h = 3) | **1.00** |
| Mean time to repair, Q-05 resolved | (6 + 24 + 13) ÷ 3 | **14.3 h** (3 tickets) |
| Mean time to repair, Q-05 opened (alternative, not chosen) | (6 + 24) ÷ 2 | 15.0 h (2 tickets) |

The same data seen by a manager of organization B (only V4 and T6): utilization 1.0000, uses per day 0.00 (no start inside the period), MTTR 1.0 h. A manager of A never sees V4 or T6 (AC6).

## Further cases per criterion

| Criterion | Case | Expected |
|---|---|---|
| AC1, AC2 | change exactly at `from` and at `to` | intervals clipped to `[from, to)`; nothing outside counts |
| AC1, AC2 | vehicle deallocated from A at 30 h | only 0–30 counts for A |
| AC1, AC2 | vehicle registered at 12 h (history starts there) | 0–12 is unknown, not active (FR-008) |
| AC4 | metamorphic: the fixture repeated over a 96 h period | utilization, availability and uses per day unchanged; MTTR unchanged |
| AC4 | metamorphic: adding a vehicle inactive the whole period | every KPI unchanged |
| AC5 | no active time (all vehicles inactive) | utilization, availability, uses per day: unavailable (reason "no active time"), never 0 |
| AC5 | no resolved repair in the period | MTTR unavailable (reason "no resolved repair") |
| AC5 | history read fails (forced exception) | the three time KPIs unavailable, MTTR still shown |
| AC5 | period starts before `tripRecordingSince` (Q-02, FR-006); replaces the "trips not on `main`" row, overtaken when #162 merged on 19 Dec | utilization and uses per day unavailable ("trips not recorded before <date>"); availability and MTTR computed |
| AC5 | period starts at or after `tripRecordingSince`, active vehicles, no trip | utilization 0 and uses per day 0, shown as 0 (a real zero) |
| AC6 | employee, technician, operator without membership, anonymous | 403 / 401 |
| AC6 | manager of A | B's vehicles and tickets never counted (row-level security; the IT also checks with the filter forgotten) |
| SLO5 | 25 users, k6 | p95 < 800 ms |

## Levels

| Level | What |
|---|---|
| Unit (domain, no Spring) | the fixture above, every edge case, jqwik properties (0 ≤ utilization ≤ 1; availability + maintenance share ≤ 1; repetition invariance) |
| Integration (PostgreSQL, RLS) | the same fixture written as history rows and tickets; tenant isolation; source failure |
| Acceptance (Cucumber) | one scenario per criterion, `@REQ_WW-90` and one `@TEST_` key each (after T002) |
| E2E (Playwright + axe) | the page with the four tiles, "unavailable", keyboard |
| Performance | k6 scenario in WW-84 |

## Negative controls planned

- Count inactive time as active: utilization and availability expected values fail.
- Drop the organization filter in the ticket read (RLS still on): the IT with the forgotten filter must still pass; with RLS disabled in a test role it must fail.
- Count `RELOCATION` tickets: MTTR fails (would include T3).
