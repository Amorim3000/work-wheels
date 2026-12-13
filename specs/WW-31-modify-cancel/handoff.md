> Status: **Draft / Pending independent approval.** Approver: none. Specification only; nothing implemented.

# Handoff: WW-31 Modify or cancel a booking

| Item | Value |
|---|---|
| Worktree / branch | `worktrees/WW-31-modify-cancel`, `WW-31-modify-cancel` |
| Base | `origin/main` 20e7711 (contains no `booking`, `billing`, hubs, rules, departments, accounts) |
| Needs before code | WW-30 (branch `WW-30-booking`, `specs/WW-30-booking/`: booking table, `Availability`, `VehicleSelector`, `RefusalClassifier`, `BookingDeadlines`, `BookingCancellation.cancelAllOf` and the single port adapter); Francisco's stack (WW-105 `VehicleHubs`/hubs, WW-23 `UseRulesApi`, WW-22 `bookingDepartmentOf` and `PersonBookingsPort`, WW-86 `account`); fleet A1, A2, A8 and `AccountGuard` (A5), listed in WW-30 `contracts/required-api-additions.md`. For trip parts: branch `WW-87-start-use`, `specs/WW-87-start-use/contracts/{billing-ledger-and-deposits,trip-lifecycle,fleet-vehicle-effects}.md`. Contract text for `Availability`: branch `WW-29-availability-search`, `contracts/availability-query.md`. Exact SHAs are **not** pinned here: record them at the start of implementation (open item) |
| Implementation order | build order WW-30 (first PR merges first, ArchUnit) then {WW-29, WW-31, WW-87} then WW-88; WW-85 independent. WW-31 trip-related parts after WW-87 |
| Documents | spec.md (what), plan.md (how, lock order §3), research.md, data-model.md, contracts/ (REST contract; port consumer view; dependencies), quickstart.md, test-strategy.md, traceability.md (matches test-design/oracle-matrix.md), review-questions.md, tasks.md, checklists/requirements.md, test-design/ (independent design, 85 scenarios, designed only; its README lists the changes after the author's review fixes of 2026-12-13 and the corrections after the independent reviews) |
| Omitted | none |
| Approvals needed | Checkpoint 1 (QA Manual §2.3): the Product Owner approves spec.md and plan.md; QA approves the test oracles; the AI author, the story assignee approving their own proposals, and the co-preparing developer do not count as approval. Who the independent Product Owner is: pending. Other confirmations: Francisco on A2, A5, port cause; Afonso on Q10, Q12, Q13, Q15, Q19; PO on Q1-Q8, Q18, Q20; QA on the oracle re-approval listed in `test-design/README.md` |
| Known risks | plan.md §9 |
| Checks to run when implementing | `make test`, `make integration`, `make frontend-build` (only if UI is added), `make verify`; `make docs-build` for docs |
| How the folder was created | by hand (`mkdir specs/WW-31-modify-cancel`); `create-new-feature.sh` was not run to avoid any branch change |

## Limits of the author

The sibling specs (WW-30, WW-87, WW-29) were aligned by the cross-story rulings of 2026-12-13, not read line by line after their own fixes; WW-88 and WW-91 were not read. Remaining assumptions are in review-questions.md. Stripe behaviour is not verified (billing's contract). No code, test or doc build was run. Jira, ADRs and official docs were not touched.

## AI assistance and sign-off (qa/handoff-contract.md §3, §4)

| Item | Value |
|---|---|
| Tool and model | an AI agent wrote and revised this package (tool and model name: to be filled in by the human submitter; not guessed here) |
| What it produced | spec, plan, contracts and the feature of `test-design/` (the latter by a separate agent run, designed only) |
| Independent review | pending; human dispositions to be recorded in the PR |
| Sign-off | pending; never filled in by the author or an agent |

## Not done in this phase

No implementation, no `/speckit-implement`, no executed tests, no Xray changes, no Jira or official-doc edits, no commit. Nothing is approved. `specs/README.md` is not edited here (no I4 PR updates it); a row for this folder is added when the spec is merged. Requests for others (Xray corrections for OVERLAP, XD-14 amendment, CORS) are in review-questions.md, not done.
