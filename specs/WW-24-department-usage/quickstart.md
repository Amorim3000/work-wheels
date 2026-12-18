> Status: Draft — review consolidated 2026-12-07; not approved. Pending: XD-07, XD-19, XD-22, PO-24-1 to PO-24-4; developer contracts with WW-30, WW-23, WW-22, WW-88.

# WW-24 — How a reviewer will verify it (once implemented)

Nothing in this file modifies data.

1. **Read the decisions.** In [review-questions.md](review-questions.md), check which items are still "pending PO approval" (PO-24-1 to PO-24-4, XD-19) and that the WW-30, WW-23 and WW-88 contracts were agreed.
2. **Run the checks** from the worktree (targets in CONTRIBUTING.md):
   - `make test`: `reporting/domain` unit tests (states, percentage, period conversion with DST, clipping, trip counting).
   - `make integration`: Testcontainers ITs and Cucumber `@REQ_WW-24`, including the two-tenant API test, the BR19 transfer and the WW-30 cross-check.
   - `make frontend-build`: page component tests.
   - `make e2e`: Playwright journey for a client manager, with axe.
3. **Inspect manually** on a stack started by the author, with the synthetic fixture of [test-strategy.md](test-strategy.md):
   - As organization A's client manager, open the department usage page. Compare with the spec's text mock: Radiology `3 / 3 Full quota`, Logistics `4 / 3 133.3 % Over quota`, General `0 / 0 No capacity`, Garden `0 / 2`. As organization C's client manager: Laboratory `4 / 4 Full quota (configured 5)`.
   - Select Last month (November 2026): Radiology 6.5 vehicle-hours and 4 completed trips on the shared fixture; the period line reads "1 Nov 2026 – 30 Nov 2026 (Europe/Lisbon)"; changing the period does not change the current section.
   - Call `GET /api/v1/department-usage?organizationId=<B>`: only A's departments.
   - As an employee or fleet manager: 403 `ACCESS_DENIED`.
4. **Check the evidence.** The handoff (`qa/handoff-contract.md`) lists real results per command; Xray Tests (created by QA) are linked; executions recorded only if they ran. SLO5 is a target until a k6 run is recorded.
