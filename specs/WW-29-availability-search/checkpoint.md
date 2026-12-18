> Log of the implementation session of 2026-12-15 and 16, kept as it was written. It is not the current state: the paths in `/tmp` no longer exist and the numbers were replaced. See [handoff.md](handoff.md).

# WW-29 session checkpoint — 2026-12-15

Goal: complete WW-29 locally for human review; no push, merge of PR, deployment or Jira mutation.

## State
- Worktree `/home/amorim/uni/3ano/TQS/projeto/work-wheels-WW-29`, branch `WW-29-availability-search`; no other process was using it at initial check.
- `git fetch origin` completed. Initial head `6b2f264f6eed7d37234e0e783d15381f682ba1a7`, clean.
- Local WW-30 dependency `14ca32b6986d1dd5384eeb7d38910f9a7179ff0a` merged into WW-29; WW-30 worktree untouched.
- PR #122 comment from Afonso (2026-12-14) approves RQ-01/02/03/04/05/12/19/20/22/23 and confirms no per-department vehicle eligibility in MVP.
- `make test` on exact WW-29 branch fails at compile because WW-30 depends on unmerged WW-22/23/24/105/117 and maintenance contracts. A separate dependency composition is needed. No test execution can be claimed from this failure.
- Spec/plan and QA oracles have no recorded independent approval; preserve as formal handoff pending item. No Xray execution or keys invented.

## Next
1. Implement search endpoint using WW-30 `Availability.assign`, `AvailabilityService.toVehicleFacts` and `computeAlternativesSafe`; share booking parsing and quota rules.
2. Add meaningful red/green tests, frontend page, documentation corrections, WW-44 split preparation.
3. Build isolated dependency composition from this branch and relevant remote branches; run required checks. Keep exact branch and composition results distinct.
4. Independent AI review, fix findings, audit, commit all changes.

## Progress update 2026-12-15 21:59 UTC
- Added provisional `SearchAvailability` service and `GET /api/v1/availability` controller. It reuses WW-30's `Availability.assign`, `BookingRequestPolicy`, `QuotaPolicy`, candidate read and alternatives. Added employee route gate, frontend page, battery display unit tests and backend unit/integration tests.
- Isolated composition: new `/tmp/ww29-composition` at `566e6c1` merges local WW-29 with `be93ec4` dependency tree. This temp worktree does not alter WW-30. Baseline `make test`: 846 tests passed. WW-29 `SearchAvailabilityTest`: first case passed, second case passed; added a third red test for aggregation of duration and hub errors, pending execution. `AvailabilitySearchIT` initially failed test setup because hub latitude was null; fixed fixture and rerun in progress. Do not claim IT passed yet.
- Exact WW-29 branch still cannot compile without unmerged dependencies. `make frontend-build`: 4 test files, 19 tests passed, TypeScript and Vite build passed after page and tests.
- Corrected principal spec/REST contract and two designed Gherkin scenarios for no per-department vehicle eligibility. Added WW-44 split preparation and autonomous-decision register. Other draft references still need reconciliation.
- Remaining: complete backend/HTTP/E2E test coverage and negative controls; docs corrections; format/lint/verify/E2E; SLO evidence; independent review; final handoff; commits. No completion claimed.

## Progress update 2026-12-15 22:05 UTC
- Independent AI review found privacy, duplicate telemetry, UX and coverage gaps. Findings and dispositions in `independent-ai-review.md`.
- Removed vehicle UUID from API response; added observedAt to shared BatteryFacts so search uses the same telemetry batch as WW-30's availability evaluation. Added field errors to `ApiError`, per-input messages, booking prefill, and repeat-search alternative buttons. Frontend tests/build: 20 tests passed.
- Backend isolated composition: `SearchAvailabilityTest` 4 tests passed after one meaningful RED/GREEN cycle for duration error aggregation; integration previously passed 3 tests after correcting expected effective quota; new vehicle and two-tenant cases pending execution.
- Still no exact-branch backend success due unmerged dependencies; no full verify, E2E, SLO2 or Xray run yet. Formal approvals remain external.

## Progress update 2026-12-15 22:06 UTC
- Local commits `afb8486` (feature/docs) and `46b1413` (format); worktree clean at that point.
- Added Playwright search/battery/booking handover/axe scenario after those commits; pending execution and commit.
- Independent review details in `independent-ai-review.md`. Privacy and duplicate telemetry fixed; AC coverage and SLO evidence still outstanding.

