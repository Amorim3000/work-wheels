# WW-118 handoff (author part)

Format: [qa/handoff-contract.md](../../qa/handoff-contract.md). Facts only. The sign-off at the end is for people.

## 1. Input and scope
- **Jira key / branch / PR:**
  - Jira: WW-118. Branch: `WW-118-implementation`, stacked on `WW-118-specs-after-162` (#175).
  - The PR is a draft. Its head SHA is the one CI reports on the PR.
- **Approved input:**
  - `spec.md`, `plan.md` and `tasks.md` of this folder, as recorded in #175, with the PO decisions of 17 and 19 Dec.
  - **T003 (spec and plan approval) and T004 (independent test design, D16) are not done** (Afonso's review of 20 Dec: formal approval after its corrections; D16 stays human). Nuno accepted implementing first, following the WW-89/WW-90 precedent, so the PR must not merge before both.
- **Author / agent:** Claude Code (Opus 5.5) for Nuno Costa, 19 Dec 2026.
- **Changed scope:**
  - billing: `OvertimePolicy`, `OvertimeCharges`, `DepositCaptures`, `Settlement.onTripRecovered`, `Reconciler`, `StripeClient.createCharge/capture`;
  - booking: `OverdueJob`, `TripRecoveryService`, `POST /api/v1/trips/{id}/recovery`, `findOverdue` with the threshold in SQL, S at trip end, `closeAfterRecovery(closedAt)`, Q-03 on return;
  - fleet: `VehicleHubs.recoverFromTrip`;
  - maintenance: recovery tickets correlated by trip, `firstFaultReportedBy`, closure on return;
  - migration `V30__overdue_recovery.sql`;
  - frontend: closure from the recovery ticket.
- **Left out:**
  - T043 (Stripe test-mode run, human);
  - evaluating S at the moment of the return.

## 2. Verification (commands as run, 19 Dec, local)
- `./mvnw -o test`: 1422 unit tests, 0 failures.
  - New tests: `OvertimePolicyTest` with 10 examples and a jqwik property of 2000 tries, and `VehicleHubTest` recovery cases.
- Integration tests run on their own:
  - `OvertimeChargeIT` 5/5;
  - `OverdueRecoveryIT` 10/10;
  - `TripLifecycleIT` 6/6;
  - `EndTripConcurrencyIT` 13/13;
  - `DepositsContractIT` 27/27;
  - `FlywayUpgradeIT` 18/18.
- Cucumber: `AcceptanceIT` filtered on `@REQ_WW-118 or @REQ_WW-88`, 17 scenarios, 0 failures. 8 of them are WW-118 scenarios.
- **SLO7, T040:** `OvertimeDuplicationIT` 2/2.
  - Each seed delivered 130 to 135 faults and more than 2000 retries.
  - No duplicate ledger row, charge or capture.
- **Negative controls (all run, all reverted):**
  - Ignoring the saved intent (always create, with a fresh key) charges a trip twice, and `OvertimeDuplicationIT` fails.
  - A fresh idempotency key **alone** did not fail the test: the saved `provider_ref` plus retrieve is what prevents the second charge.
  - Dropping one-block charges makes the 11-minute scenario fail.
  - The old `findOverdue` query starves the overdue trip (`IN_PROGRESS` instead of `OVERDUE`).
  - The old `closeAfterRecovery` leaves `actual_end` null, and the new assertion fails.
  - When the trip's own recovery ticket counts as blocking, the returned vehicle stays in `MAINTENANCE`.
- Full `./mvnw -o verify`: 1422 unit tests and 3524 integration tests. `AcceptanceIT` passed **577/577**. **2 failures**, both of which exist without this branch:
  - `PaymentDuplicationIT` (1 of 17) also fails on a clean `main` (W28-F-28);
  - `TripDeadlineRaceIT` (1 of 8) is a load flake (W89-F-06).
- Frontend: vitest passes, including `recoveryClosure.test.ts` 3/3; `tsc` and lint pass.
- `make e2e BASE_PROJECT=ww118 PORT_OFFSET=95`, on a fresh isolated stack:
  - first run: 176 passed, 1 failed (the new axe check found W118-F-08);
  - after the fix: **179 passed**.

- **T041, CI on `461d03f4`:** every check of the PR run passed:
  - backend unit, integration and Cucumber tests, JaCoCo and the Sonar quality gate;
  - the Playwright e2e on a real stack;
  - frontend build, security scan and MkDocs.
- The local full `verify` and `make e2e` above ran on the earlier head. The later commits touched only tests, the `onClick` handler and the `Optional` claim, and CI covers them.

## 3. Evidence, risks and decisions
- **Risks:**
  - The oracle values come from the spec examples, not from an independent design (T004).
  - The ledger index `uq_ledger_deposit_outcome` replaces the plan's `trip.deposit_outcome` column. Confirmed by the PO on 20 Dec.
  - The migration is V30, after #179 (V28) and #180 (V29). Renumber it if the merge order changes.
  - S is recorded only by the job that runs every minute.
  - W118-F-09: a create the provider ran but answered with 500 is replayed for its idempotency key for about a day. Until then the overtime stays PENDING and is retried every minute, with no backoff. It is never charged twice, and it leaves an unconfirmed orphan intent. The owner must decide how to handle it.
- **Open decisions:**
  - T003: the PO approves the spec and plan.
  - T004: someone other than the implementer writes the test design (D16).
  - T006: done (Q-01 and Q-07 confirmed in #175).
- **Review of 20 Dec (#181):** R1 to R5 in `tasks.md`. Full suite: unit 1422; integration 3529/3531, the 2 failures are the known payment flakes (`PaymentDuplicationIT`, `TripDeadlineRaceIT`), which also fail on WW-90 without these changes and on a clean `main` (W28-F-28).
  - Q-07: the PO confirms the state of the vehicle after a recovery without a fault.
- **AI assistance:** recorded in AI log §23 (W118-F-01..F-09). Every human decision there is pending.

## 4. Sign-off
- **Author handoff:** completed on 2026-12-19, at the PR head.
- **Independent review / QA verification:** pending.
