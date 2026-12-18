> Status: **Draft / Pending independent approval. Approver: none.** For a fresh implementation session. Not written or approved by the assignee. Nothing was implemented, executed or committed by the spec author.

# Handoff — WW-87

> **Current implementation status (2026-12-17):** use the final focused continuation and `tasks.md` below for the current branch state. Earlier handoffs in this file are historical checkpoint snapshots; their “pending” lists and validation counts are superseded where later sections record completion. The current branch is `WW-87-88-implementation`.

- **Worktree and branch:** `worktrees/WW-87-start-use`, branch `WW-87-start-use`, base `origin/main` 20e7711. Feature dir `specs/WW-87-start-use/`; select with `SPECIFY_FEATURE_DIRECTORY=specs/WW-87-start-use` (no pointer file committed).
- **What does not exist on main (20e7711):** `booking`, `billing`, hubs, rules, departments API, accounts, `VehicleHubs`, `MaintenanceApi`, `FreshnessPolicy` consumers. They live on Francisco's unmerged branches (e.g. WW-105 `88539de`, WW-23 `bc63a08`, WW-86 `1d4ea45`/`c4700fc`, WW-22 `517a430`, WW-91 `a2d1641`, WW-33 `a797945`, WW-24 `00954d9`, WW-117 `08f5eb5`, integration base `4518f49`, PR #121) and Nuno's (WW-116 `e235998`, WW-28 `27c441e`, PR #105/#106/#107). Implement on a **local integration branch** composed from them or after they merge (XD-20 order: WW-105, WW-13/23, WW-86 then WW-22, **WW-30**, WW-24, WW-91/33, **WW-88**). Re-check SHAs and the first free migration number at rebase. **Migration order:** WW-30 `booking`, then this story's `trip_and_ledger` (WW-88, WW-29, WW-31 add none), WW-85's own migration (organization e-mail domains and invitation source) independent; numbers at rebase (first free on the composed tree is V22; `FlywayUpgradeIT` counts are updated by whoever merges).
- **Dependencies on sibling specs (branch + path; written in parallel, not read in full):** branch `WW-30-booking`, `specs/WW-30-booking/` (data-model, `contracts/booking-ports.md`, `booking-reassignment.md`, `required-api-additions.md`, `rest-bookings.md`); branch `WW-31-modify-cancel`, `specs/WW-31-modify-cancel/contracts/`; branch `WW-88-end-use`, `specs/WW-88-end-use/contracts/` (`TripLifecycle` implementation, `CompletedTrips`, `historyOf`); branch `WW-29-availability-search`, `specs/WW-29-availability-search/contracts/availability-query.md` (text of `Availability`; code in WW-30's first PR).
- **Hard dependencies:** WW-30 (booking table, candidates, selector, create, `VehicleBookingsQuery`, `PersonBookingsPort`; **its first PR merges first**: any `booking..` class fails ArchUnit until both ports exist), WW-105 (`currentHub`, `HubCapacity`), WW-23 (`UseRulesApi`), WW-86/WW-22 (account lock, department), WW-117 (`FreshnessPolicy`), PR #80 (ADR 0019/0020, D-xx/P-x; unmerged, changes requested).
- **Document map:** [spec.md](spec.md) what and why; [plan.md](plan.md) how, locks, recovery; [research.md](research.md) alternatives and the Stripe verification record; [data-model.md](data-model.md); contracts: [trip-start-api](contracts/trip-start-api.md), [trip-lifecycle](contracts/trip-lifecycle.md), [billing-ledger-and-deposits](contracts/billing-ledger-and-deposits.md), [stripe-usage-and-test-layers](contracts/stripe-usage-and-test-layers.md), [fleet-vehicle-effects](contracts/fleet-vehicle-effects.md); [test-strategy.md](test-strategy.md); [traceability.md](traceability.md); [review-questions.md](review-questions.md); [tasks.md](tasks.md); [checklists/requirements.md](checklists/requirements.md); [quickstart.md](quickstart.md). `test-design/` (independent designer: README with findings and changes after the author's review fixes, `oracle-matrix.md`, `features/WW-87-start-use.feature` with 132 scenarios, concurrency and isolation, properties, PICT model) is **designed only**.
- **Approval gate (Checkpoint 1, QA Manual 4.1 and §2.3):** the Product Owner approves `spec.md` and `plan.md`; QA approves the test oracles. The AI author, the story assignee approving his own proposals, and the co-preparing developer do not count as approval. Who the independent Product Owner is: pending.
- **Implementation authorization and remaining review:** code implementation was explicitly authorized by the PO on 2026-12-16; PO answers (including Q-04 and Q-23) are recorded in `decisions.md`. Independent QA approval of the AC1–AC8 oracles, Xray execution, human review and acceptance remain outstanding. Review the composed fleet/account/security/billing cross-story contracts with their owners if changes are requested; these are no longer recorded as pre-implementation blockers for this authorized work.
- **Implementation order position:** after WW-30 core and the fleet contracts; build order WW-30 → {WW-29, WW-31, WW-87} → WW-88; WW-85 independent; billing can start first (needs only `TenantContext` and `Clock`). Plan §11.
- **Known risks:** unmerged upstream; Stripe behaviour not run (S4, S14, S20, S21, S23 unverified); hold expiry vs overdue (Q-14); `STARTING` rows leaking into reads; lock contention at a hub; migration number moves at rebase; lock waits (`lock_timeout`, 503 `BOOKING_BUSY`) are new code; Stripe throttling values are proposals.
- **Limits of the author (an agent):** nothing was executed or compiled; no Stripe call, no credential; Figure 3.4 was not readable as text; D-12, D-15, D-17 text not found; Stripe was re-read only through its documentation (cancel S3/S4, rate limits S25); the code facts come from reading branches at the SHAs above, not from running them.
- **Checks to run when implemented:** `make test`, `make integration`, `make frontend-build`, `make verify`, `make docs-build` for docs (strict build run once on a preparation worktree: exit 0; the CI job MkDocs strict runs on the PR); the opt-in Stripe test-mode suite by a person with a test key.
- **Not done in this phase:** implementation, `/speckit-implement`, execution or approval of the designed tests, Xray Test creation/split in Jira, Jira, ADR, Product Specification or Xray edits (requests to their owners are in `review-questions.md` and `test-design/README.md`), any commit; the row for this folder in `specs/README.md` (not updated by any I4 PR) is added when the story is merged.
- **AI assistance and sign-off (`qa/handoff-contract.md` sections 3 and 4):** tool and model: an AI agent (Claude Code; exact model to be confirmed by the person who runs the review); it produced the spec package, and a separate agent produced `test-design/`. Independent review: pending. Sign-off: pending, never filled in by the author or an agent.
- **Spec Kit note:** the feature folder was created by hand (`mkdir`); the Spec Kit create script was not used to avoid moving branches.

## Implementation-session handoff — 2026-12-16

- **Authorization/provenance:** Afonso Amorim authorized implementation of WW-87 and WW-88 as PO/responsible owner. Q-23 and other published PO decisions are recorded in `decisions.md` and linked to PR #125 comments 7697322367, 7698131072 and 7776316568. No independent QA approval, Xray execution, human review or acceptance is claimed.
- **Isolation/base:** exclusive worktree `../work-wheels-WW-87-88`, branch `WW-87-88-implementation`. Local WW-30 HEAD `99f8538` was verified; current local `main` `63b6ada` was merged at `2f6f22c`. PR doc branches were read via `origin/WW-87-start-use` `9d66617` and `origin/WW-88-end-use` `a40636a`; source branches remain untouched.
- **Dependency composition:** merged dependency heads `origin/WW-24-department-usage` `00954d9`, `origin/WW-33-relocate-vehicles` `a797945`, and `origin/WW-86-account-admin` `7fdcc89` as merge commits `9231b95`, `cd1155c`, `960fc80`; selected WW-24/WW-33 API compatibility was applied. Earlier broad merge conflicts were aborted before this composition. Review the composed integration diff; this is a local integration branch, not an upstream merge.
- **Implemented checkpoint:** V23 `trip_and_ledger` migration (including WW-88 end fields and forced RLS), framework-free `Trip`/`TripStatus`, `TripStartPolicy` and `LedgerEntry`/`EntryStatus`/`EntryKind` foundations, focused domain tests and jqwik boundary properties, initial Q-23 reconciliation. This is only a foundation, not the WW-87 or WW-88 flows.
- **Verification:** `mvn -q -f app/backend/pom.xml -Dtest=TripTest,LedgerEntryTest -Dit.test=FlywayUpgradeIT#tripAndLedgerMigrationCreatesTenantProtectedSharedTables verify` passed (6 focused unit tests and the selected V1–V23 Testcontainers migration scenario). `TelemetryServiceTest` plus the two domain tests passed separately. `make verify` reached 867 backend tests with one reproducible pre-existing WW-117 `PrometheusMetricsSourceTest` failure; frontend lint/typecheck and Ruff passed, while later verify stages were skipped. `make e2e` built images but Authentik did not become healthy and Playwright did not start; its own stack/volumes were cleaned. Full task suites, SLO7, story Cucumber, concurrency, PICT and Playwright remain unrun. No Stripe credentials or test-mode call were available or made.
- **Spec Kit:** `/speckit-implement` is not installed/exposed in this environment (`specify` executable and matching skill/command were not found); prepared artifacts were used without regeneration.
- **Xray:** `xray-mapping.md` maps planned Tests from WW-94; placeholders remain because QA has not supplied/created Test keys. No Xray execution is claimed.
- **Remaining:** nearly all implementation tasks: billing provider/reconciliation, start/return services and APIs, lifecycle/fleet effects, booking clock/no-show and reassignment integration, frontend, concurrency/recovery, WW-88 capacity alternatives/extension/settlement/completed reads, and full verification/evidence. Story is not ready for independent review.

## Resume checkpoint — 2026-12-16 (after implementation pass)

- **Current tree:** branch `WW-87-88-implementation`, starting from `d7e3b2f`; changes are uncommitted. No other worktree was changed. No push, merge, or local story commit has been made.
- **Spec Kit:** `specify` remains unavailable; prepared artifacts were used as directed.
- **Implemented since the previous checkpoint:** billing API and `DepositsService` hold/release protocol, test-mode `StripeClient`, `Reconciler` with retry/listing and metrics, trip start/read/write ports and JDBC adapter, V24 active-trip uniqueness guard, start/end controllers, clock/no-show processing, return capacity and fleet lifecycle methods, completed-trip reporting adapter, React `Trips` page. Corrections in this pass include the `AVAILABLE`→`IN_USE` activation path, activation hard-safety recheck, required immediate-use idempotency key, return decision reads after vehicle lock, release reconciliation status based on the pre-cancel provider state, ledger hold-before-release lock order, and clock/billing metrics.
- **Evidence:** `ApplicationContextIT` passed with 24 migrations before the final clock/billing metric wiring (report `app/backend/target/failsafe-reports/pt.ua.workwheels.ApplicationContextIT.txt`); rerun it on resume. Focused tests passed: `StripeClientTest` 5; `TripControllerTest` 2; `TripStartServiceTest` 1; `EndTripServiceTest` 1; `ReleaseSettlementTest` 4; `ArchitectureTest` 14; domain tests and jqwik properties are listed in `target/surefire-reports`. Latest `mvn -q -f app/backend/pom.xml -DskipTests -DskipITs test-compile` passed after the current source edits; rerun focused tests after the final metric changes.
- **Not yet run:** global `make test`, `make integration`, `make frontend-build`, `make verify`; E2E; SLO7, billing/reconciler crash/restart/concurrency/RLS, start/no-show race suites, return-vs-capacity concurrency, PIT, Playwright/axe. The previously documented unrelated Prometheus test and Authentik startup failures remain known; this pass did not rerun them.
- **External evidence still unavailable:** no Stripe test credential or live test-mode run; no QA-created Xray split keys/import, independent oracle approval, independent AI review, or PO/QA acceptance. XD-22 quota shrink remains unimplemented pending its recorded decision. Do not mark any of those complete without new evidence.
- **Next on resume:** inspect `git diff` and finish focused tests for the changed billing/reconciler and API code; run lint/frontend build and targeted integration checks, then user-requested global checks; refresh WW-30 integration history, write final evidence/status, and create two organized local commits (WW-87 then WW-88) without push/merge.

## Latest continuation and validation — 2026-12-16

- Commits through `049ad56` (including the WW-87 and WW-88 evidence commits that had been local) were pushed to `origin/WW-87-88-implementation` after the user's explicit request. Later focused return-concurrency evidence is in local commit `908f190`; no push or merge followed it.
- `make test` passed 927 tests; `make lint` passed. Billing contract 4/4, trip RLS 1/1, department-usage ITs 13/13, and Flyway upgrades 16/16 passed. PIT killed 209/209 mutants. Isolated Playwright passed all 3 trip flows; the full run was 131/141.
- `make integration` first stopped at the known intermittent pre-existing Prometheus test. A later `make verify` passed lint and unit tests, then Failsafe reached 1044 tests and failed at the 393-scenario Cucumber suite because PostgreSQL had no free connection slots. Other integrations passed. `make frontend-build` was 251/252 due the unrelated `Areas.test.ts` relocation expectation. Simulator, scripts, monitoring and strict docs targets passed independently.
- No Stripe test key/run, QA-created Xray keys/import, independent review, QA approval or acceptance is claimed. The advanced no-show/start/provider/restart/rate-limit matrices and external sign-offs remain pending where marked in [tasks.md](tasks.md). This worktree is ready for independent code review with those limits visible; it is not represented as QA-accepted.
- Latest global `make verify` added one unit test (928 passed) and reached 1046 Failsafe cases. It reported the return-capacity test's missing `ACCEPTED_WITH_MARGIN_WARNING` allowance, now fixed with a focused pass of both `VehicleReturnConcurrencyIT` tests; it also reported the previously observed `SyntheticDataLoaderIT` inventory mismatch and 393 Cucumber context errors caused by PostgreSQL connection-slot exhaustion. Focused `EndTripConcurrencyIT` now passes 1/1. This remains a red global validation result; it is not hidden by the focused reruns.

## Continuation after pushed checkpoint — 2026-12-17

- The user requested commit and push of work in progress; the pushed checkpoint is `aba1964`. Subsequent work is local only. Current branch `WW-87-88-implementation` is eight commits ahead of that remote checkpoint at `4813161` before the current uncommitted no-show test; no further push has been made.
- `BookingClockIT` now passes 3/3 with a fixed clock and PostgreSQL fixtures: expired `STARTING` release/vehicle/deposit/occupancy assertions, one-sweep processing across two organizations, and Q-04's 45-second in-flight grace followed by release after grace expiry. T041 remains partial only for its 200-iteration start/no-show latch race.
- T011 ledger invariant follow-up: jqwik `LedgerEntryPropertiesTest` passed 250 randomized event sequences, checking immutable trip/kind/key/amount and that `SUCCEEDED` always has a provider reference. Repeated/concurrent PostgreSQL hold preparation and V23 uniqueness supply the one-row oracle; T011 is marked complete. No new global validation was run.
- T014 amount follow-up: Stripe PaymentIntent replies now require an amount, and create/retrieve/confirm/cancel replies are checked against the frozen ledger amount. `StripeClientTest` passed 8/8; `DepositsContractIT` passed 10/10, including mismatch on retrieve (no confirm) and confirm (hold stays pending). Full fault-state and redaction cases remain.
- T012 ledger matrix is complete on the latest `DepositsContractIT` 10/10 report: all hold terminal states and absence, repeat prepare/release, Settlement idempotency, lease contention, unique-row behavior and concurrent preparation are covered.
- Current global result is the 2026-12-17 `make verify` described below: lint and 930 unit tests passed; Failsafe had one existing synthetic inventory assertion and 393 Cucumber context errors after JDBC metadata was unavailable. Frontend and later targets were not reached. Focused unrelated-to-global failures must not be presented as green global verification.
- Remaining work continues in `tasks.md`; external approvals/credentials and any pending product decisions remain gates. No Xray execution, Stripe test-mode result, independent review, PO/QA acceptance, push or merge is claimed after the checkpoint.

## Final focused continuation — 2026-12-17

- Resumed from the local checkpoint with branch `WW-87-88-implementation` 20 commits ahead of origin. The original 16 local commits and four subsequent continuation commits remain intact; no remote update was made during the resume.
- Grouped unit suites passed: `TripStartServiceTest` 2/2, `StripeClientTest` 8/8, `SettlementServiceTest` 1/1 and `EndTripServiceTest` 3/3. Grouped PostgreSQL integration suites passed: `StartConcurrencyIT` 1/1, `BookingClockIT` 4/4, `DepositsContractIT` 11/11, `EndTripConcurrencyIT` 12/12 and `VehicleReturnConcurrencyIT` 2/2 (30 integration tests total).
- The run covered two concurrent starts on one booking, the 200-iteration start/no-show deadline race, provider create/release recovery and return-capacity races. The resumed combined start/billing run passed; older collected output from a pre-checkpoint execution had two failures and was not the result of the resumed run.
- `make verify` was intentionally not repeated: its 2026-12-17 result remains one existing `SyntheticDataLoaderIT` inventory assertion and 393 Cucumber JDBC-dialect context errors. Stripe test-mode execution, QA approval of critical test oracles, Xray creation/import, human review and PO/QA acceptance remain external gates and do not prevent review preparation.
- At this checkpoint Q-21 was unresolved. This note is superseded by the current continuation below and `decisions.md`: Q-21 is implemented. Full SLO7 restart/fault schedule and external approvals remain pending.

## Current continuation — 2026-12-17

- Branch `WW-87-88-implementation` is 13 commits ahead of `origin/WW-87-88-implementation`; no push or merge was performed. The earlier global `make verify` remains red as detailed above and was not repeated, per the user's instruction to avoid redundant global validation.
- Added `EndTripConcurrencyIT.tripReadsHideAttemptsAndOtherEmployeesActiveTrips`: a same-organization second employee cannot see the owner's active trip (204), a valid failed start attempt is hidden from the owner as 404 `TRIP_NOT_FOUND`, and the active-trip endpoint returns 204 when no active trip remains. Focused Failsafe method passed 1/1. WW-87 T034 remains partial for history pagination and WW-30 cross-story status contract tests.
- The first test run rejected an invalid fixture lacking `failure_reason`; the fixture was corrected to `START_FAILED:BOOKING_RELEASED`, and the focused rerun passed. This was test setup only; no production code changed.
- After that global run, `DepositsContractIT` gained a create HTTP-500 retry scenario; the real Stripe adapter retries with the same idempotency key and the ledger retains one hold row. Focused contract class passed 5/5.
- The latest `DepositsContractIT` focused report is 5/5 after adding FAILED/CLOSED hold-state release checks. Those terminal states return `NOTHING_HELD`, preserve the hold, and create no release row; full billing transition, concurrency, restart and SLO7 protocol coverage remains incomplete.
- `StripeClientTest` passed 6/6 after an unknown-status test first failed against current behavior. `StripeClient` now rejects PaymentIntent statuses outside the contract enum in addition to requiring a `pi_` identifier. Amount consistency validation, full provider fault matrix and redaction checks remain outstanding.
- `DepositsContractIT` now passes 7/7. Its barrier-synchronized hold-preparation race on real PostgreSQL yields one `DEPOSIT_HOLD` row and exactly one lease claimant; all returned outcomes were `NEW` or `BUSY`.
- `StripeClient.create` now validates the provider's returned amount against the requested frozen ledger amount. A RED-first mismatch test was followed by `StripeClientTest` 7/7 and `DepositsContractIT` 7/7; amount consistency on confirm/retrieve remains part of the unfinished provider response matrix.
- Final global run on 2026-12-17: `make verify` passed lint and all 930 unit tests. Failsafe completed 1055 tests, then reported one existing `SyntheticDataLoaderIT` inventory assertion and 393 AcceptanceIT context errors because Hibernate could not determine the PostgreSQL dialect from JDBC metadata. Focused `DepositsContractIT` passed 7/7; frontend/simulator/scripts/docs stages were not reached in this run. Prior standalone frontend build remains 251/252 on the unrelated Areas expectation.
- WW-30 dependency review: inspected code/test changes in `12ddb51`, `02856c8`, and review-evidence commit `6de993f`. The composed booking signatures/behavior remain compatible with WW-87. In this `make verify`, `BookingConcurrencyIT` passed 3/3, `BookingRelocationReassignmentIT` 4/4, and `CreateBookingIT` 12/12; the remaining failure is the existing synthetic seed assertion and Cucumber context startup.


## Retoma focada — 2026-12-17

- **Checkpoint/base:** retomado após o pedido de pausa; os 16 commits locais anteriores e os commits já existentes no branch foram preservados. Esta retoma acrescentou o commit local `18c3b8f`; o transcript preexistente `codex-session-WW-87-88.md` permanece intocado.
- **Código/testes:** corrigida a corrida em que dois starts com hold confirmado podiam fazer o segundo responder `BOOKING_CANCELLED`; a ativação agora devolve a viagem já ativa. Adicionados recovery após resposta perdida do create, casos provider 429/bulkhead, fake stateful de Fleet e 3 testes de concorrência de efeitos de frota.
- **Suites focadas naquele checkpoint:** unidade 14/14; Failsafe PostgreSQL 36/36. O bulkhead limita chamadas concorrentes à configuração; rate-limit provider 429 mantém hold pendente. A rota 429 por sujeito foi concluída posteriormente conforme `decisions.md`.
- **Decisões que bloqueiam implementação (com recomendação):** WW-87 Q-21: PO fixa quota/janela e responsável de deployment decide local vs distribuído; recomendação: quota por sujeito e limiter distribuído em deployment multi-instância. WW-88 XD-05: rejeitar capacidade excecional e manter limite físico duro. XD-22: encurtar só `quota_end` até `actual_end`, mantendo `blocked_until`. XD-19: excluir viagens `RECOVERED` de uso departamental. Q88-1: aviso final deve mostrar fim da grace em timezone do utilizador. Q88-3: aceitar devolução `OVERDUE` e libertar depósito conforme BR12. Q88-4: depois do recovery, veículo passa a `MAINTENANCE` na localização do operador. Q88-5: ticket ou código de bloqueio mais recente bloqueia; códigos desconhecidos também, com confirmação explícita da regra de frescura. Q88-7: uma operação Fleet atómica sob o lock do veículo. Q88-8: atualizar a Tabela 4.4 para autorizar as dependências API existentes. Q88-11: PO define se extensão grátis depende de proximidade ao fim; manter o cálculo `returnBy` proposto enquanto não houver nova regra. Q88-12: confirmar que veículo em trânsito não ocupa hub de destino. T043: decidir a janela; recomendação `[from,to)` sobre `actual_end` para relatórios de viagens concluídas.
- **Não são bloqueios de implementação:** Stripe test mode, criação/importação Xray, aprovação independente de QA, revisão humana e aceitação externa; ficam pendentes e não são declaradas realizadas.
- **Validação global:** `make verify` não foi repetido. Continua válida a evidência registada da falha preexistente no seed sintético e dos erros de arranque Cucumber por metadata JDBC; `make frontend-build` permanece com a falha não relacionada conhecida.


### Recovery confirmation follow-up — 2026-12-17

`DepositsContractIT.lostConfirmResponseRetrievesAndRetriesTheSamePaymentIntent` passed. A lost HTTP 500 response during confirm leaves the persisted hold pending; retry retrieves the recorded PaymentIntent, reuses the confirm idempotency key and settles one hold. Final grouped Failsafe report after this addition: 37/37. Full SLO7 crash/restart harness remains implementation work.


### SLO7 and reconciler concurrency follow-up — 2026-12-17

Added a deterministic 50-booking provider-failure soak: create and confirm each fail once with HTTP 500, then retry with the same keys. The observed stub log contains 100 failures and 100 retries; all 50 ledger holds are unique and `SUCCEEDED`. Added a two-worker reconciler race; only one provider cancellation is executed. `DepositsContractIT` passed 16/16 and final grouped Failsafe passed 39/39. This is partial SLO7 evidence: full F1–F8 distribution, parallel-request/control cases and actual context restart remain technical work.

### Final implementation continuation — 2026-12-17

- Applied the PO's current Q-21 decision: a configurable rolling-window quota of 10 start requests per subject per 60 seconds is shared across both start routes in the single-instance MVP. `TripStartRateLimiterTest` covers expiry, subject separation and 100 concurrent calls (10 admitted); `EndTripConcurrencyIT.startRoutesSharePerSubjectRequestQuota` covers cross-route HTTP 429 and `Retry-After`. The independent three-payment-refusal cap remains unchanged.
- `make test` passed 938/938; `make lint` and `make docs-build` passed. Grouped focused PostgreSQL Failsafe passed 38/38 across booking/no-show, start/end concurrency, capacity, payment recovery and tenant-RLS suites.
- Added early-return XD-22 quota release in the end transaction: only `quota_end` is shortened to `actual_end`; `blocked_until` is unchanged. End-trip integration verifies both persisted values.
- PO-24-2 resolves T043: report intervals are `[from,to)`, duration is clipped and a trip is counted in the period containing its `actual_end`. Boundary unit coverage includes an end exactly at the boundary and fractional seconds.
- The full SLO7 matrix is still partial: current evidence is 50 recovery cycles, 100 observed HTTP 500 failures plus 100 retries, stable keys, one succeeded ledger hold per booking, lost create/confirm recovery and a two-worker reconciler race. Full F1–F8 distribution, negative controls and process restart are still technical work. The known global integration/Cucumber and unrelated frontend failures were not repeated.
- External Stripe test-mode execution, QA oracle approval, Xray keys/import, independent review, human review and PO/QA acceptance remain pending and are not represented as implementation approvals.

## Final technical closure — 2026-12-18

Supersedes the status of "Review corrections" below; applies to WW-87 and WW-88. Written by Claude Code (Claude Opus 5.5) at the assignee's request; not an independent review.

**Third merge (`8eed46b`, WW-29, WW-32, WW-241, WW-83).**

- Our migrations move up by one, because WW-29's `V23__booking_quota_by_end` reached `main` first. They are now V24 `trip_and_ledger`, V25 `one_active_trip_per_subject` and V26 `trip_vehicle_swap_marker`. The SQL is unchanged. A local build or database that already has the old V23 to V25 needs `mvn clean` and a fresh database.
- WW-32 moves bookings on a background thread when the reason is `BLOCKED`. A return with a blocking ticket publishes that reason, so `EndTripConcurrencyIT` now waits for the move. It waits at most 10 s, as WW-32's own test does, and the expected result did not change (`96d6277`).
- The WW-29 test double `InMemoryBookings` now implements this branch's `BookingStore` methods.
- Full local `make verify` at `8eed46b`: 1375 unit tests passed. Integration and Cucumber passed 1735 of 1736; the one failure was the test above, fixed in `96d6277`. After the fix, `EndTripConcurrencyIT` passed 13 of 13, `FaultReportBookingMoveIT` 4 of 4 and `TripLifecycleIT` 6 of 6.

**Base.** `origin/main` merged twice: at `f791d12` (WW-91, WW-13, WW-24, WW-33, WW-240, WW-128) and at `39f738e`, once WW-30 booking reached `main`. Decisions taken while merging:

- `HubVehicles.lockByIds(hub, type, additionalIds)` stays abstract. The `main` version had a default that ignored the additional ids, which would drop the lock on a swapped vehicle at trip start.
- One `HubVehicles` implementation: `ScopedHubVehicles`, which reads the relocation marker. WW-30 had already removed the other one in `main`.
- Bookings take the `main` subject resolution (`Identity.subject`, for a JWT and for an OIDC session). It fixes the same browser-session defect this branch had fixed; `TripStartIT.aBrowserSessionBooksListsAndStarts` still passes.

**Behaviour added or corrected**

- Q88-9 (PO decision PR #126, 2026-12-17): an in-app overtime reminder every 15 minutes, without push or e-mail. See WW-88 T052.
- `leaveHubForTrip` refuses a reservation that was deactivated during STARTING by returning a value instead of throwing (found by the T020 table).
- SonarCloud reliability on new code: seven findings, all fixed in the code (dead `null` checks after `TransactionTemplate.execute`, callbacks returning `null`, a loop that ran once). No exclusion or suppression.

**Tests added.** Each one was checked against a deliberate fault in a copy, and that fault made it fail. Redaction of provider text in the ledger, logs and meter tags; six reconciler workers; the start-effects table (20 rows); the `parkAtReturn` table (15 rows); a vehicle deactivated during an open attempt; a return racing `markOverdue` and a blocking ticket; overdue hooks per tenant; history paging; the WW-31 status read; the pending-age gauge; Q88-9 at every level.

**Evidence**

| Check | Result |
|---|---|
| `make verify` at `207808b` (lint, unit, integration and Cucumber, frontend, simulator, scripts, monitoring, docs) | passed: 977 unit, 1276 integration and Cucumber, 291 frontend |
| CI at `207808b`, PR event | backend 977 + 1276 passed; E2E 149 of 149 on the real stack, including the overtime reminder; Sonar quality gate failed on one finding (`EndTripService`: dead `null` check), fixed in the next commit |
| Earlier full run at `0e5012d` (before WW-30) | 1 of 1239 failed: `SyntheticDataLoaderIT.loadsFourHubsAndPlacesEveryClientVehicleActiveWithinBr11AndBr23`. It passed alone, in the full local run at `207808b` and in CI at `207808b`; a diagnostic run in between was inconclusive (the diagnostic query itself failed). Cause not found. It was not seen in the last 40 failed CI runs. Recorded for the owner of the seed (WW-91 and WW-105); the test was not changed |

**Pending outside the implementation**

- Human review (the PR stays a Draft).
- QA: split WW-94 and WW-95 in Xray, replace the umbrella tags and import the results (T056, T059, T066). Independent approval of the oracles, including O-4.
- One recorded run against Stripe test mode by a person with a test key (T053).
- Coordination: T002 (WW-87 and WW-88); T054, docs by their owners; T062, a human usability and axe pass.
- Francisco (fleet owner) decides whether `contracts/fleet-vehicle-effects.md` or the implementation sets the outcome names (T020).
- Independent AI review (T058, T065); PO and QA acceptance (T059, T067).

## Review corrections — 2026-12-17

Supersedes every earlier status in this file. Applies to WW-87 and WW-88.

**Base.** `origin/main` is merged (`13a99f6`). Code that earlier sibling merges (`9231b95`, `cd1155c`) had dropped is restored.

**Behaviour corrected**

- The trip records the vehicle that really starts and returns, also after a swap or a reassignment.
- A start ends only its own attempt. Before this, an answer 500 let a second request resume an attempt that was being closed, which could hold two deposits for a moment.
- A lost provider answer is resolved by looking the PaymentIntent up first. An explicit 5xx opens a new attempt, because Stripe replays it for 24 h.
- Only refused payments count towards the limit of three.
- Bookings used the bearer token to find the caller, so `/api/v1/bookings` failed for every browser session. Found by the unmocked browser test; regression: `TripStartIT.aBrowserSessionBooksListsAndStarts`.
- The web app keeps one `Idempotency-Key` until the outcome of an immediate use is known.
- Configuration names now match the contract (`work-wheels.billing.*`).

**Why the global suite was red.** Cached test contexts kept their connection pools open until PostgreSQL had no free slots; that also caused the Cucumber "JDBC metadata" error. The pools of the tests now close when idle. The hidden failures behind it were a lost step and outdated expectations after composition; they are corrected.

**Evidence**

| Check | Result |
|---|---|
| Backend unit tests | 968 passed |
| Backend integration and Cucumber (`make verify`) | 1178 of 1179 passed. The failure was `SyntheticDataLoaderIT.vehiclesAddedLaterBelowTheMarginDoNotStopTheLoad`: the test did not count vehicles that other classes leave in the shared database. The test was corrected and passes together with those classes (107 of 107). The whole suite was not repeated after that test-only change. |
| Frontend | 265 passed; type check and build pass |
| Lint, simulator, scripts, monitoring, documentation | pass |
| Browser tests, isolated stack | Full run: 140 of 146. The six failures were the bookings error above and five specs that no longer matched the composed pages. After the corrections those files, with the trip and booking specs, pass: 50 of 50. The full run was not repeated. |
| SLO7 | Three seeds, 146 delivered faults each, 0 duplicates; controls NC-1 and NC-2 detected |

Mutation check of the race tests (by hand, in a copy): removing the booking lock of the clock, the grace check or the cancelled/released guards makes `TripDeadlineRaceIT` fail. Removing the "hold recorded" check survived the integration tests and is now killed by `TripStartServiceTest`.

**Pending outside the implementation**

- QA: split WW-94 and WW-95 and import results. Scenarios use the umbrella keys until then.
- QA: approve the oracles, including O-4. After a lost confirm or cancel the product looks the intent up instead of sending the same key again, so "retry with the same key" holds literally only for create.
- One recorded run against Stripe test mode (T053), by a person with a test key.
- Human review, and PO and QA acceptance.
