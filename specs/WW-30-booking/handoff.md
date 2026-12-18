# WW-30 review-correction handoff

Updated 2026-12-17 for Nuno's review of PR #123 at `6de993f176e7e719ce6a12fd64f728c65472738c` and follow-up Xray comment #7787935520. The complete finding-by-finding record is [review-disposition.md](review-disposition.md).

## Product decisions

- **BR20 revision 2:** the PO revoked the 2026-12-16 decision that let one eligible long-gap vehicle switch the global ordering. Eligible candidates are split at a fixed 60-minute interval: unlimited or at least 60 minutes first (battery, then interval); shorter intervals second (interval, then battery). The same selector is used by assignment and reassignment. The gap remains previous relevant `end_at` to requested start; `blocked_until` only affects availability.
- **Future starts:** the PO approved a fixed five-minute minimum. `now` and an explicit instant equal to the one request reference are immediate and require battery validation. A future start under five minutes is 422 on `start`; exactly five minutes is valid. The maximum remains 30 days, and future battery policy is unchanged.

Decision provenance and prior-version replacement are recorded in [BR20-priority-2026-12-16.md](decisions/BR20-priority-2026-12-16.md). No independent QA approval of the revised oracles is claimed.

## Validation evidence from 2026-12-16 (historical snapshot)

- Final `make verify` passed in `/tmp/ww30-composition-recovered` with Maven cache `/tmp/ww30-m2-isolated`: backend 1,043 tests with zero failures/errors/skips; frontend 250 tests and production build; simulator 6 tests; setup-env, Prometheus and strict docs checks passed.
- Filtered Cucumber scenarios tagged `@TEST_WW-108` through `@TEST_WW-115` passed. `ReviewProbe2IT` passed 8/8; `BookingPictApiIT` passed 6/6, including all 96 quota-matrix rows. BR19 transfer interleavings passed 2/2.
- `BookingConcurrencyIT` ran 200 contenders across ten departments for 50 rounds with observed lock contention and passed. An isolated negative control with vehicle row locks and exclusion constraint removed failed as expected (five acceptances vs one); the protections were restored and verified.
- Full revised-domain PIT passed: 99/99 killed, zero survivors, no-coverage, timeouts or equivalents; mutated-class line coverage 163/174 (94%), strength 100%. Focused request policy PIT passed 27/27.
- Real-stack `npx playwright test tests/bookings.spec.ts` passed 4/4, covering existing UI checks plus real OIDC-backed employee booking and five-minute refusal. Full 120-test E2E was not run on this correction.
- The normal checkout is missing some dependency APIs present in the recovered integration composition. Verification used the recovered composition and isolated Maven cache; dependency-only composition adjustments are not part of this branch.
- The all-nine seeded-defect campaign, uniform same-SHA C-vs-C+A comparison, full 120-test E2E run, and concurrent deactivation/creation stress race remain incomplete. No independent QA approval of changed oracles is claimed.

## Nuno review correction — 2026-12-17