## Progress update 2026-12-15 22:08 UTC
- Isolated WW-29 search tests: `./mvnw -q -Dtest=SearchAvailabilityTest -Dit.test=AvailabilitySearchIT verify` exited 0 with 4 unit cases and 5 integration cases (new listed vehicle and other-organization hub included). This is **composition-only** evidence.
- Commits on WW-29 branch: `afb8486` feature/docs, `46b1413` formatter, `9794758` Playwright test/checkpoint. WW-30 source branch/worktree untouched.
- New isolated final composition `/tmp/ww29-verify`, HEAD `e7c8ab3`, merges WW-29 with dependency base `be93ec4`; four conflicts resolved locally (security rule additions preserved, existing ApiError fields kept, frontend imports combined, ApiClient comment). No change to WW-29 branch from these resolutions.
- `make verify` on exact WW-29 branch is running; expected to fail at unmerged dependency compile. Then run `make verify` in `/tmp/ww29-verify`; run E2E there with unique project and ports. Distinguish both in handoff.
- Remaining acceptance gaps: AC2 buffer, AC3 stale telemetry, AC4 alternatives, full AC5 matrix, no-write/RLS negative controls, performance dataset/EXPLAIN, Xray external, formal independent approval. Do not mark complete.

## Progress update 2026-12-15 22:14 UTC
- Jira WW-29 read through Atlassian connector: status To Do, acceptance text unchanged and still says department type eligibility; no post-PO-decision Jira amendment. The PO's PR #122 comment supersedes it for implementation. Jira WW-44 remains a single unexecuted umbrella Test and has not been split. Jira changes prohibited by session instructions; owner/QA must reconcile externally.
- `make verify` exact WW-29 branch FAILED at integration compile because WW-30 and WW-29 need unmerged WW-22/23/24/105/117 and maintenance contracts. Log `/tmp/ww29-exact-verify.log`.
- `make verify` isolated composition `/tmp/ww29-verify` (base `be93ec4`, merge commit `e7c8ab3`) still running. No pass claimed yet.
- Exact branch `make frontend-build`: 21 tests passed, TypeScript/Vite build passed. Exact branch `make docs-build` earlier passed; rerun after doc edits is in progress.
- Added k6 search step and SLO2 threshold/probe; `node --check app/load/k6-booking-flow.js` passed. No k6 binary or WW-84 10,000-booking dataset is available; SLO2 not measured.
- Playwright `--list` initially failed because preexisting WW-30 test imported `@axe-core/playwright` without declaring it. Added pinned `@axe-core/playwright@4.14.1` dependency; `npx playwright test --list` now finds 55 tests. Actual E2E run pending.
- New uncommitted changes: AC2 buffer/no-write/role/404 equality integration tests, frontend now-token fix/test, k6/SLO docs, spec status reconciliation, axe dependency. Commit after testing and formatting.

## Progress update 2026-12-15 22:16 UTC
- Current exact branch head after format: `b22ec62`; additional inventory regression test uncommitted. `make frontend-build` passed 21 tests after now-token handover fix; strict `make docs-build` passed after spec/SLO edits.
- Full composition `make verify` remains in `BookingConcurrencyIT` after several minutes, Java surefire process alive at high CPU; wait/investigate before marking result. Targeted WW-29 IT passed before the new AC2/role/no-write/inventory tests, which still require execution.
- `@axe-core/playwright@4.14.1` pinned in E2E dev dependencies after `npx playwright test --list` failed for missing package; list now succeeds (55 tests). Actual E2E run not yet started.
- Jira read confirmed WW-29 text and WW-44 umbrella are stale relative to PO's PR #122 decisions. No Jira mutation performed (explicitly forbidden). QA split package is local in traceability.


