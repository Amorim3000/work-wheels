# Tasks: WW-116 — Open and assign maintenance tickets

**Input:** [spec](spec.md), [plan](plan.md). `[P]` = parallelisable. A task is ticked only with real evidence. T001–T003 are the pending gate before implementation (Milestone 1); open decisions D1–D7 in the spec are resolved by the owner, not by the implementation.

## Phase 0 — Agreement
- [x] T001 Spec reconciled with WW-116's Jira *Implementation details* and the owner's decisions D1–D6 (2026-12-06). Product Owner confirmation of D1 and D2 still to be recorded.
- [x] T002 [HUMAN + draft] Split umbrella Xray Test WW-120 into one Test per acceptance criterion and add a case for the ticket list (Jira requires this before implementation). The agent drafts the Test texts (title, steps, expected result, per criterion, with the real numbers 4/24/72 h); the owner creates them in Jira and gives the keys; scenarios then carry `@TEST_<key>`. *(Checked 2026-12-18: Tests WW-139 to WW-144 exist and tag the scenarios of `maintenance/ticket-opening.feature`.)*
  - Progress (2026-12-06): AT-US24-AC1 to AC6 exist as WW-139 to WW-144 and the scenarios are tagged with them. Open: the manual UI Test key, deleting the duplicate set WW-133 to WW-138, and confirming the six are of type Cucumber.
- [ ] T003 Reviewer approves spec and plan. **Milestone 1:** owner sets the Jira issue to *Em Progresso* (branch already created from Jira).

## Phase 1 — Tests first (US1–US4)
- [x] T004 [P] [US1] Unit tests `SlaPolicyTest`, `TicketTest`, `TicketServiceTest` (fixed `Clock`; BR6/BR16 in test names); they fail before implementation.
  - Evidence (2026-12-06): `SlaPolicyTest`, `TicketTest`, `TicketServiceTest` written first and green (`make test`: 281 passed).
- [x] T005 [P] [US1–US4] Feature `features/maintenance/ticket-opening.feature` with `@REQ_WW-116` and `@TEST_` tags; step glue reusing `ApiClient`; unimplemented scenarios marked `@wip` and reported skipped, never passed.
  - Evidence (2026-12-06): feature, `TicketSteps` and `Persona` additions; all 30 Cucumber scenarios pass in `AcceptanceIT`. Scenarios carry the `@TEST_` keys WW-139 to WW-144 (AC1 to AC6) since 2026-12-06 (D7).
- [x] T006 [P] [US4] `TicketTenantIsolationIT` (row-level security and tenant isolation, replacing the planned `TicketRlsIT`) with two organizations and the non-owner role; `MaintenanceArchitectureTest`; concurrent duplicate-open test (two simultaneous requests, one row).
  - Evidence (2026-12-06): `TicketTenantIsolationIT` (10), `MaintenanceArchitectureTest` (5) and the concurrent duplicate in `TicketApiIT` (28) pass.

## Phase 2 — Backend
- [x] T007 [US1] V9 migration `maintenance_ticket` with partial unique index and RLS (ENABLE + FORCE + policy).
  - Evidence (2026-12-06): V9 with partial unique index and RLS; `FlywayUpgradeIT` counts updated from 8/4 to 9/5.
- [x] T008 [US1] Domain (`Ticket`, `SlaPolicy`, enums, exceptions) and `TicketRepository` port; no Spring/JPA imports.
  - Evidence (2026-12-06): domain classes, no Spring/JPA imports (ArchUnit rule green).
- [x] T009 [US1] `FleetApi.findById` + snapshot record; update `FakeFleet` and the anonymous `FleetApi` in `TelemetryServiceTest`; `MembershipService.findByRole`; `telemetry.api` fault categories delegating to `FaultCatalog` (existing `FaultCatalogTest` unchanged and green).
  - Evidence (2026-12-06): `FleetApi.findById` + `VehicleSnapshot`, `MembershipService.findByRole`, `telemetry.api.FaultCategories`; `FakeFleet`, `TelemetryServiceTest`, `InMemoryMemberships` and `FleetTestConfiguration` updated; `FaultCatalogTest` unchanged and green.
