# AI execution log — WW-87

- **Date:** 2026-12-16
- **Task:** WW-87 — Start a trip
- **Agent/tool/model:** Codex, OpenAI GPT-6
- **Objective:** Implement WW-87 from the prepared Spec Kit artifacts while composing the local WW-30 base and required dependencies.

## Output

- Brought the prepared WW-87 package from the read-only PR #125 branch into this worktree; did not regenerate spec, plan or test design.
- Recorded the PO authorization and PR #125 Q-23 decisions in `decisions.md`, updated the related start oracles, and added the WW-94 mapping.
- Added `Trip`/`TripStatus`, the pure `TripStartPolicy` (stored half-open deadline, in-flight grace/no-show interaction), five boundary tests and two jqwik properties, the immutable ledger entry state model and unit tests, and the shared V23 `trip_and_ledger` migration with WW-88 schema fields.
- Composed the current local main and local WW-30 base, then the WW-24/WW-33/WW-86 dependency stack; adapted `VehicleRepository`, telemetry/fleet test contract and reporting-access API where the merged branches exposed incompatible interfaces.

## Decision provenance

Product decisions are the PO's direct authorization in this session and the linked GitHub comments in `decisions.md`. They are not independent QA approval. The prepared independent test design is attributed to its original authors as documented in its README; Codex did not claim to be that independent designer.

## Verification

- `javac` of the new domain classes: passed.
- `mvn -q -f app/backend/pom.xml -Dtest=LedgerEntryTest,TripTest test`: passed after correcting the test to assert against the failed aggregate instance.
- `mvn -q -f app/backend/pom.xml -Dtest=TelemetryServiceTest,LedgerEntryTest,TripTest test`: passed after aligning the dependency test fake with `FleetApi`'s in-use guard.
- `./mvnw -q -Dtest=TripStartPolicyTest,TripStartPolicyPropertiesTest spotless:apply test` from `app/backend`: passed (5 deterministic tests; jqwik 1,000 + 61 generated/exhaustive checks).
- `mvn -q -f app/backend/pom.xml -Dtest=TripTest,LedgerEntryTest -Dit.test=FlywayUpgradeIT#tripAndLedgerMigrationCreatesTenantProtectedSharedTables verify`: passed; 6 focused unit tests and the selected V1–V23 Testcontainers migration scenario passed.
- `make verify BASE_PROJECT=ww87-88 PORT_OFFSET=40`: Spotless, frontend lint/typecheck and Ruff passed; backend unit suite reached 867 tests with one failure in `PrometheusMetricsSourceTest.anOrganizationIsAskedForByIdAndHasNoLagYet`. Isolated rerun reproduces missing WireMock requests; implementation and test are unchanged from local `main` `63b6ada`, so this is a pre-existing WW-117 failure, not a WW-87 change. The remaining verify stages did not run after backend failure.
- `make e2e BASE_PROJECT=ww87-88 PORT_OFFSET=40`: images built; isolated E2E stack failed health startup because Authentik remained unhealthy; the Makefile removed its own containers and volumes. Playwright did not run.
- Stripe test mode was not run: no authorized test credentials were present in this session. No Xray execution, independent review, QA approval or acceptance is claimed.

## Continued implementation checkpoint — 2026-12-16

- Added billing hold/release application services, Stripe test-mode HTTP client and WireMock tests, tenant-scoped reconciler, trip start/read API and persistence, no-show/window clock, fleet lifecycle start effects, reporting bridge and frontend trip screen. Added a mocked trip-start test and pure release-state tests.
- Corrected immediate-use `Idempotency-Key` validation, activation safety recheck, `AVAILABLE` vehicle start, return decision reads after vehicle lock, release classification using pre-cancel Stripe state, and billing/clock metrics. Added end-trip service lock-order/completion test.
- Focused evidence: five `StripeClientTest`, two `TripControllerTest`, one `TripStartServiceTest`, one `EndTripServiceTest`, four `ReleaseSettlementTest`, fourteen `ArchitectureTest`, domain unit tests and jqwik properties passed. `ApplicationContextIT` passed after V24, and current sources passed `test-compile`.
- Not run in this checkpoint: global make checks, E2E, full billing/recovery/concurrency/RLS suites, Stripe test-mode credentials/run, Xray or independent acceptance. No user data or secrets were added. Local commits remain pending.
## Continuation after pushed checkpoint — 2026-12-16