## Retoma 2026-12-16
- Full isolated `make verify` completed FAIL: 1,015 tests, 18 failures, 1 error. Failures are in the composed dependencies: Flyway upgrade tests expect older migration heads (21 vs 22 etc.), `AccountConcurrencyIT` sees duplicate `PersonBookingsPort` beans, and two unrelated acceptance examples. WW-29's tests in that run passed. Full log: `/tmp/ww29-composed-verify.log`.
- Reran targeted composition after fixing telemetry SQL timestamp binding and removing an inventory test whose synthetic fleet-manager token lacked required operator context. Command `./mvnw -q -Dtest=SearchAvailabilityTest -Dit.test=AvailabilitySearchIT verify` PASSED: 4 unit and 9 integration tests. Reports under `/tmp/ww29-verify/app/backend/target/{surefire,failsafe}-reports`.
- Remaining local branch changes are the expanded integration suite and final handoff result update; commit them after final checks. Full E2E and QA negative RLS control still outstanding.
- `make lint` on exact WW-29 passed: Spotless, Prettier/TypeScript, Ruff. Evidence `/tmp/ww29-lint-final.log`.
- Current branch head before recording this checkpoint: `b5a1379`; `git status` was clean.

## Retoma adicional 2026-12-16 10:47 UTC

- Worktree: `/home/amorim/uni/3ano/TQS/projeto/work-wheels-WW-29`, branch `WW-29-availability-search`, dependency still exactly `14ca32b6986d1dd5384eeb7d38910f9a7179ff0a`; `git fetch origin` completed. WW-30 worktree/branch was not changed.
- Added and executed 15 `AvailabilitySearchIT` cases on the isolated composed tree `/tmp/ww29-verify-resume` (base `e7c8ab390c136bfadc09eda4f256fc59655394f2`): 15 passed, 0 failures. This includes the restored inventory fixture/regression, employee/role checks, malformed and boundary validation including 120/121 minutes and 30-day horizon, no-write, turnaround, alternatives, stale telemetry, foreign-tenant non-disclosure and the non-BYPASSRLS no-scope negative control. Log: `/tmp/ww29-validation-final.log`.
- Frontend tests after the stale-result handoff fix: 22 passed; TypeScript and production build passed. Log is preserved in the active command output; rerun final `make frontend-build` after the remaining format/doc edits.
- Rebuilt Microsoft PICT at revision `ab76c2548f551fcb46314e58653a1bd1172f3a72`; its own test suite passed. Regenerated the pairwise (55 rows) and 3-way (267 rows) vectors and confirmed both match the checked-in resources byte-for-byte. The domain PICT+jqwik targeted suite had passed earlier; rerun it in the final composed verification.
- Added an independent review finding and fixed it: booking handoff/actions are hidden whenever any current form value differs from the submitted search snapshot; the UI explains that results are stale. A helper test covers hub/type/start/duration and E2E was extended to exercise edit → no stale handoff → re-search → handoff.
- Added further HTTP tests for exact max duration acceptance, near-maximum horizon acceptance and unknown vehicle-type field errors. The 15-case integration result above includes them.
- A first no-WW-29 `make verify` attempt using only `be93ec4` was invalid because that tree omitted the `CandidateVehicle` dependency. A valid no-WW-29 control is now running from the executable composition with WW-29 endpoint/UI/tests removed while common dependency changes needed for compilation remain. Log: `/tmp/ww29-baseline-valid-verify.log`. It has passed lint and is progressing through backend integration tests; do not compare until its final status is available.
- Current outstanding local work: wait for the valid no-WW-29 full verify; compose the latest branch changes and run full `make verify`; run Playwright E2E+axe; rerun PIT and final lint/docs/frontend; compare failures; update task/evidence/handoff/AI review; commit locally. No push, merge, Jira mutation or Xray execution.
- External-only work remains: spec/oracle human approval; QA split/key/import and PO/QA acceptance; reconcile stale Jira/Product Specification source; WW-84 approved dataset and SLO2 run. k6/SLO2 is not claimed as executed.

## Retoma adicional 2026-12-16 11:00 UTC

