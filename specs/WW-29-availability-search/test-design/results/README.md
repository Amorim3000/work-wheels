# WW-29 test evidence

Local runs of 2026-12-16 on the composed tree ([how to build it](../../composition/README.md)), because this branch does not compile before its dependencies are on main. They are not CI runs, QA approval or Xray executions. Backend tests ran on OpenJDK 25 compiling for 21; the E2E image uses Java 21.

Final code revision: `bdee749`. A check that did not change between `72f8bad` and `bdee749` was not repeated; the only production class that changed between them is `AvailabilityService` (RQ-21).

| Check | Revision | Result |
|---|---|---|
| Unit tests, all stories | `72f8bad` | 1,264 of 1,264 |
| PostgreSQL and Cucumber, all stories | `72f8bad` | 1,491 of 1,493; the other 2 are [inherited](#failures-that-come-from-dependencies) |
| Suites that use the changed class | `bdee749` (code of `c9c4cbf`) | 402 unit and 434 PostgreSQL tests of search and booking, no failure |
| All acceptance scenarios, booking over HTTP, architecture, OpenAPI | `bdee749` | 466 of 467; the other one passed 3 of 3 times when repeated ([below](#failures-that-come-from-dependencies)) |
| Lint, page tests (255) and build, simulator, scripts, alert rules, documentation | `bdee749` | pass |
| `make e2e` | `bdee749` | 123 of 128; 2 are inherited and 3 ran out of time at the sign-in of Authentik; those 3 pass when repeated on a new stack. The 6 tests of the search pass: 3 with a stubbed API, 3 on the real stack. Screens counted for SLO8: 3 |
| [Negative controls](../negative-controls/README.md) | see there | 19 broken rules, all detected; the first 11 passed the suite before |
| [Mutation testing](../mutation-testing.md) | `bdee749`; controller `68aad36` | 188 of 190 and 12 of 12 killed; the 2 left change nothing visible |
| [Load, with and without a time limit for the alternatives](../performance/no-time-limit-2026-12-16/README.md) | `72f8bad`, `c9c4cbf` | mix of the SLO2 design below 300 ms locally; loads of only empty searches are not. Not the SLO2 measurement |

`make verify` as one command does **not** pass: it stops at the two inherited tests. Its remaining steps were run one by one.

On this branch alone `make lint`, `make frontend-build` and `make docs-build` pass. The backend does not compile before the dependencies are on main, so in CI the backend, E2E and quality gate jobs fail.

## Failures that come from dependencies

Each was run again on a tree composed with WW-30 `12ddb51` and the same dependencies, **without any WW-29 code**. Nothing was changed in these tests here: they belong to their stories.

| Test | Without WW-29 | Cause | Correction its owner can make |
|---|---|---|---|
| `BookingConcurrencyIT`, the two interleavings of a booking with a department transfer (added in `12ddb51`) | same 2 failures | the assertion calls `QuotaUsageQuery.usageAt` outside the organization's scope, and row-level security then shows no booking. With the call inside `TenantContext` and a transaction both pass, also on the WW-29 code | wrap the call, as `CreateBookingIT` does |
| `bookings.spec.ts`, "books a real seeded vehicle" and "refusal inside the five-minute minimum" (added in `12ddb51`) | same 2 failures | `DevSeeder` creates Marta's organization without a hub or a vehicle, so the form stays disabled. WW-30's handoff lists its real E2E as pending | create hub, vehicle and allocation in the test, as `availability-journey.spec.ts` does |

Two other failures did not repeat and do not depend on the search:

- **Sign-in in E2E.** Three tests waited more than 10 s for the page after the sign-in. In their traces the pending request is the flow executor of Authentik (6.7 s in one, no answer in the other two), while the backend answers in milliseconds. A run on `72f8bad` had the same error in 7 other tests; all 7 passed in this run.
- **Technical metrics (WW-117, on main).** "A fleet manager sees the three values" got `SOURCE_UNAVAILABLE` once. The reading has a limit of 500 ms, and the run shared the machine with other work. It passed on `72f8bad` and in 3 of 3 repetitions.

## PICT

Two models in [pict/](../pict/), made with Microsoft PICT `ab76c2548f551fcb46314e58653a1bd1172f3a72`. The oracle (`AvailabilityScenario` and the classes next to it) shares no code with production or with the fixture. Each row becomes a state with real instants and runs four times: search and booking, in memory and on PostgreSQL.

| Model | Rows | Strength | Feasible combinations covered |
|---|---|---|---|
| `availability-valid.pict`: nothing wrong, the vehicle must be listed and booked | 256 | 3-way | 9,858 of 9,858 (342 excluded by the constraints) |
| `availability-single-fault.pict`: exactly one broken rule, so that no fault hides another | 80 | 2-way | 818 of 818 (27 excluded) |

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