- Committed and pushed the in-progress combined checkpoint as `3396994` on `origin/WW-87-88-implementation` after explicit user instruction. Further edits below are still local and uncommitted; no other worktree or remote branch was changed.
- Added persistent `vehicle_swapped` tracking (V25), kept `FlywayUpgradeIT` migration counts aligned with V25, and verified `TripTest` plus all Flyway upgrade scenarios on PostgreSQL 18.
- Added confirmed-booking cancellation handling for an in-flight `STARTING` attempt: fail the attempt, cancel the booking, release its vehicle reservation and queue the deposit release. Added a Tx2 cancellation-state recheck. `BookingCancellationTest` passed (2 tests); broader cancellation/start races remain pending.
- Added tenant checks for trip and ledger, OpenAPI/refusal mappings, and a provider retry IT. `DepositsContractIT` passed in the last run (3 tests); the newly added fourth retry-after-500 test has not run yet. The first `TripRlsIT` run observed PostgreSQL reject the cross-tenant insert and hide the row from the other tenant, but failed because the assertion inspected Spring's wrapper message instead of the SQL root cause; the assertion now checks the root cause and needs rerunning.
- Focused evidence after the checkpoint: `EndTripServiceTest` 2/2, `VehiclePlacementReturnTest` 3/3, `TripStartServiceTest` 1/1, `TripQueryServiceTest` 3/3, the selected domain/controller/architecture tests passed, and test compilation passed before the latest OpenAPI/handler/retry-test edits.
- Remaining final evidence: rerun focused backend tests including the new retry IT and corrected trip RLS IT; rerun frontend lint/build after 30-second warning polling; install E2E dependencies via the repository's isolated `make e2e` flow and execute it only after implementation is complete. Global checks, updated handoffs/traceability, independent QA/Xray/review and acceptance are still pending.

## Continued implementation and validation — 2026-12-16

- Tool/model: Codex agent (GPT-6, via the OpenAI Codex API). Implemented the remaining trip lifecycle, billing, fleet, API, React and test changes already recorded in the source commits; reviewed the resulting diffs and reports.
- New review finding: client-manager department usage returned 403 because `TenantContextFilter` never set `ReportingAccess.MANAGED_ORGANIZATION`. Added a filter unit regression, observed it fail with null, then set the attribute from the role-specific membership. Focused unit and reporting ITs passed.
- Verification evidence: `make test` passed 927 tests; `make lint` passed. `DepositsContractIT` 4/4, `TripRlsIT` 1/1, department-usage ITs 13/13, and `FlywayUpgradeIT` 16/16 passed. PIT evidence is 209/209 killed (100%).
- Validation limitations: `make integration` first hit the already documented Prometheus test; direct Failsafe reached 1044 tests, then Cucumber encountered connection-slot exhaustion and one synthetic seed inventory failure. Isolated Cucumber encountered unrelated undefined steps, Mockito matcher misuse and unavailable Authentik. Frontend build had 251/252 tests, with the unrelated Areas relocation expectation failing. Isolated E2E had 131/141, with all three trip scenarios passing and ten failures in existing non-trip specs. The initial E2E port offset conflicted with `ww29aud`; selected an unused offset and never modified that stack.
- `make verify`: lint and 927 unit tests passed; the integration phase reached Failsafe, then failed when the Cucumber Spring context could not acquire a PostgreSQL connection (`remaining connection slots are reserved`), causing 393 scenario errors. Other integration tests passed. `make frontend-build` separately failed only at the existing `Areas.test.ts` mismatch; simulator (6), scripts (10), monitoring (both promtool files and overlay), and strict docs build passed when run independently.
- No Stripe test credentials, Xray execution, independent review/approval or acceptance were available or claimed.

## Reconciler retry follow-up — 2026-12-16