- A continuação está ativa na mesma WW-29 worktree, ainda sem commits novos após o checkpoint anterior; o branch não foi alterado para executar verificações.
- Corrigi a documentação de RQ-20 com base na decisão PO registada no PR #122: catálogo conhecido é elegível em qualquer departamento; não existe filtro por departamento no MVP. A decisão está refletida em spec, review questions, decisões autónomas, checklist e material QA.
- A review independente identificou um caso de handoff obsoleto; a UI agora compara hub/tipo/início/duração com o pedido pesquisado e suprime ações até nova pesquisa. O teste unitário teve execução RED/GREEN observada; a Playwright E2E foi ampliada para validar alteração de início, bloqueio do handoff e re-pesquisa.
- PICT pairwise/3-way foi regenerado com Microsoft PICT `ab76c2548f551fcb46314e58653a1bd1172f3a72` e comparado byte a byte; a suite do gerador passou. Suite composta PICT+jqwik passou (11 testes; 1.500 verificações jqwik), e PIT matou 28/28 mutantes (0 sobreviventes; 98% linhas da classe alvo).
- A integração WW-29 expandida passou na composição isolada e7c8ab390c136bfadc09eda4f256fc59655394f2: 16 testes, 0 falhas/erros. Inclui controlo RLS sem tenant scope e role sem `SUPERUSER`/`BYPASSRLS`, igualdade 404 entre hub estranho e inexistente, isolamento de veículos/alternativas, roles negadas, validação antes da procura de hub e regressão de inventário com fixture válida. Log `/tmp/ww29-validation-final2.log`.
- `make e2e BASE_PROJECT=ww29final` continua a arrancar Compose isolado em `/tmp/ww29-verify-resume`; Authentik está a aplicar migrações e os restantes serviços estão saudáveis. Ainda não há resultado Playwright/axe.
- `make verify` da composição de controlo sem WW-29 continua em execução (`/tmp/ww29-baseline-valid`, log `/tmp/ww29-baseline-valid-verify.log`). Já revelou falhas de dependência em `AccountConcurrencyIT` (incluindo `PersonBookingsPort` duplicado) e avançou para testes de migração e Cucumber; ainda não foi comparado com a composição WW-29.
- O próximo passo após o controlo terminar é executar a suite completa na composição WW-29 equivalente, comparar apenas falhas efetivamente comuns/novas, recolher o E2E, então atualizar evidências/handoff e correr os alvos finais na branch.

## Retoma e verificações finais — 2026-12-16 11:05 UTC

- `make format` passou, incluindo Spotless/Ruff/Prettier. `make lint`, `make frontend-build` (22/22 testes Vitest, TypeScript e Vite) e `make docs-build --strict` passaram na worktree exata após as alterações de documentação.
- Ampliei Playwright com dois fluxos: apresentação dos erros de validação junto ao campo e retry da alternativa “next free start”, além do teste inicial com pesquisa, bateria desconhecida, invalidação de resultados, booking handoff e axe. A suite Playwright/axe decorre em Compose isolado `ww29final-e2e`; Authentik ainda executa migrações no primeiro arranque.
- O `make verify` de controlo sem WW-29 (`/tmp/ww29-baseline-valid`) prossegue em Cucumber após revelar falhas preexistentes em `AccountConcurrencyIT`; ainda sem resultado agregado final. A comparação composta WW-29 aguarda este término.
- `AvailabilitySearchIT.java` foi apenas reformatado; a versão atualizada está sincronizada no composto WW-29 para a próxima verificação. A árvore de controlo foi restaurada sem esse ficheiro antes da compilação/fim do processo.
- O próximo trabalho continua: colher ambos processos, corrigir falhas E2E se houver; executar verify composto atual e comparar; reexecutar os alvos que mudarem; atualizar auditoria independente, handoff, tarefas, resultados e este checkpoint; commits locais e auditoria de worktree/status.

## E2E startup attempt — 2026-12-16 11:06 UTC

- First `make e2e BASE_PROJECT=ww29final` built the isolated Java 21 backend, frontend and simulator images, then failed before Playwright started: Authentik's first-boot migrations exceeded the Compose health-check window; Compose marked `authentik-server` unhealthy and the `make e2e` trap removed only project `ww29final-e2e`. This is an environment startup failure, not an E2E test result. Full output: `/tmp/ww29-e2e-final.log`.
- Retry plan: use a temporary Compose copy in the isolated e7 composition with an extended Authentik startup health window; retain actual health/readiness checks and record the changed startup wait. This avoids changing the project Compose or weakening any test/assertion.

## Comparação de controlo — 2026-12-16 11:08 UTC

