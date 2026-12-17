> Status: Draft / Pending independent approval. Approver: none. For a fresh implementation session. Format follows `qa/handoff-contract.md` in spirit; facts only, nothing executed.

# Handoff: WW-88 — End a trip at a hub

> **Current implementation status (2026-12-17):** the continuation at the end of this file supersedes earlier checkpoint snapshots. Their pending decision lists and test counts are historical. The current working branch is `WW-87-88-implementation`.

## Where

- Worktree `worktrees/WW-88-end-use`, branch `WW-88-end-use`, base `origin/main` 20e7711. Feature folder `specs/WW-88-end-use/`, selected with `SPECIFY_FEATURE_DIRECTORY=specs/WW-88-end-use` (never commit a feature pointer).
- The folder was created by hand with `mkdir`: the Spec Kit script was not run because it can create or switch git branches.
- Implementation must start from a composed local branch (WW-105 + WW-33 + WW-24 + WW-30 + WW-87), never pushed over shared branches. Spec Kit folder created by hand; no migration is added by this story.

## Dependency heads (checked 2026-12-13, `git fetch origin`)

| Item | Ref |
| --- | --- |
| WW-105 hubs and `HubCapacity` | branch `WW-105-hubs`, PR #109, head 88539de |
| WW-33 relocation (composed base) | `WW-33-relocate-vehicles` a797945 |
| WW-24 department usage (`CompletedTripSource` port) | `WW-24-department-usage` 00954d9 |
| Decisions D-xx, P-x, ADR 0019/0020 | PR #80, `WW-107-open-product-decisions-for-i-4`, a1670bd (not merged) |
| Register XD-xx | PR #102, `WW-153-consolidated-review-decisions`, c1d6ae5 (pending PO) |
| WW-30 spec: booking table (`data-model.md`), A1..A8 (`contracts/required-api-additions.md`), `reassignBooking` (`contracts/booking-reassignment.md`) | branch `WW-30-booking`, `specs/WW-30-booking/` |
| WW-87 spec: `trip-lifecycle.md` (`TripReads`, `TripLifecycle`, `GET /trips/{id}`), `billing-ledger-and-deposits.md` (`requestRelease`, `Settlement`, `TripEndFacts`), `data-model.md` (trip table, `trip_and_ledger`) | branch `WW-87-start-use`, `specs/WW-87-start-use/` |
| WW-31 (reads trip status of a booking) | branch `WW-31-modify-cancel`, `specs/WW-31-modify-cancel/` |
| WW-29 (availability; no direct contract with this story) | branch `WW-29-availability-search`, `specs/WW-29-availability-search/` |

None of the code dependencies is on `main`.

## Document map

`spec.md` what and why; `plan.md` how and lock order; `research.md` alternatives; `data-model.md`; `contracts/fleet-park-at-return.md`, `rest-trip-end.md`, `ww118-handoff.md`, `completed-trip-facts.md`; `quickstart.md`; `test-strategy.md`; `traceability.md`; `review-questions.md`; `checklists/requirements.md`; `tasks.md`; `test-design/` (independent design: feature file, oracle matrix, concurrency and isolation, PICT; its README lists the changes after the cross-story review).

## Approvals needed before coding

1. Checkpoint 1 (QA Manual §2.3): the Product Owner approves `spec.md` and `plan.md`; QA approves the test oracles. The AI author, the story assignee approving their own proposals, and the co-preparing developer do not count as approval. Who the independent PO is: pending.
2. Test oracles for this critical story: designed independently, approval by QA pending (§2.3); WW-95 split by QA first.
3. Developer yes: Francisco (`parkAtReturn`, fleet, XD-17 text, Table 4.4), Nuno (hand-off, Q88-4, Q88-5), the WW-87 developer (trip table, route, billing call), WW-30 developer (booking columns, reassignment).
4. PO: XD-05 (pending, nothing built), XD-22, XD-19, XD-15b/c, Q88-1, Q88-3, Q88-11, PR #80 Q2.
5. Requests outside this spec (nobody here edits them): XD-17 register text (booking first, ledger last); WW-105 `vehicle-current-hub.md:41-42` (state change moves into `parkAtReturn`); `SecurityConfiguration` role entry for `POST /trips/{id}/end`; Table 4.4 (booking → maintenance/telemetry); Nuno: `OverdueCandidate` shape (five fields, with `organizationId`), `onTripEnded` extension, Q88-4.