- The WW-88 billing contract now uses the real `Reconciler` to retry a provider HTTP 500 on a pending release and verify the same provider key is reused. The focused `DepositsContractIT` passed 4/4; this supports WW-87 T016 while leaving process restart, RLS/multi-organization worker isolation, and `SKIP LOCKED` coverage pending.
- Extended `TripStartServiceTest` to retry after an active trip exists and verify the existing trip is returned without preparing a second hold. Focused test passed; concurrent start/recovery and end-to-end retry cases are still pending.
- Added a WireMock failure-injection contract: the first hold-create call returns HTTP 500, retry uses the same trip-scoped key, confirms the hold, and leaves one hold ledger row. `DepositsContractIT` passed 5/5. Full replay/mismatch/forgotten-key simulation and SLO7 negative control remain pending.
- Added `DepositsContractIT.releaseDoesNotChangeFailedOrClosedHold`; focused Failsafe passed 5/5. The PostgreSQL contract confirms terminal FAILED/CLOSED holds result in `NOTHING_HELD`, no mutation and no release ledger row. Broader transition/concurrency coverage remains pending.
- Added a RED-first `StripeClientTest` for provider status enum validation: it failed because unknown statuses were accepted, then passed after the client rejected statuses outside the documented PaymentIntent set. Focused suite passed 6/6; amount validation and full provider fault/redaction coverage remain pending.
- Added a barrier-based concurrent hold-preparation contract to `DepositsContractIT`; against Testcontainers PostgreSQL, two callers leave one hold row and one lease claimant. The focused class passed 7/7; provider-call and stale-lease races remain open.
- Added a RED-first Stripe create amount mismatch test; it failed because `StripeClient` trusted the provider amount. Create now fails closed if the response amount does not equal the frozen amount. `StripeClientTest` and `DepositsContractIT` passed 7/7 each; confirm/retrieve consistency remains uncovered.
- Ran final `make verify` on 2026-12-17: lint and 930 unit tests passed; Failsafe completed 1055 tests with one pre-existing synthetic inventory failure and 393 AcceptanceIT context errors (`Unable to determine Dialect without JDBC metadata`). The integration phase ended before remaining verify stages. Focused Stripe/billing suites passed 7/7.
- Inspected composed WW-30 code/test commits `12ddb51`, `02856c8`, and `6de993f` for shared booking API effects; the compatibility tests `BookingConcurrencyIT` (3), `BookingRelocationReassignmentIT` (4), and `CreateBookingIT` (12) passed in the global run. No other worktree or branch was changed.

## T034 trip-read ownership — 2026-12-17

Codex (GPT-6) added the focused PostgreSQL/MockMvc contract `EndTripConcurrencyIT.tripReadsHideAttemptsAndOtherEmployeesActiveTrips`. It passed 1/1 after correcting a fixture to satisfy the database's required failure reason. It verifies active-trip privacy between employees, hides a failed start attempt as 404, and returns 204 when the authenticated employee has no active trip. History pagination and cross-story status contracts remain pending; no global suite was rerun.

## T041 no-show clock follow-up — 2026-12-17

- Added `BookingClockIT` with a fixed test clock and synthetic PostgreSQL tenant/hub/booking/trip fixtures. Focused Failsafe now passes 3/3: expiry release outcome, one sweep processing due bookings in two organizations, and the approved 45-second in-flight grace.
- T041 remains partial only for its 200-iteration start/no-show latch race; two-organization listing is covered.
- This test was added after the red global `make verify`; it does not change or resolve that global result.

## Final focused continuation — 2026-12-17

- Tool/model: Codex agent (GPT-6). Resumed from the user's checkpoint request; preserved the existing 20 local commits and did not update the remote during this work.
- Grouped unit suites passed: `TripStartServiceTest` 2/2, `StripeClientTest` 8/8, `SettlementServiceTest` 1/1, `EndTripServiceTest` 3/3. Grouped PostgreSQL integration suites passed: `StartConcurrencyIT` 1/1, `BookingClockIT` 4/4, `DepositsContractIT` 11/11, `EndTripConcurrencyIT` 12/12, `VehicleReturnConcurrencyIT` 2/2.
- No production changes were needed in this resumed pass. Current tests verify the 200-iteration deadline race, same-booking concurrent start, and provider create/release recovery. Q-21 threshold/window and deployment scope remain undecided; test-mode Stripe, QA/Xray and human acceptance are not claimed.
- The stale output collected from an earlier pre-checkpoint session showed two failures. The resumed combined run and current reports pass; `make verify` was not repeated, per instruction, because the known unrelated integration failures remain recorded.
- Added jqwik `LedgerEntryPropertiesTest.eventSequencesNeverLoseTheFrozenIdentityOrSucceedWithoutAProviderIntent`; 250 generated event sequences passed. The property checks frozen row identity/key/amount and forbids success without a provider reference. Together with `DepositsContractIT` duplicate/concurrent preparation evidence and the V23 unique constraint, T011 is marked complete.
- Extended Stripe response validation to require a positive amount and compare every create/retrieve/confirm/cancel reply to the frozen ledger amount. PostgreSQL/WireMock contracts confirm a mismatching retrieve does not issue confirm and a mismatching confirm leaves the hold pending. `StripeClientTest` passed 8/8 and `DepositsContractIT` passed 10/10; T014 remains partial for the broader fault and redaction matrix.
- Updated T012 to complete using the latest 10/10 `DepositsContractIT` report, which now covers all hold states, repeated operations, settlement idempotency, lease contention, unique-row behavior and concurrent preparation.


