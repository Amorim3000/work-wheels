> Status: Draft for review, not approved. Prepared 2026-12-07.

# WW-24 — How a reviewer will verify it (once implemented)

Nothing in this file modifies data. The commands only run the checks and read the results.

1. **Read the decisions.** Confirm that Q1, Q2, Q5 and Q6 in [review-questions.md](review-questions.md) are decided, and that the spec markers have been replaced with the decided text.
2. **Run the checks** from the worktree, using the targets in CONTRIBUTING.md:
   - `make test`: unit tests for `reporting/domain` (levels, period validation, clipping).
   - `make integration`: the Testcontainers ITs and Cucumber `@REQ_WW-24` scenarios, including the two-tenant API test and the BR19 transfer fixture.
   - `make frontend-build`: the page component tests.
   - `make e2e`: the Playwright journey for a client manager, with axe.
3. **Inspect manually** on a running stack started by the author:
   - Sign in as the synthetic client manager of organization A and open the Organization area. Check that each department shows "In use now / Quota", that the full department is labelled in text, and that a department with no bookings shows "0 / quota".
   - As the same user, call `GET /api/v1/department-usage` and check that only organization A's department ids are present.
   - As an employee, call the same endpoint and expect 403 `ACCESS_DENIED`.
4. **Check the evidence.** The handoff (`qa/handoff-contract.md`) lists real results per command. The Xray per-criterion Tests (to be created by QA) are linked, and executions are recorded only if they actually ran.