## Implementation order position

Build order WW-30 (first PR) → WW-29, WW-31, WW-87 → **WW-88** → WW-118 (it needs the hooks). Slices in `plan.md`; `tasks.md` follows them.

## Known risks

Dependencies unmerged and renumbering of migrations (XD-20); hand-off with WW-118 undefined; `parkAtReturn` unagreed; a WW-118 defect inside `onTripEnded` would block returns; stale alternatives; locks measured only in tests, no real load figures.

## AI assistance and sign-off

This package was written by an AI agent (tool and model: to be filled in by the human who ran it; not guessed here), and its test design by a second, independent agent session. Independent review of the package: pending. Sign-off: pending, never filled in by the author or an agent. `specs/README.md` is not edited here: a row for this folder is added when the package is merged.

## Limits of the agent that wrote this

No code, no tests, no Jira or Google Doc access beyond the collected copies; code facts read from branch heads, not run; Stripe behaviour not checked (billing's plan must); Figure 3.4 not available as text; D-12 and D-15 content not read; the sibling specs were being corrected in parallel: names here follow the agreed rulings, check them against the sibling files at review.

## Checks to run later

`make test`, `make integration`, `make frontend-build`, `make verify`; `make docs-build` for the docs (strict build run once on a preparation worktree: exit 0; the CI job MkDocs strict runs on the PR).

## Not done in this phase

No implementation, no `/speckit-implement`, no tests written or run, no Xray Tests created or imported, no oracle approval, no change to Jira, ADRs, the Product Specification or other branches.

## Implementation-session handoff — 2026-12-16

- **Authorization/provenance:** Afonso Amorim authorized implementation of WW-87 and WW-88 as PO/responsible owner. Product decisions are recorded in `decisions.md`, sourced to PR #126 comments 7697322971 and 7698129091 and PR #80 comments 7697318206/7698128496. This is not independent QA approval, human review, Xray execution, or acceptance.
- **Shared schema/code checkpoint:** WW-87's V23 `trip_and_ledger` migration includes WW-88 completion fields and constraints. The current domain aggregate has start/end/extension state only; no WW-88 return API, atomic fleet placement, capacity handling, settlement release, or completed-trip read is implemented.
- **Verification:** WW-87 handoff records the selected V1–V23 Testcontainers migration pass and focused domain tests. No WW-88 acceptance scenario is implemented or claimed passed. Full `make verify` and `make e2e` are pending.
- **Spec Kit:** `/speckit-implement` and `specify` were not available in this environment; the prepared spec package was preserved and not regenerated.
- **Xray mapping:** see `xray-mapping.md`; mapping is prepared from WW-95 with placeholders because no Test keys were provided/created. No Xray execution is claimed.
- **Remaining:** all WW-88 service/API, atomic return/capacity, alternatives and one-time extension, release hand-off, overdue/recovery hooks, completed-trip contract, frontend/accessibility, designed verification and review evidence. WW-88 is not ready for independent review.

## Resume checkpoint — 2026-12-16

- **Current tree:** shared `../work-wheels-WW-87-88` worktree, branch `WW-87-88-implementation`, starting from `d7e3b2f`; working changes are uncommitted. No other worktree was changed.
- **Implemented:** return lifecycle and HubCapacity call, full-hub extension and post-commit alternatives, blocking decision, end REST flow, completed and overdue read ports, reporting adapter, UI return/warnings/confirmation, billing release hand-off. The end transaction now acquires booking→trip→vehicle before maintenance/telemetry reads and fleet return.
- **Evidence:** `EndTripServiceTest` passed its completion/release/lock-order case; `ReturnTimingTest` plus 800 jqwik calls passed; `NearestHubsTest` plus 250 jqwik calls passed; `BlockedDecisionTest` and `ReleaseSettlementTest` passed. `ApplicationContextIT` passed on V1–V24 migrations (see WW-87 handoff/report).
- **Outstanding:** no Cucumber acceptance feature has been executed; no two-tenant/RLS, last-capacity-place race, return-vs-capacity-change, provider slow/failure/restart, return idempotency race, PIT, or Playwright/axe run yet. Full check suite and local commits remain pending. QA/Xray/review acceptance stays external; XD-22 remains unresolved and no quota shrink was added.

## Latest continuation and validation — 2026-12-16

- Commit `b0b6771` checkpoints the accumulated WW-87/WW-88 implementation and was pushed to `origin/WW-87-88-implementation` after explicit user instruction. Subsequent filter, test and evidence updates are local and unpushed.
- `make test` passed 927 tests; `make lint` passed. `EndTripServiceTest`, atomic return tests 3/3, billing contract 4/4, trip RLS 1/1, department-usage ITs 13/13, Flyway upgrades 16/16, and PIT (209/209 mutants killed) passed. All three trip E2E cases passed within the 141-test isolated run (overall 131/141).
- `make verify` passed lint and unit tests, then Failsafe ended at Cucumber because PostgreSQL exhausted connections, producing errors for 393 scenarios; other integration tests passed. `make frontend-build` was 251/252 on the unrelated `Areas.test.ts` relocation expectation. Simulator, scripts, monitoring and strict docs targets passed independently. Earlier `make integration` also encountered the documented Prometheus flake.
- Remaining advanced return-capacity/provider-restart scenarios, Stripe test-mode execution, QA-created Xray keys/import, independent review, QA approval and PO/QA acceptance remain pending as recorded in [tasks.md](tasks.md). This is ready for independent code review with external validation limits visible; it is not represented as accepted.

## Return concurrency evidence — 2026-12-16

- `VehicleReturnConcurrencyIT` now passes 2 real-PostgreSQL integration tests with 50 races each: two vehicles contest the last hub place; a return races a reduction in physical capacity. Assertions check the permitted serial outcomes and `occupancy <= physical capacity`.
- The run used `./mvnw -q -Dtest=none -DfailIfNoTests=false -Dit.test=VehicleReturnConcurrencyIT failsafe:integration-test failsafe:verify` from `app/backend`.
- This closes task T013 only. Return idempotency/refusal contracts, provider failure/restart coverage, and external QA/Xray/review gates remain open.
- `EndTripServiceTest` also verifies that a completed return retried at its original hub is idempotent and a retry at another hub is rejected with `TRIP_COMPLETED_AT_OTHER_HUB`, without calling Fleet or Settlement. The existing full-hub retry test confirms no second extension. Concurrent end-request races are still untested.
- `DepositsContractIT` now drives release retry through the real `Reconciler` after an HTTP 500 and verifies the stable provider idempotency key and final ledger settlement (4/4 integration tests pass). Slow/refused provider cases and process restart remain uncovered.
- `EndTripConcurrencyIT` passed its real-PostgreSQL barrier race: two simultaneous end requests left the trip `COMPLETED`, emitted exactly one `TRIP_ENDED` vehicle lifecycle change, and parked the vehicle once. The result equality checks use stable persisted facts because PostgreSQL stores timestamps at microsecond precision.
- The latest focused `EndTripConcurrencyIT` run passed 3/3. In addition to the barrier race, it verifies under PostgreSQL tenant scoping that another organization cannot end the owner's trip (`TRIP_NOT_FOUND`) and that the owner cannot return it to a hub owned by another organization (`HUB_NOT_FOUND`); both refusals leave fleet state unchanged. These are service-level contracts, not HTTP route tests.
- Updated `EndTripConcurrencyIT` passes 5/5 with the two tenant refusals also exercised over MockMvc. The owner route had been returning `TRIP_NOT_FOUND` because initial trip/hub reads occurred outside a tenant transaction; they now use read-only transaction templates. HTTP responses are 404 and fleet state remains `IN_USE` for both refused requests.
- The updated `EndTripConcurrencyIT` passes 6/6 after adding the successful end route contract: HTTP returns completed trip facts with `actualEnd`/`endHubId` and the vehicle is `AVAILABLE`. Completed-read time-window and reporting boundary tests remain pending.
- Final global run on 2026-12-17: `make verify` passed lint and all 930 unit tests. Failsafe completed 1055 tests, then reported one existing `SyntheticDataLoaderIT` inventory assertion and 393 AcceptanceIT context errors (`Unable to determine Dialect without JDBC metadata`). `EndTripConcurrencyIT` passed 6/6 and `VehicleReturnConcurrencyIT` passed in the full run. Later verify stages were not reached; the prior standalone frontend run remains 251/252 on the unrelated Areas expectation.
- WW-30 dependency review: inspected code/test changes in `12ddb51`, `02856c8`, and review-evidence commit `6de993f`; no incompatible booking-store, reassignment, or lifecycle-event signature was found for the WW-88 return path. Full-run focused dependencies passed: `BookingConcurrencyIT` 3/3, `BookingRelocationReassignmentIT` 4/4, `CreateBookingIT` 12/12. The only test failures were the synthetic seed expectation and AcceptanceIT context startup.
- T040 follow-up: `DepositsContractIT.tripEndSettlementQueuesOneDatabaseIntentWithoutCallingStripe` verifies the real settlement API writes an idempotent pending release intent in the caller's tenant transaction and makes no provider request; focused class passed 7/7. This closes only the DB-only/once/no-provider contract, not external provider restart/slow/refusal coverage.
- T043 follow-up: focused `EndTripConcurrencyIT` passed 7/7 after adding an all-organizations-scope query contract: the completed trip appears only for its requested organization id. The time-window boundary remains blocked by a recorded contradiction in `spec.md` (`actual_end = to` excluded by planned tests, yet the predicate omits that upper bound). PO resolves period semantics with WW-24; independent of this, the org-filter contract is complete.
- T062 exploratory follow-up: added and executed `test-design/exploratory-charter.md` via MockMvc/Testcontainers. Client Manager and Platform Admin were denied (403); Employee missing/empty/malformed UUID payloads returned 422 and left fleet unchanged. `EndTripConcurrencyIT` now passes 9/9, including 404 for an unknown hub and 409 `HUB_FULL` without completing the trip. T036 is complete; this does not substitute for independent visual/screen-reader usability review.
- T061 is complete: `BookingArchitectureTest` passed 5/5 with the guard against direct booking dependency on `HubCapacity`; `EndTripServiceTest` passed 3/3 with exact full/completed counters; the maintenance return integration test verifies completion/maintenance counters; `SettlementServiceTest` passed 1/1 for the no-hold anomaly counter.
- T037 is complete: `EndTripConcurrencyIT` passes 11/11. Its maintenance-return integration verifies after-commit event-driven reassignment of a future booking; a second booking created after the event is reassigned by `ReassignmentSweep.runOnce()`, covering lost-event recovery.
- Latest global `make verify` ran lint and all 928 unit tests successfully, then failed in Failsafe: 1046 tests, 2 failures and 393 Cucumber context errors. One failure was this work's return/capacity test not allowing `ACCEPTED_WITH_MARGIN_WARNING`; that oracle was corrected and the focused `VehicleReturnConcurrencyIT` now passes 2/2. The remaining failure is `SyntheticDataLoaderIT`'s existing inventory assertion; Cucumber's Spring context exhausted PostgreSQL connection slots. No final global green run is claimed.

## Current continuation — 2026-12-17

- No WW-88 production code changed in this continuation. `EndTripConcurrencyIT` is shared with the WW-87 read contract; after adding that case, the full class passed 12/12 against Testcontainers PostgreSQL, including all previous end-trip scenarios.
- The prior global `make verify` result remains red for the unrelated synthetic inventory assertion and Cucumber JDBC metadata startup errors; it was not repeated, per the user's instruction. Working-tree changes are local and no push or merge was performed.
- Remaining story scope and external review/Xray/acceptance gates remain as listed in `tasks.md`; this focused class result does not imply story acceptance.
- Closed T035's last test gap: `TripRlsIT` now verifies the datasource's application role is neither superuser nor `BYPASSRLS`; focused Failsafe passed 1/1.

## Final focused continuation — 2026-12-17

- Resumed from the local checkpoint with branch `WW-87-88-implementation` 20 commits ahead of origin. The original 16 local commits and four subsequent continuation commits remain intact; no remote update was made during the resume.
- Grouped unit suites passed: `TripStartServiceTest` 2/2, `StripeClientTest` 8/8, `SettlementServiceTest` 1/1 and `EndTripServiceTest` 3/3. Grouped PostgreSQL integration suites passed: `StartConcurrencyIT` 1/1, `BookingClockIT` 4/4, `DepositsContractIT` 11/11, `EndTripConcurrencyIT` 12/12 and `VehicleReturnConcurrencyIT` 2/2 (30 integration tests total).
- `make verify` was intentionally not repeated: its 2026-12-17 result remains one existing `SyntheticDataLoaderIT` inventory assertion and 393 Cucumber JDBC-dialect context errors. Stripe test-mode execution, QA approval of independent critical test oracles, Xray creation/import, human review and PO/QA acceptance remain external gates and do not prevent review preparation.
- WW-88 T043 reporting boundary remains paused on the contradiction recorded in `spec.md`; XD-22 quota shrink remains conditional on its owner decision. No merge or PR was created.


## Retoma focada — 2026-12-17

> Snapshot histórico; decisões e evidência atualizadas no continuation final abaixo e em `decisions.md` / `tasks.md`.

- O branch mantém o checkpoint anterior e os commits locais. A continuação adicionou `18c3b8f`, sem merge nem PR. O ficheiro de sessão preexistente não foi alterado.
- Suites agrupadas: unidade 14/14 e Failsafe 36/36; `DepositsContractIT` passou 13/13. Cobertura adicional inclui provider 429/bulkhead, recovery de create perdido e corridas de início/no-show/frota. Nenhuma alteração de produção WW-88 foi necessária neste bloco.
- Decisões que bloqueiam escopo WW-88: XD-05 (recomendação: rejeitar exceção ao limite físico); XD-22 (encurtar só `quota_end`); XD-19 (excluir `RECOVERED` do uso departamental); Q88-1 (fim da grace no aviso final, com timezone do utilizador); Q88-3 (aceitar retorno `OVERDUE` e libertar depósito conforme BR12); Q88-4 (veículo recuperado vai para `MAINTENANCE` na localização do operador); Q88-5 (ticket/código bloqueante mais recente, incluindo código desconhecido, com política de frescura explícita); Q88-7 (API Fleet única e atómica sob lock); Q88-8 (corrigir Tabela 4.4 para refletir ports API); Q88-11 (PO decide limite para extensão grátis); Q88-12 (confirmar ocupação durante relocation); T043 (recomendação de intervalo `[from,to)` por `actual_end`).
- Testes de falha/restart de billing e crash points permanecem trabalho técnico; aprovação QA não os bloqueia. Stripe test mode, Xray, QA independente, review humana e aceitação permanecem atividades externas.


### Billing recovery follow-up — 2026-12-17

`DepositsContractIT` now also covers lost confirm response recovery. The focused class passed 14/14 and the grouped Failsafe suite passed 37/37. No WW-88 production behavior changed.


### Concurrent reconciliation and payment soak — 2026-12-17

The shared billing suite now proves two concurrent reconciler workers settle one release with one provider cancellation. A 50-booking soak observed 100 HTTP 500 faults and 100 retries, with one successful hold per trip. `DepositsContractIT` passed 16/16; final grouped Failsafe passed 39/39. Full process-restart recovery remains technical follow-up.

### Final implementation continuation — 2026-12-17

- Applied the current PO decisions XD-22 and PO-24-2. T060 now shortens only the counted `quota_end` on an early completed return and preserves `blocked_until`; T043 clips usage duration per `[from,to)` period and counts each completed trip in the period containing `actual_end`.
- Evidence: `HistoricalDepartmentUsageTest` passed 4/4; `TripStartRateLimiterTest` passed 2/2; grouped focused PostgreSQL Failsafe passed 38/38, including `EndTripConcurrencyIT` 13/13 and `DepositsContractIT` 16/16; `make test` passed 938/938; `make lint` and `make docs-build` passed.
- The grouped run closed end-return quota persistence and exercised simultaneous starts/ends, return capacity, no-show deadline races, payment recovery and RLS. The global `make verify` was not repeated because the recorded synthetic seed and Cucumber JDBC-dialect failures remain; the prior frontend build has its documented unrelated Areas failure.
- Stripe test mode, independent QA oracle approval, Xray creation/import, independent review, human review and PO/QA acceptance remain external gates. This handoff does not claim them complete.

## Review corrections — 2026-12-17

The shared corrections, evidence and pending items of WW-87 and WW-88 are in [WW-87's handoff](../WW-87-start-use/handoff.md), section "Review corrections". It supersedes the earlier status in this file.

Specific to WW-88: warnings and reporting use the booked duration, the first warning shows the planned end, the return follows the vehicle of the trip, and completed trips now feed the historical section of the department usage (its scenario and browser test were updated to say so; the current section still has no source).
