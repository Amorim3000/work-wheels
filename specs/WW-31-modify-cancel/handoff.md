> Status: **Draft / Pending independent approval.** Approver: none. Implemented and tested locally; not accepted.

# Handoff: WW-31 Modify or cancel a booking

## Authorization

On 2026-12-18 Francisco authorized implementing WW-31 before the formal approvals. This is **not** PO approval of `spec.md`/`plan.md`, not QA approval of the oracles and not acceptance. The QA Manual §2.3 gate is therefore still open and blocks the merge.

## State

| Item | Value |
|---|---|
| Branch | `WW-31-modify-cancel`, stacked on `WW-31-integration-base` (temporary, never merged) |
| Reused code | `WW-30-booking` `20191f75` (#123) and `WW-87-88-implementation` `40711785` (#162), composed in merge `efc94ca0` |
| Delivered | `PATCH /api/v1/bookings/{id}`, `POST /api/v1/bookings/{id}/cancel`, correction of two batch-cancel defects (`6afdd545`), tests |
| Not delivered | frontend (Q17), trip extension (Q2), manager cancel (Q20) |
| Open tasks | see the unticked lines of [tasks.md](tasks.md) |
| Open decisions | [review-questions.md](review-questions.md): Q9–Q13, Q15(b), Q16, Q21, Q14, Q22 and five findings of the implementation |

## Checks

`make verify` on `c8440a62`'s code (local, 2026-12-18): exit 0; after the fix `9eafe039`, the backend `mvnw verify` was run again: exit 0, 982 unit and 1304 integration tests. Lint, 982 unit tests, 1303 integration and Cucumber tests (0 failures, 0 skipped), 266 frontend tests and build, simulator, scripts, promtool and strict docs build. Maven ran with `-Dmaven.repo.local` pointing outside `~/.m2`. Not run: PIT, PICT, k6, E2E browser tests. CI results are on the PR.

Negative controls: removing the reservation guard, the self-exclusion of the queries, or the batch lock order each made the corresponding tests fail; the code was restored afterwards.

## Before merge

1. PO approval of spec and plan; QA approval of the oracles.
2. Answers to the open questions.
3. Xray Tests for WW-31 and one `@TEST_<key>` per scenario of `booking-change-cancel.feature`. **Merging without them breaks the Xray import on `main`.**
4. #123 and #162 merged first; then update this branch from `main`, retarget the PR and re-run the checks.
5. Human review.

The Jira issue was not read in these sessions (no Jira access); the sources were the repository documents and PR #124.

## AI assistance and sign-off (qa/handoff-contract.md §3, §4)

| Item | Value |
|---|---|
| Tool and model | Claude Code, Claude Sonnet 5.5 (implementation, tests, this update). Earlier documents: the package of 2026-12-13 (tool not recorded) and `integration-notes.md` of 18 December (ChatGPT) |
| What it produced | Java code and tests of WW-31, the batch-cancel fix, document updates |
| Independent review | Codex (`gpt-6-luna`, high): one P1 finding, "replacement vehicles are not considered", rejected as false positive (`lockByIds` locks the whole hub/type set plus the given ids; `anEquivalentVehicleTakesOverWhenTheCurrentOneIsTaken` passes). Human disposition: pending |
| Sign-off | pending; never filled in by the author or an agent |
