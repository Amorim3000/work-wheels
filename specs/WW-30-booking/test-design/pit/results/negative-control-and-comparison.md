# WW-30 deterministic quota negative control and T055 comparison

Run date: 2026-12-16. Mutations were applied only in isolated temporary compositions, never in the feature worktree. The current composition's `UseRulesService.java` SHA-256 is `cdd9dfdfcb4635dfd3c60bdbd8762c7ec427299457a94aa45db374fd8dab4e25`, matching the saved safe-source hash.

## T030 control

`BookingQuotaNegativeControlIT#quotaLockPreventsDeterministicallyForcedDoubleAdmission` installs a test-only `BEFORE INSERT` trigger that blocks both requests on one PostgreSQL advisory lock. It waits until `pg_stat_activity` reports both database lock waiters before releasing them. With quota locks present, the independent oracle requires exactly one acceptance, one `QUOTA_EXCEEDED`, and one committed booking. The final global run in `/tmp/ww30-composition-recovered/.ww30-make-verify-final-validated.log` reports this test passing (1/1).

The recorded no-lock variant replaced `UseRulesService.lockForQuota` with `return seen;`, removing organization and department serialization locks. The recorded outcome was a deterministic failure at the admission-count assertion: expected 1, observed 2. A second reported run in the T055 M14 comparison reproduced double admission. Both mutation runs restored the source; the SHA above confirms the current safe source. The raw `/tmp/ww30-*.log` files from the earlier session were removed when the temporary directory was reset, so their outputs are represented here as preserved session results, not currently reopenable raw logs. No mutant is active in the feature worktree or recovered composition.

## T031 contention evidence

`BookingConcurrencyIT` uses 200 workers for 200 contenders, asserts every worker reaches the start gate, requires observable PostgreSQL lock waiters each round, fails on gate/request timeouts, rejects every `BOOKING_BUSY`, and accepts only the designed business refusal. The approved protocol requires 50 rounds per 200-attempt race. The final global run `/tmp/ww30-composition-recovered/.ww30-make-verify-final-validated.log` passed all 3 tests: 50 last-vehicle rounds, 50 last-quota-slot rounds, and the membership-transfer race. Committed overlap/quota invariants were checked after every measured round.

## API PICT and properties

The fresh global verification log reports `BookingPictApiIT` passing (1/1); that test executes all 732 generated refusal vectors through `POST /api/v1/bookings`, with the fixed test clock, synthetic fixtures, independent allowed-fault sets, and no-persistence/foreign-tenant assertions. `BookingJqwikPropertiesTest` passed 13 properties at 1,000 tries each. The 404/404 pairwise and 120/84 exhaustive generation checks remain recorded in `pict/results/README.md`. These results do not resolve the additional matrices whose oracle is explicitly marked pending in the approved design.

## T055 comparison: M14 only

The historical conventional quota unit suite against the no-lock M14 variant passed 25/25 (2 booking-domain and 23 organization-domain quota tests); the deterministic advanced PostgreSQL control against that same variant failed because it observed double admission (`expected 1`, observed `2`). This is one reported differential detection result, not the planned M01–M16 comparison. The raw variant logs were in the reset temporary directory and are no longer available to reopen; no aggregate detection rate or general effectiveness claim is made.

M01–M13 and M15–M16 have not been seeded and compared. The full conventional-versus-advanced protocol, including same-SHA and same-seed records, per-mutant outputs, timings and reviewer confirmation, remains open. Do not infer completion of T055 from PIT's separate 84/84 domain-mutant report.
