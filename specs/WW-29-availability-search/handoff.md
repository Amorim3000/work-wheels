> Status: Draft / Pending independent approval. Approver: none. Author handoff in the shape of `qa/handoff-contract.md`; facts only, no approval implied.

# Handoff: WW-29 — Search available vehicles

## 1. Input and scope
- **Jira / branch / base:** WW-29 / `WW-29-availability-search` / `origin/main` 20e7711. Committed and pushed as documents only; Draft PR opened for review.
- **Inputs:** Jira WW-29 (read 2026-12-13), Product Specification (Google Doc, live revision of 27 Nov 2026), ADRs 0002, 0003, 0010, 0011, 0013, 0016, 0017 on `main`, WW-107 decisions (PR #80, unmerged), cross-story register (PR #102, pending PO).
- **Documents:** [spec.md](spec.md) (what), [plan.md](plan.md) (how), [research.md](research.md), [data-model.md](data-model.md), [contracts/availability-search-rest-api.md](contracts/availability-search-rest-api.md), [contracts/availability-query.md](contracts/availability-query.md), [quickstart.md](quickstart.md), [test-strategy.md](test-strategy.md), [traceability.md](traceability.md), [review-questions.md](review-questions.md), [tasks.md](tasks.md), [checklists/requirements.md](checklists/requirements.md). `test-design/` was written independently and is not edited by the author beyond citations and renames.
- **Feature folder:** created by hand with `mkdir`, because the Spec Kit script would name the folder `029-availability-search` and a branch of that name.
- **Test design:** [test-design/](test-design/) (independent designer; 74 scenarios, 15 findings). Its README lists the renames and the oracles that need re-approval after the cross-story review of 2026-12-13.
- **Left out:** all code, migrations and executable tests; the WW-44 split; the k6 run.

## 2. Dependencies (exact references)
| Needs | Reference |
|---|---|
| Hubs | PR #109, branch `WW-105-hubs` (head 88539de), `organization/api/Hubs.java`, `HubView.java` |
| Rules, eligible types, quota read | PR #111, branch `WW-23-rules-of-use` (head bc63a08): `UseRulesApi`, `UseRules`, `DepartmentQuotaQuery` |
| Booking department | PR #110, branch `WW-22-departments` (head 517a430): `MembershipService.bookingDepartmentOf` |
| Freshness policy | PR #113, branch `WW-117-technical-metrics` (head 08f5eb5): `telemetry/api/FreshnessPolicy.java` |
| Latest telemetry | `main`: `telemetry/api/LatestTelemetryQuery.java` |
| `booking` table, ports, `Availability` service code | branch `WW-30-booking`, `specs/WW-30-booking/` (`data-model.md`, `contracts/required-api-additions.md`, `contracts/booking-ports.md`); proposed, no code |
| Fleet candidate read A1 | WW-30 `contracts/required-api-additions.md`; owner fleet (Francisco), proposed, no code |
| Siblings that consume the query | branches `WW-31-modify-cancel` (`specs/WW-31-modify-cancel/contracts/cancel-and-change-dependencies.md`), `WW-87-start-use` (`specs/WW-87-start-use/contracts/trip-lifecycle.md`) |
| Migration number | first free on the composed integration tree was V22 on 2026-12-13; re-check at rebase |

## 3. Approvals required before implementation
Checkpoint 1 (QA Manual §2.3): the Product Owner approves `spec.md` and `plan.md`; QA approves the test oracles. The AI author, the story assignee approving their own proposals, and the co-preparing developer do not count as approval. Who the independent PO is: pending. Product Owner also on RQ-01 to RQ-05 and RQ-12; Francisco on the fleet read, the route gate and the organization ports; WW-30 developer on the query contract and the order (RQ-08, RQ-18); QA on the split of WW-44 and the k6 change; test oracles by QA for the critical booking family. `specs/README.md` is not edited here: a row for this folder is added when the package is merged.

## 4. Position in the order
Build order: WW-30, then WW-29, WW-31 and WW-87, then WW-88; WW-85 independent. WW-29 is second: after WW-105, WW-23, WW-22 and WW-117 are merged or composed and after WW-30's first pull request, which carries the `booking` table, both ports (ArchUnit forces them with the first `booking` class) and the `Availability` service. WW-29's own pull request adds the route, security entry, options read, page, SLO2 binding and k6 change, and comes before the WW-84 load run. Jira's link "WW-29 blocks WW-30" is the opposite direction and is a request to the team (RQ-08). WW-29 adds no migration.

## 5. Known risks and limits
- SLO2 route and wording diverge across the Specification, the baseline, `slo-and-load.md` and k6 (RQ-01, RQ-13).
- AC3 scope is contradicted by P-3 (RQ-02).
- Telemetry freshness (50 s) makes seeded data unusable for a load run unless readings are refreshed.
- Vehicles on a trip are not offered for future starts (RQ-05).
- Contract assumptions about the other stories are in RQ-18 (branch and path cited, contents not claimed). Open questions from the cross-story review: RQ-19 to RQ-23. No code was run; no SLO, test or approval is claimed.

## 6. Checks to run when implemented
`make test`, `make integration`, `make frontend-build`, `make verify`; `make docs-build` for documents (strict build run once on a preparation worktree: exit 0; the CI job MkDocs strict runs on the PR). Plus the k6 and `EXPLAIN` steps of [test-strategy.md](test-strategy.md).

## 7. Not done in this phase
No implementation, no `/speckit-implement`, no migration, no test execution, no Xray import, no Jira change (the link direction is a request). The constitution was not touched. Not done: the `Availability` code (WW-30's first pull request), the split of WW-44 (QA), the k6 and `slo-and-load.md` change (RQ-13), the SLO2 run (WW-84).

## 8. AI assistance and sign-off
- **AI assistance:** the package was written by an AI agent (tool and model: to be filled in by the human who ran it, not guessed here); the test design by a second, independent agent session. Review of both: pending.
- **Author handoff:** written 2026-12-13 against base 20e7711 (documents only).
- **Independent review / QA verification:** pending; filled in by a human reviewer, never by the author or an agent.
