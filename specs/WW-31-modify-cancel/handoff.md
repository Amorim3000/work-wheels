> Status: **Draft / Pending independent approval.** Approver: none. Implemented and tested locally; not accepted.

# Handoff: WW-31 Modify or cancel a booking

## Authorization

On 2026-12-18 Francisco authorized implementing WW-31 before the formal approvals. This is **not** PO approval of `spec.md`/`plan.md`, not QA approval of the oracles and not acceptance. The QA Manual §2.3 gate is therefore still open and blocks the merge.

## State

| Item | Value |
|---|---|
| Branch | `WW-31-modify-cancel-booking`, from `main` `0127df3d` (see [Integration into main](#integration-into-main-2026-12-21)). First built on `WW-31-modify-cancel`, stacked on `WW-31-integration-base` (temporary, never merged) |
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
3. Xray Tests for WW-31 and one `@TEST_<key>` per scenario of `booking-change-cancel.feature`. The import is manual and its preflight refuses a report with an unmapped scenario; `main` already has such scenarios from WW-29.
4. Done: #123 and #162 are in `main` and the work was moved there (next section).
5. Human review.

The Jira issue was not read in these sessions (no Jira access); the sources were the repository documents and PR #124.

## Integration into main (2026-12-21)

PR #124 was approved by Afonso and merged into `WW-31-integration-base` on 2026-12-18, which never reached `main`. Its 17 commits were cherry-picked (`-x`, author kept) onto `main` `0127df3d`; the temporary composition merge `efc94ca0` was left out. `main` `b1a5d815` (WW-89, #177) was merged afterwards without conflicts.

| Point | Resolution |
|---|---|
| `JdbcBookingRepository`: `main` had rewritten the three availability and quota reads so that the index serves them under row-level security (WW-29) | the reads of `main`, plus the exclusion of the booking being changed |
| `BookingController`: `main` derives `VEHICLE_WITHDRAWN` when a booking is read | both kept; the list and the detail also refuse a request without tenant scope (403) |
| `InMemoryBookings` (WW-29 test double) did not implement the new reads | implemented with the same exclusion |
| Route matrix of WW-85 (`RouteRegistry`, `ExistenceHidingIT`) had no row for the two routes | rows added: roles, credentials, and same answer for a foreign and an unknown id (Q22) |
| The two batch-cancel defects were still in `main` | fixed by the commit of #124, with `BatchCancellationIT` |

Known gap: the body of a `PATCH` that changes nothing does not carry `VEHICLE_WITHDRAWN`; `GET` does.

## AI assistance and sign-off (qa/handoff-contract.md §3, §4)

| Item | Value |
|---|---|
| Tool and model | Claude Code, Claude Sonnet 5.5 (implementation, tests, this update). Earlier documents: the package of 2026-12-13 (tool not recorded) and `integration-notes.md` of 18 December (ChatGPT) |
| What it produced | Java code and tests of WW-31, the batch-cancel fix, document updates |
| Integration into `main` | Claude Code, Claude Opus 5.5: cherry-picks, conflict resolution, test double, route matrix rows, this update |
| Independent review | Codex (`gpt-6-luna`, high): one P1 finding, "replacement vehicles are not considered", rejected as false positive (`lockByIds` locks the whole hub/type set plus the given ids; `anEquivalentVehicleTakesOverWhenTheCurrentOneIsTaken` passes). Francisco (Antigravity/Gemini) reviewed it too, on 21 Dec: one defect, the lock-boundary clock, which is now WW-295. All findings are in `doc/content/qa/ai-log.md` §24. Human disposition: pending |
| Sign-off | Spec and plan: PO (Afonso), 21 Dec 2026, after the merge, with no retroactive gate claimed ([#192 comment](https://github.com/Amorim3000/work-wheels/pull/192#issuecomment-7915951182)). QA oracles C1–C8 (T002): Nuno, 21 Dec 2026 ([review](https://github.com/Amorim3000/work-wheels/pull/192#pullrequestreview-6442147003)). Xray acceptance: pending (WW-294) |
