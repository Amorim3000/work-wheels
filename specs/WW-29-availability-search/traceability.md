> Status: Local implementation and selected executable tests are complete; independent PO/spec approval, QA oracle approval, and Xray split/import remain external. Scenario placeholders are not Xray keys: `TBD-new (split of WW-44)` marks Tests QA must create; Gherkin uses `@TEST_TBD-new-split-of-WW-44-<part>`.

# Traceability: WW-29

Umbrella Test **WW-44** ("AT-US09 — Availability interval overlap and isolation", To Do, `not-executed`) is the only Xray Test linked to WW-29. Jira says to split it per criterion before implementation (same pattern as WW-108 to WW-115, which are WW-30's and only cross-referenced here). The row-level detail (data, oracle source, expected result) is [test-design/oracle-matrix.md](test-design/oracle-matrix.md); scenarios are in the three files under [test-design/features/](test-design/features/) (74 scenarios, 160 example rows; counts per criterion in the test-design README). Levels: U unit, P property, I integration, C contract, A API (Cucumber), E end-to-end, Perf.

| Jira AC | Requirements (spec) | Scenarios (feature file; count) | Umbrella scenario | Xray Test | Level |
|---|---|---|---|---|---|
| AC1 filters, with battery | FR-004, FR-005, FR-009, FR-011, FR-012; BR1, BR4, BR17, BR20; UC1 | `WW-29-availability-search.feature`: AC1; quota and battery decisions approved in PR #122. Executed API filter cases and PICT model rows. | WW-44 sc1, sc3 | TBD-new (split of WW-44), AC1; generated pairwise/3-way cases in `app/backend/src/test/resources/availability/` | A, I, U, P |
| AC2 turnaround | FR-005, FR-006; BR22, BR1 | same file: AC2 boundary examples; stored 10-minute booking buffer is PO-approved (RQ-23/XD-09). Integration test exercises 10-minute cutoff and alternatives. | WW-44 sc2 (**outdated**), sc3 | TBD-new (split of WW-44), AC2 | U, P, A |
| AC3 stale = "battery unknown" | FR-010; BR5; D-02, P-3 | same file: AC3 with PO-approved RQ-02/RQ-03/RQ-22. Integration tests exercise stale future and stale-now; PICT/jqwik exercise battery boundaries. | **none** | TBD-new (split of WW-44), AC3 | U, A, I |
| AC4 nothing available | FR-013 to FR-015; UC1, S2 | same file: AC4 (8): next free start, gap too short, horizon, other hubs, quota cause, nothing created | **none** | TBD-new (split of WW-44), AC4 | A, I, P |
| AC5 invalid input | FR-002; BR3, BR26 | same file: AC5 (13): duration, start, malformed, all errors together, order 422 before 404 | WW-44 sc4 | TBD-new (split of WW-44), AC5 | U, P, A |
| AC6 tenant isolation | FR-003, FR-007; BR17, ADR 0016 | same file: AC6 (10): 404 equality, same identifiers in two organizations, alternatives leak, RLS without scope, role matrix (`@pending_po`, RQ-10) | WW-44 sc5 | TBD-new (split of WW-44), AC6 | A, C, I |

## Tests without a Jira acceptance criterion (from the test design)

| Item | Source | Scenarios | Xray Test | Level |
|---|---|---|---|---|
| Inventory route unchanged (FR-018) | Jira WW-29 design; Specification §5.1 | API characterization test asserts `GET /api/v1/vehicles` returns identical body when availability query parameters are supplied; characterized in live PostgreSQL test. | TBD-new (split of WW-44), INVENTORY | A, C |
| Advisory result: no-store, no write, repeatable, extra parameters ignored (FR-016) | Specification §3.1 | advisory scenarios (3) and concurrency cases C-3 to C-5 | TBD-new (split of WW-44), ADVISORY | A, I |
| Agreement search = booking (FR-017, SC-003) | Jira AC1 "actually book"; BR rules | `WW-29-search-booking-agreement.feature` (9, 21 rows); shared with WW-30, related Tests WW-108, WW-111, WW-113, WW-114 | TBD-new (split of WW-44), AGREEMENT | A, P, I |
| Page, accessibility, SLO8 (FR-019) | Jira WW-29 tests; SLO8 | Playwright with axe (no Gherkin; design in the test-design README) | TBD-new (split of WW-44), E2E | E |
| SLO2 latency (FR-021) | Table 4.2 | [test-design/performance-slo2-design.md](test-design/performance-slo2-design.md), k6 on the WW-84 dataset | TBD-new (split of WW-44), PERF | Perf |
| Concurrency and isolation cases | ADR 0016, XD-16 | [test-design/concurrency-and-isolation.md](test-design/concurrency-and-isolation.md): 12 concurrency or failure cases, 11 isolation cases | with the rows above | I, P |

## Umbrella Tests to split (QA decision)

WW-44 must be split into AC1, AC2, AC3, AC4, AC5, AC6, INVENTORY, ADVISORY, AGREEMENT, E2E and PERF. Which convention an umbrella follows (new Tests per criterion versus repurposing the umbrella as AC1, as WW-87 proposes) is QA's single decision for the family. The alternatives oracle is owned here (AC4 on the search route); WW-30's AC7 (Test WW-114) covers the same data on the booking 409 body, and the two must stay consistent.

## Conflicts between WW-44 and the story

- **Scenario 2** says the adjacent slot [11:00, 12:00) after a booking [10:00, 11:00) is accepted. With the approved 10-minute turnaround it is refused; 11:10 is the first free start (its own "coverage refinement 27 Nov" note, AC2, BR22). Must not be reused as an oracle.
- **No scenario** for AC3 (stale telemetry) or AC4 (alternatives). Both need new Tests; AC3 depends on RQ-02.
- **Scenario 4** ("invalid start and end times") speaks of an end; the request has a start and a duration (RQ-06).
- **Scenario 5** says "using its department identifier"; the request has no department parameter, the department comes from the caller, so the test uses the hub id plus an ignored extra parameter.
- Scenario 1 says "within my department"; department matters through quota, organization through allocation and tenant scope.

## WW-44 split package for QA (prepared 2026-12-15)

QA can create one atomic Xray Test for each existing placeholder suffix: AC1, AC2, AC3, AC4, AC5, AC6, INVENTORY, ADVISORY, AGREEMENT, E2E and PERF. The Given/When/Then scenarios and oracle inputs are in `test-design/features/` and `test-design/oracle-matrix.md`; the current suite has no invented keys or recorded executions. QA must approve the corrected no-per-department-eligibility oracle before importing or replacing the placeholders. Preserve WW-44 as the umbrella link unless QA chooses another convention. This is a preparation package, not the QA mutation itself.