- [x] T010 [US1/US2] `TicketService` (open idempotent + re-apply block, assign idempotent with version) and `MaintenanceApi`.
  - Evidence (2026-12-06): `TicketService` and `MaintenanceApi.hasUnresolvedBlockingTicket`.
- [x] T011 [US1–US4] Persistence adapter (unique-index mapping), `TicketController`, `TechnicianController`, `TicketExceptionHandler`, route table entries, OpenAPI check (`OpenApiIT`).
  - Evidence (2026-12-06): persistence adapter, `TicketController`, `TechnicianController`, `TicketExceptionHandler`, route entries; `OpenApiIT` green.
- [x] T012 Make T004–T006 pass; run `make test` and `make integration`.
  - Evidence (2026-12-06): `make verify` exit 0: 281 unit + 176 integration tests, 0 failures (includes `TicketApiIT` 28, `TicketTenantIsolationIT` 10, `AcceptanceIT` 30, `FleetApiIT`, `FlywayUpgradeIT`).

## Phase 3 — Frontend and e2e
- [x] T013 [P] [US3] Styles (table, badge, highlight, empty state) and time-left formatter with `.test.ts`.
  - Evidence (2026-12-06): styles and `formatTimeLeft`/`ticketErrorMessage` with `ticketFormat.test.ts` (28 frontend tests pass).
- [x] T014 [US1–US3] `pages/Tickets.tsx` (form, list, assignment) as the Maintenance section of the Fleet area (`/app/fleet/tickets`, section navigation under the Fleet title); sub-path matching in `App.tsx`; `make frontend-build`.
  - Evidence (2026-12-06): `pages/Tickets.tsx`, sub-path routing in `App.tsx`, link in the Fleet area; `npm run build` passes.
- [x] T015 [US4] Playwright `tickets.spec.ts` with axe check (add `@axe-core/playwright`, note it in the PR) and authorization-matrix entries; `make e2e`.
  - Evidence (2026-12-06): `make e2e`: 64 passed, including the 12 ticket tests with the axe scan and the authorization matrix entries. `@axe-core/playwright` added as a dev dependency in `app/e2e`; to be called out in the PR.

## Phase 4 — Validation and handoff
- [x] T016 Manual pass at http://localhost:3000 as `ines.duarte`, `marta.oliveira`, `carlos.mendes`; record observations in `evidence.md`. *(Done by Nuno Costa on 2026-12-18; 16 of 17 steps passed by hand, step 7 not verified by hand; results in `evidence.md`.)*
- [ ] T017 `make verify` at the exact head; independent AI review; findings and human dispositions in `doc/content/qa/ai-log.md`. **Milestone 3.** *(Checked 2026-12-18: independent review in AI log §10; human dispositions still pending.)*
  - Progress (2026-12-06): `make verify` passed (exit 0, 341 unit + 186 integration after the review fixes, D8 and the PR review). Independent reviews done and recorded in `ai-log.md` section 10 (25 findings in six rounds: the first review, the PR #84 human review and three read-only Opus 5.5 passes; all have a code, test or documentation answer, dispositions pending). Still open: human dispositions and the manual pass.
- [x] T018 Commit (`feat(WW-116): ...`), push, PR from the template noting the temporary dompurify commit; CI green on the head SHA. **Milestone 4:** owner sets *In Review* and requests a reviewer.
- [ ] T019 [HUMAN] Review, merge, Xray import and readback, product-owner acceptance. Agents do none of these. *(Checked 2026-12-18: #84 approved by Afonso and merged on 13 Dec, then #129, #141, #150 and #158; results imported with `main` in Test Execution WW-245; Jira set to Concluído by Nuno on 18 Dec. Product-owner acceptance not recorded.)*
