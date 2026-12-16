# WW-30 deterministic quota negative control and T055 comparison

Run date: 2026-12-16. Mutations were applied only in isolated temporary compositions, never in the feature worktree. The current composition's `UseRulesService.java` SHA-256 is `cdd9dfdfcb4635dfd3c60bdbd8762c7ec427299457a94aa45db374fd8dab4e25`, matching the saved safe-source hash.

## T030 control

`BookingQuotaNegativeControlIT#quotaLockPreventsDeterministicallyForcedDoubleAdmission` installs a test-only `BEFORE INSERT` trigger that blocks both requests on one PostgreSQL advisory lock. It waits until `pg_stat_activity` reports both database lock waiters before releasing them. With quota locks present, the independent oracle requires exactly one acceptance, one `QUOTA_EXCEEDED`, and one committed booking. The final global run in `/tmp/ww30-composition-recovered/.ww30-make-verify-final-validated.log` reports this test passing (1/1).

The no-lock variant replaced `UseRulesService.lockForQuota` with `return seen;`, removing organization and department serialization locks. It was freshly reapplied and run in `/tmp/ww30-t055-snapshot`, an isolated copy of the recovered composition. The conventional quota unit selection passed 30/30 (`/tmp/ww30-t055-M14-conventional.log`); `BookingQuotaNegativeControlIT` failed at the independent admission-count assertion, expected 1, observed 2 (`/tmp/ww30-t055-M14-advanced.log`). The mutant was restored in that snapshot, and the safe SHA above matches both it and the recovered composition. No mutant is active in the feature worktree or verified composition.

## T031 contention evidence

`BookingConcurrencyIT` uses 200 workers for 200 contenders, asserts every worker reaches the start gate, requires observable PostgreSQL lock waiters each round, fails on gate/request timeouts, rejects every `BOOKING_BUSY`, and accepts only the designed business refusal. The approved protocol requires 50 rounds per 200-attempt race. The final global run `/tmp/ww30-composition-recovered/.ww30-make-verify-final-validated.log` passed all 3 tests: 50 last-vehicle rounds, 50 last-quota-slot rounds, and the membership-transfer race. Committed overlap/quota invariants were checked after every measured round.

## API PICT and properties

The fresh global verification log reports `BookingPictApiIT` passing (1/1); that test executes all 732 generated refusal vectors through `POST /api/v1/bookings`, with the fixed test clock, synthetic fixtures, independent allowed-fault sets, and no-persistence/foreign-tenant assertions. `BookingJqwikPropertiesTest` passed 13 properties at 1,000 tries each. The 404/404 pairwise and 120/84 exhaustive generation checks remain recorded in `pict/results/README.md`. These results do not resolve the additional matrices whose oracle is explicitly marked pending in the approved design.

## T055 comparison: M14 only

The fresh conventional quota unit selection against the no-lock M14 variant passed 30/30 (2 booking-domain, 23 organization-domain and 5 quota-rule tests); the deterministic advanced PostgreSQL control against the same variant failed because it observed double admission (`expected 1`, observed `2`). Both command logs are retained in the session's isolated `/tmp` snapshot. This is one differential detection result, not the planned M01–M16 comparison. No aggregate detection rate or general effectiveness claim is made.

M01–M13 and M15–M16 have not been seeded and compared. The full conventional-versus-advanced protocol, including same-SHA and same-seed records, per-mutant outputs, timings and reviewer confirmation, remains open. Do not infer completion of T055 from PIT's separate 84/84 domain-mutant report.

## Additional targeted M01 probe

An isolated M01 variant changed the right boundary of `BookingInterval.overlaps` to be closed. The selected conventional domain suite failed in `BookingIntervalTest` (1 failure of 2); the selected advanced jqwik suite failed 2 of 13 properties. Logs: `/tmp/ww30-t055-M01-conventional.log` and `/tmp/ww30-t055-M01-advanced.log`. The mutant was restored; the snapshot's safe `BookingInterval.java` SHA matches the feature worktree (`c7cc3b746bc6c5f99e24bdfce31def943174b3dedbe272db1cd222aab00f53aa`). This targeted probe is recorded as detected by both selections. It does not complete the defined C-versus-C+A protocol or establish an incremental advanced-suite advantage. The remaining M02–M13 and M15–M16 experiments are open.
