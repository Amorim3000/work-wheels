# WW-29 combinatorial test evidence

Generated with Microsoft PICT source revision `ab76c2548f551fcb46314e58653a1bd1172f3a72`.
The pairwise suite contains 55 rows and the three-way suite contains 267 rows. Both include
`availability-seeds.tsv` so that feasible listed results, `RESERVED`, the 19/20 battery boundary,
and unknown future battery paths are exercised in addition to the generated covering rows.

Reproduce from the repository root with:

```sh
pict specs/WW-29-availability-search/test-design/availability.pict /o:2 /e:specs/WW-29-availability-search/test-design/availability-seeds.tsv > app/backend/src/test/resources/availability/availability-pairwise.tsv
pict specs/WW-29-availability-search/test-design/availability.pict /o:3 /e:specs/WW-29-availability-search/test-design/availability-seeds.tsv > app/backend/src/test/resources/availability/availability-3way.tsv
```

The generated files under `app/backend/src/test/resources/availability/` are executed by
`AvailabilityPictModelTest` against the independent eligibility oracle and WW-30's shared
`Availability.assign` evaluator. Quota and telemetry-source failures are application/API concerns
and have separate integration assertions. PICT rows are design evidence only for Xray; they do not
represent QA approval or an Xray execution.

## Executed evidence (2026-12-16)

| Check | Command / evidence | Result |
|---|---|---|
| PICT generator self-tests | `make test` from Microsoft PICT revision above; `/tmp/ww29-pict-tool-test.log` | PASS |
| Regeneration | Commands above, then byte-for-byte compare against checked-in TSVs | PASS: pairwise 55 rows, 3-way 267 rows |
| PICT, jqwik and domain unit checks | `./mvnw -B -ntp -Dtest=AvailabilityTest,AvailabilityPictModelTest,AvailabilitySearchPropertiesTest,SearchAvailabilityTest -Dit.test=AvailabilitySearchIT verify`; `/tmp/ww29-targeted-latest2.log` | PASS: 19 unit methods, 17 integration tests; ten jqwik properties, 4,900 generated checks |
| Mutation testing | `./mvnw -B -ntp -DtargetClasses=pt.ua.workwheels.booking.domain.Availability -DtargetTests=pt.ua.workwheels.booking.domain.AvailabilityTest,pt.ua.workwheels.booking.domain.AvailabilityPictModelTest,pt.ua.workwheels.booking.domain.AvailabilitySearchPropertiesTest pitest:mutationCoverage`; `/tmp/ww29-pit-latest.log` | PASS: 28/28 killed; 0 surviving, 0 without coverage; 40/41 lines (98%); 100% test strength |
| Full verification control without WW-29 | `/tmp/ww29-baseline-valid-verify.log` | FAIL: 1,010 tests, 18 failures, 1 error |
| Full verification with WW-29 | `/tmp/ww29-composed-final-verify.log` | FAIL: 1,026 tests, 18 failures, 1 error; same `FlywayUpgradeIT`, `AccountConcurrencyIT` and `AcceptanceIT` findings as the control; the 16 WW-29 IT tests in this full run passed. The full run predates the final extra agreement IT and jqwik properties; those were re-run successfully by the targeted command above. |
| Playwright E2E and axe | `make e2e BASE_PROJECT=ww29final COMPOSE_FILE=app/compose.e2e-long-health.yml KEEP=1` in `/tmp/ww29-verify-resume`; `/tmp/ww29-e2e-retry.log` | PASS: all 123 tests across 23 files in 5.7 minutes, including all 3 WW-29 availability flows and their axe check. The stack and volumes were removed afterward using the same project/Compose file with `make reset ENV=e2e FORCE=1 BASE_PROJECT=ww29final COMPOSE_FILE=app/compose.e2e-long-health.yml`. The first cold-start attempt failed before Playwright because Authentik migrations exceeded the normal health retry window; the successful retry retained readiness checks and used only a temporary Compose override for startup retries. |

The host backend checks used Java 25.0.5.1 while compiling for Java 21. The E2E Docker image builds with Java 21. SLO2/k6, query-plan evidence, human QA approval and Xray remain external and are not represented as executions here.