- A composição de controlo válida sem rota/UI/testes WW-29 terminou `make verify` com `BUILD FAILURE`: 1.010 testes, 18 falhas e 1 erro (`/tmp/ww29-baseline-valid-verify.log`). O conjunto principal inclui `AccountConcurrencyIT` com `PersonBookingsPort` ambíguo (adapters reais e fake presentes simultaneamente), testes de migração que falham com dependências integradas e falhas em acceptance já existentes. Nenhum endpoint/teste WW-29 estava nesta árvore.
- `make verify` exato na branch foi novamente executado e falhou antes dos testes na integração/compilação por tipos e APIs ainda não integrados no branch (PersonBookingsAdapter/VehicleBookingsAdapter, `UseRules`, `HubView`, `bookingDepartmentOf`, `DepartmentQuota`, `DepartmentNotFoundException`). Log `/tmp/ww29-exact-final2.log`.
- A composição completa e atual da WW-29, formatada, está agora em `make verify` (`/tmp/ww29-composed-final-verify.log`), ainda a compilar os 180 testes; comparar o relatório final com os 1.010 da base sem feature antes de classificar regressões.
- A tentativa E2E sem tocar Playwright falhou no primeiro arranque: Authentik unhealthy no limite original de retries; o trap isolado limpou `ww29final-e2e`. O backend da imagem compilou com Java 21. A cópia temporária `app/compose.e2e-long-health.yml` estende apenas retries do health check de 30 para 90 para permitir migrations de primeiro arranque; executar Playwright depois da verificação composta.

## Decisões provisórias centralizadas — 2026-12-16 11:16 UTC

- O registo `autonomous-decisions.md` agora inclui AD-29-01 a AD-29-04, pendentes de validação do PO: catálogo reutilizado sem endpoint options; AC5 “end before start” como duração não positiva; `MAX_DURATION` conforme BR3/booking apesar da emenda XD-14 pendente; acesso só para EMPLOYEE ativo com departamento.
- `review-questions.md`, `spec.md`, o pacote Gherkin, README de QA e `tasks.md` foram reconciliados com estas decisões, mantendo os marcadores de aprovação humana e sem os reportar como aprovados. `make docs-build` estrito passou depois destas alterações.
- `npx playwright test --list` na composição e7 reconhece 123 testes em 23 ficheiros. Isto é descoberta/compilação dos testes, não execução E2E.
- Verificação total da composição e7 (com 16 testes IT, suites PICT/jqwik e o código atual) continua em execução após iniciar as integrações; log `/tmp/ww29-composed-final-verify.log`.

## Composição WW-29 — andamento da verificação total, 2026-12-16 11:24 UTC

- `AvailabilitySearchIT` terminou dentro da suite total da composição e7: 16 testes, 0 falhas/erros, 27,20 s; report `/tmp/ww29-verify-resume/app/backend/target/failsafe-reports/pt.ua.workwheels.booking.AvailabilitySearchIT.txt`.
- `make verify` da composição continua sem terminar; neste momento percorre `BookingConcurrencyIT`. A suite já registou as 5 falhas Flyway em `FlywayUpgradeIT` (também observadas na composição sem WW-29) e nenhuma falha da WW-29. Não inferir resultado final até Failsafe terminar.
- Docs build após as decisões AD e a descoberta Playwright atualizada (123 testes/23 ficheiros) concluíram com sucesso.

## Cobertura avançada adicional — 2026-12-16 11:45 UTC

- Ao auditar `test-design/concurrency-and-isolation.md`, acrescentei à suite jqwik as propriedades metamórficas P3/P4/P5/P7/P8/P9/P11 sobre a implementação pura partilhada: uma reserva não acrescenta veículos; fronteira `blockedUntil`; duração menor preserva disponibilidade; dados de outra organização não alteram ids próprios; ordem e repetição não alteram ranking; bateria futura não altera elegibilidade; para `now`, só bateria fresca ≥ mínimo passa.
- O teste agora contém 10 métodos jqwik (validações previstas entre 300 e 1.000 tries por propriedade; executar e registar o total após o fim do teste). A suite existente já incluía P1 overlap e P6 translação.
- Acrescentei o teste API de acordo search→booking sem concorrência e completei a asserção da alternative-hub para pesquisar com sucesso a sugestão. Esses dois métodos ainda precisam de execução; atualizaram o IT para 17 testes.
- `make format` passou depois dessas edições. A verificação global e7 está em Cucumber e ainda é a compilação anterior à inclusão das novas propriedades/IT; após terminar, sincronizar os dois ficheiros de teste para e7 e executar unit/property/PICT, PIT e 17 ITs direcionados. Não afirmar execução destas novas adições antes desses comandos.

## Resultado agregado e teste adicional — 2026-12-16 11:49 UTC

