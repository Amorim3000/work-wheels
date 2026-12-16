# WW-29 test evidence

Local runs of 2026-12-16 on the composed tree ([how to build it](../../composition/README.md)), because this branch does not compile before its dependencies are on main. They are not CI runs, QA approval or Xray executions. Backend tests ran on OpenJDK 25 compiling for 21; the E2E image uses Java 21.

| Check | Revision | Result |
|---|---|---|
| `make verify` | `edd9da4` | passes: 1,197 unit, 1,412 PostgreSQL and Cucumber, 254 page tests, no failure and none skipped; lint, simulator, scripts, alert rules and documentation too |
| `make e2e` | `612f85f` | 126 of 126, among them three page tests with a stubbed API and three journeys on the real stack; screens counted for SLO8: 3 (sign-in page, sign-in form, employee page) |
| [Negative controls](../negative-controls/README.md) | see there | 15 broken rules, all detected; 11 of them passed the suite before |
| [Mutation testing](../mutation-testing.md) | `68aad36` | 182 of 184 and 12 of 12 killed; the 2 left change nothing visible |
| [Load rehearsal](../performance/README.md) | `68aad36` | every answer right; local times only, not SLO2 |

Between `612f85f` and `edd9da4` only a test configuration changed. The first complete `make verify` failed: with all stories together the cached Spring contexts used all 300 connections of the test database, and the 406 acceptance scenarios did not start. `edd9da4` corrects that.

On this branch alone `make lint`, `make frontend-build` (188 tests) and `make docs-build` pass; `make test` and `make verify` stop at compilation, because the dependencies are missing.

## PICT

Two models in [pict/](../pict/), made with Microsoft PICT `ab76c2548f551fcb46314e58653a1bd1172f3a72`. The oracle (`AvailabilityScenario` and the classes next to it) shares no code with production or with the fixture. Each row becomes a state with real instants and runs four times: search and booking, in memory and on PostgreSQL.

| Model | Rows | Strength | Feasible combinations covered |
|---|---|---|---|
| `availability-valid.pict`: nothing wrong, the vehicle must be listed and booked | 213 | 3-way | 8,040 of 8,040 (166 excluded by the constraints) |
| `availability-single-fault.pict`: exactly one broken rule, so that no fault hides another | 65 | 2-way | 737 of 737 |

`pict/coverage.py` counts the combinations without PICT. The earlier model had 267 rows, of which 3 had an eligible vehicle, all written by hand.

```bash
D=specs/WW-29-availability-search/test-design/pict; R=app/backend/src/test/resources/availability
pict $D/availability-valid.pict /o:3 > $R/availability-valid-3way.tsv
pict $D/availability-single-fault.pict /o:2 > $R/availability-single-fault-2way.tsv
python3 $D/coverage.py $D/availability-valid.pict $R/availability-valid-3way.tsv 3
python3 $D/coverage.py $D/availability-single-fault.pict $R/availability-single-fault-2way.tsv 2
```

## Properties (jqwik)

`AvailabilityPropertiesTest` generates whole states (bikes, bookings, quota, clocks) and compares the real search with the oracle (P1), the search with the booking that follows (P2, 3,000 states) and every suggested alternative with a new search (P10). `AvailabilityAgreementIT` repeats P1 and P2 on PostgreSQL for 150 states. The case map is in [concurrency-and-isolation.md](../concurrency-and-isolation.md).
