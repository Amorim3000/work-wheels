# Tasks: WW-89 — My trips and charges dashboard

**Plan:** [plan.md](plan.md) | Written 2026-12-18 by Claude Code at Nuno's request. `[HUMAN]` tasks are done by a person. Nothing below Phase 0 starts before Phase 0 is done. **Deviation (19 Dec):** Phase 1 and T020 were implemented before T003/T004 on the story owner's authorization, in a draft PR; see [handoff.md](handoff.md).

## Phase 0 — Agreement
- [x] T001 Spec drafted and updated with the PO decisions of 17 Dec and Francisco's review of 18 Dec.
- [x] T002 Plan and tasks drafted against #162 at `f0273984`.
- [ ] T003 [HUMAN, PO] Approve the spec and this plan; update Jira AC2 for the kept deposit (contradiction in the spec). Jira AC2 updated on 19 Dec. Afonso's review of 20 Dec (#177, changes requested): formal approval after the review's corrections, aligned with #175.
- [x] T004 [HUMAN, Afonso] Answer Q-01 (one combined read) and Q-05 (`booking.api.MyBookings`). Answered by Afonso in #175 on 19 Dec.
- [x] T005 [HUMAN] Split the umbrella Xray Test WW-96 into the per-criterion Tests of the spec and add the keys here. Done 19 Dec at Nuno's request: WW-267 (AC1), WW-268 (AC2), WW-269 (AC3), WW-270 (AC4), WW-271 (AC5), WW-272 (AC6), linked to WW-89.
- [x] T006 [HUMAN, team] Amend ADR 0012 and `completed-trip-facts.md` for the kept deposit (FR-005). Done in #175 (`863739d3`, 20 Dec) at Afonso's request.
- [x] T007 Wait for #162 on `main`. Merged; spec and plan rechecked against `main` at `2691e726` on 19 Dec.

## Phase 1 — Part 1: trips and bookings, "No charge" (US1, US2 without amounts, US3, US4)
- [x] T010 `TripReads.activeTripViewOf` and `completedHistoryOf` (status filter in SQL before the limit); IT with active, overdue and completed trips. Negative control: the pagination test fails with `historyOf`.
- [x] T011 `booking.api.MyBookings.upcoming(subject, limit)`; IT for order, the future-only filter and the owner filter.
- [x] T012 `billing.api.TripCharges.summaryOf` (batched, `OVERTIME` and `DEPOSIT_CAPTURE` only); IT including the query count. It returns nothing until WW-118 writes rows. **Done without the query-count assertion** (one `ANY(?)` query by construction; not measured).
- [x] T013 `reporting.application.MobilityQuery` and the charge-line rule; unit tests (SC-005 cases with synthetic charge data).
- [x] T014 Signed cursor (HMAC, subject and organization bound); unit tests for a tampered cursor and a foreign cursor.
- [x] T015 `GET /api/v1/me/mobility`, `GET /api/v1/me/trips`, security rule, problem+json `INVALID_CURSOR`, OpenAPI; privacy IT with three users (SC-002); RLS IT; jqwik pagination property (SC-003). **The pagination property is a fixed walk** (45 trips with tied starts, pages of 20, a trip ending between pages) in `MyMobilityIT`, not jqwik.
- [x] T016 Frontend `/app/employee`: sections, empty state, live elapsed time, money helper; vitest.
- [x] T017 Playwright at 360 px and on a desktop with axe; Cucumber `@REQ_WW-89`.

## Phase 2 — Part 2: charges (US2.1 amounts, US2.3), after WW-118 slice 1
- [x] T020 `TripCharges` reads the real `OVERTIME` and `DEPOSIT_CAPTURE` rows; IT with WW-118's ledger. **The ledger rows come from the test fixture**, since WW-118 does not write `OVERTIME` or `DEPOSIT_CAPTURE` yet.
- [ ] T021 (after #181 merges; Jira: the overtime line appears once WW-118 is done) Acceptance and e2e for "€4.00, billed to Logistics", "Deposit kept" and "Deposit capture in progress".

## Phase 3 — Evidence and hand-off
- [ ] T030 `make verify` and `make e2e` on a fresh stack; record the results in `handoff.md`.
- [ ] T031 k6 SLO5 scenario added to WW-84 and run once (or recorded as NOT_RUN with the reason).
- [ ] T032 AI log rows (author part only); PR with the AI assistance section.

## Review of 20 Dec (Afonso, #177, changes requested)
- [x] R1 W89-F-05 (PO decision): overtime shows the amount due as paid, payment in progress or payment failed (`FAILED` is terminal in WW-118); a deposit is kept only when the capture `SUCCEEDED`, a `PENDING` capture reads "in progress", and a failed capture is not shown. `TripCharges.PaymentState`, `ChargeLine.Kind.OVERTIME_PAID|PROCESSING|FAILED`; `ChargeLineTest`, `MyMobilityIT` (failed overtime, failed capture), vitest, Playwright stub.
- [x] R2 Spec, plan and tasks aligned with #175 (Q-01, Q-05 answered; ADR 0012 and the contract amended).
- Follow-ups (PO: not blocking): T021 with the real charges of #181, k6 (T031).