## Continuação focada — 2026-12-17

- Ferramenta/modelo: Codex agent (GPT-6). Preservados os commits existentes e o transcript local não rastreado.
- Alteração técnica: correção da resposta do start concorrente idempotente; cobertura de lost-create retry com mesmas chaves, provider 429, bulkhead, fake stateful de Fleet e corridas de efeitos da frota.
- Evidência: suites unitárias agrupadas 14/14; Failsafe focado 36/36. Primeiro run encontrou apenas a hipótese errada de contador absoluto num registry partilhado; o teste passou a comparar delta por chamada e o run final ficou verde.
- QA independente, test mode Stripe, Xray, revisão humana e aceitação não foram executados nem são alegados. `make verify` não foi repetido devido às falhas globais conhecidas e documentadas.


### Lost confirm response recovery — 2026-12-17

Added a PostgreSQL/WireMock contract showing that a retry after HTTP 500 on confirm retrieves the existing PaymentIntent, reuses the confirm key and settles one hold. Billing IT passed 14/14; grouped Failsafe passed 37/37. Full SLO7 process-restart/fault schedule remains open.


### Payment soak and concurrent reconciliation — 2026-12-17

Added a 50-booking deterministic failure soak (100 observed HTTP 500s and 100 retries) and a two-worker release-reconciliation race (one provider cancellation). Billing IT passed 16/16; final grouped Failsafe passed 39/39. SLO7 remains partial: no full F1–F8 schedule, restart windows or control clients are claimed.

### Final implementation continuation — 2026-12-17

Codex (GPT-6) added the Q-21 shared per-subject request limiter (configurable 10 per 60 seconds across both start routes), concurrency and HTTP contract tests, plus the final evidence updates. `make test` 938/938, `make lint`, `make docs-build`, and grouped focused Failsafe 38/38 passed. Full SLO7 fault distribution, negative controls and process restart remain incomplete; external Stripe/QA/Xray/review/acceptance evidence is not claimed.

### Review corrections — 2026-12-17

Claude Code (Claude Opus 5.5) reviewed the branch at `bd26388` and, at the assignee's request, corrected the findings and wrote the regression, race, SLO7, acceptance and browser tests. The reviewer and the author of these corrections are the same tool, so this is not an independent review. Evidence and pending items: [handoff](../WW-87-start-use/handoff.md), "Review corrections".

### Final technical closure — 2026-12-18

Claude Code (Claude Opus 5.5), at the assignee's request, closed the executable technical items of both stories on PR #162. What it produced:

- SonarCloud reliability findings on new code (6, Quality Gate C): dead `null` checks on `TransactionTemplate.execute` results (Spring 7 types them with the callback's nullness), callbacks that returned `null` against that contract (now `Optional`), and a single-pass loop in vehicle selection. No exclusion or suppression was added.
- Merge of `origin/main` (WW-86 final, WW-83 AI log): conflicts resolved keeping both sides; the shared AI log keeps main's section numbers.
- Tests with independent oracles and a negative control each (the control was applied in the working copy, shown to fail, and reverted): Stripe redaction matrix (T014/T051), six reconciler workers (T016), real withdrawal of the vehicle of an open attempt (T037), start-effects state table (T020), history pagination and the WW-31 status read (T034), pending-age gauge (T051).
- One product-code fix found by those tests: `leaveHubForTrip` threw for a reservation deactivated during STARTING instead of refusing by value.
- One oracle error of its own, caught by the first run: it compared UUIDs with `UUID.compareTo` (signed) while PostgreSQL orders them unsigned; corrected in the test, not in the product.

The author and the reviewer of this work are the same tool: this is not an independent review. Human review, QA oracle approval, Xray, Stripe test mode and PO/QA acceptance were not done and are not claimed. Results: `handoff.md`, "Final technical closure".