- A composição completa e7 terminou com `BUILD FAILURE`, mas comparação sem feature e com WW-29 deu exatamente as mesmas falhas: 1.010 testes versus 1.026; ambas 18 falhas/1 erro. Classes coincidentes: `FlywayUpgradeIT` 5 falhas, `AccountConcurrencyIT` 11 falhas + 1 erro (`NoUniqueBeanDefinitionException` para `PersonBookingsPort` real/fake) e `AcceptanceIT` 2 exemplos com valor de booking diferente. Não há erro novo na composição WW-29; o report WW-29 dentro da execução total foi 16/16.
- Na primeira execução da nova verificação search→booking, a assertiva pós-booking esperou `NO_VEHICLE_AVAILABLE`, mas a fixture tinha só um veículo alocado, deixando `effectiveQuota=1`; o retorno correto foi `QUOTA_EXCEEDED`. Corrigi a fixture ao acrescentar um veículo em manutenção, elevando o limite efetivo sem criar outro candidato.
- A execução direcionada com dez propriedades jqwik e o novo IT corrigido está em andamento: `/tmp/ww29-targeted-latest2.log`. Só o resultado deste segundo run será reportado como evidência verde.

## Fecho local e handoff — 2026-12-16 12:07 UTC

- Commit funcional e de testes criado na branch WW-29: `91d548e` (`feat(WW-29): complete availability validation and handoff`). A documentação/evidências finais ainda será um commit separado. Sem alterações por commitar no código depois dos testes alvo.
- Verificações finais na worktree exata: `make lint`, `make frontend-build` (22/22 Vitest, TypeScript e Vite) e `make docs-build` estrito passaram. `make format` já passou após as últimas alterações de código e testes. `git diff --check` passou antes do commit funcional.
- Teste composto direcionado mais recente `/tmp/ww29-targeted-latest2.log`: 19 métodos unitários, 17 integrações e 10 propriedades jqwik/4.900 casos gerados passaram. PIT `/tmp/ww29-pit-latest.log`: 28/28 mutantes mortos, 0 sobreviventes, cobertura de linha 98%, força 100%. PICT gerador passou; suites 55 pairwise e 267 three-way regeneradas, comparação byte-a-byte e execução contra oráculo passaram.
- E2E full suite em composição isolada e7: `make e2e BASE_PROJECT=ww29final COMPOSE_FILE=app/compose.e2e-long-health.yml KEEP=1`, 123/123 passaram em 5,7 minutos, incluindo 3/3 WW-29 e axe; log `/tmp/ww29-e2e-retry.log`. Uma primeira tentativa falhou antes dos testes por migrações Authentik no arranque limpo; a segunda preservou readiness e ampliou só os retries temporários. Stack, containers e volumes `ww29final-e2e` foram removidos com `make reset` e o mesmo Compose isolado.
- `make verify` da branch exata permanece bloqueado em compile de APIs de dependências ainda não integradas; na composição, full verify falha nas mesmas 19 identidades de teste do controlo sem WW-29 (18 falhas + 1 erro); não há regressões WW-29 observadas. Evidência detalhada em `handoff.md` e `test-design/results/README.md`.
- Auditoria independente advisory concluída: finding de handoff obsoleto corrigido e revalidado por Vitest/E2E. Não substitui revisão humana.
- Pendências externas somente: integração das dependências para verificação exata, aprovação PO de AD-29-01..04 e da spec/oráculos, validação IAM/QA, atualização Jira/source, split/keys/import Xray e dataset WW-84 de 10k bookings para EXPLAIN/k6 SLO2; QA/SLO8 e aprovação humana de merge. Sem push, merge, Jira mutation ou alterações no checkout WW-30.
- Documentação/evidência foi atualizada com E2E 123/123; a repetição de `make docs-build` em modo estrito passou às 12:08 UTC, depois das alterações finais; `git diff --check` passou na auditoria final.
- A worktree WW-30 conservou o HEAD observado `04274e1cfa560247d6ce0803a4ad0527c6a5e635`, mas o `git status` final revelou modificações não commitadas pela sessão concorrente. Este trabalho WW-29 não escreveu nem inspecionou essas diferenças; permanecem intocadas.
- Próximos passos: commit documental local; confirmar worktree WW-29 limpa, SHA final e stack Compose `ww29final-e2e` removida.