- `booking.feature` now has executable Xray cases for WW-109 maximum accepted and maximum + 1 refused; WW-110 full quota refusal and adjacent half-open intervals; WW-111 end + 9 refused/end + 10 accepted; WW-112 last vehicle and last quota slot races; WW-113 inactive, maintenance, a vehicle allocated to another organization, immediate 19% refusal/20% acceptance, 4-minute refusal/5-minute acceptance, and 30-day acceptance/31-day refusal; WW-238's exact A/B/C example with selected order B, A, C.
- The Cucumber context's application clock (`AcceptanceClock`) follows system time. Booking scenarios pin it in their first `Given` and every scenario releases it, so lead-time and horizon boundaries are exact while other domains keep real time. The existing five-minute refusal is retained.
- Focused run in `/tmp/ww30-composition-recovered`, cache `/tmp/ww30-m2-isolated`: `mvn -o -f app/backend/pom.xml -Dmaven.repo.local=/tmp/ww30-m2-isolated -DskipTests -DskipITs=false -Dit.test=AcceptanceIT -Dcucumber.filter.tags='@TEST_WW-109 or @TEST_WW-110 or @TEST_WW-111 or @TEST_WW-112 or @TEST_WW-113 or @TEST_WW-238' verify` passed. AcceptanceIT reported 398 discovered, 0 failures/errors, 383 skipped by the tag filter (15 executed scenarios).
- Focused `ReviewProbe2IT` also passed 9/9 in the same isolated composition, including the new metric assertions for a quota refusal and HTTP lock timeout. `workwheels.booking.lock_wait` now stops in `finally`; both missing-department branches use the same `AccessDeniedException` factory.
- The first global `make verify` of 2026-12-17 (recovered composition) is superseded and was misattributed: see [review-disposition.md](review-disposition.md#self-review-follow-up--2026-12-17).
- Added `CreateBookingAccessDeniedTest` after the global run; its focused run passed 1/1 in the same composition/cache. It pins the shared missing-department `AccessDeniedException` type and message used by the admission probe and locked path. `mvn ... spotless:apply` had completed before this test was added; final `git diff --check` is recorded after documentation updates.

## Self-review follow-up — 2026-12-17

- WW-113 "allocated to another organization" now uses a vehicle at the client's own hub reallocated to another organization; the foreign-hub 404 stays under WW-115 only.
- The context-wide fixed clock was replaced by `AcceptanceClock` (pinned per booking scenario, released after every scenario).
- `make verify` ran once, at exit 0, in a clean composition `/tmp/ww30-composition-20261217` (scratch, detached `a221143`: a real `git merge` of `WW-30-booking` at `68e0228` onto the composition base `be93ec4`, plus the three earlier composition-only adjustments to `FlywayUpgradeIT`, `DepartmentSteps` and `AccountConcurrencyIT`), with Maven cache `/tmp/ww30-m2-isolated`: Spotless, frontend lint and Ruff passed; Surefire 865/865; Failsafe 1,057/1,057 with zero failures, errors and skips, including `AcceptanceIT` 398/398 and `BookingConcurrencyIT` 4/4; frontend 250 tests and production build; simulator 6 tests; setup-env and doc-tool tests; promtool and monitoring overlay; strict documentation build.
- Merging into the integration stack conflicts in `CucumberSpringConfiguration`, test `ApiClient` and frontend `api.ts`. Keep both sides: the stack's `implements IdentityProviderDoubles` and Prometheus `@DynamicPropertySource` plus WW-30's `AcceptanceClockConfiguration` import; the stack's `fieldsOf` plus WW-30's `alternatives`.

## Integration and external synchronization

The WW-30 branch's existing local changes cover the booking API, ranking and request policy, alternatives, reassignment event handling and pagination, Cucumber tags WW-108–WW-115, PICT quota rows, and UI controls. This review correction adds the WW-109..WW-113 and WW-238 executable cases plus the two minor fixes. The exact implemented and pending evidence for the original findings and this correction is in [review-disposition.md](review-disposition.md).

The dependent stories WW-29, WW-31, and WW-87 need their owners to synchronize the alternatives contract, shared selector, and start-time contract. The Product Specification source document and generated snapshot need owner synchronization. ADR 0010 still describes the prior BR20 priority; an architecture owner should decide whether a superseding ADR is needed. Jira WW-30 AC1/AC6 and Xray WW-108–WW-115 need expected-result/import synchronization and remote execution. No colleague branches, Jira, Xray, PR, remote, or deployment were changed.

## TDD and authorship

For BR20 and the five-minute lead rule, changed assertions were run against the prior behavior before implementation and failed; the focused green run is listed above. No retroactive TDD evidence is claimed for older tests or the other fixes. Codex authored the changes and local test work; independent review and PO/QA acceptance remain external gates.
