# WW-29 author handoff

Replaces the handoff of the implementation session (in the history up to `ffa0a4b`). Format: [handoff contract](../../qa/handoff-contract.md).

## 1. Input and scope

- **Jira key / branch / PR:** WW-29 / `WW-29-availability-search` / [PR #122](https://github.com/Amorim3000/work-wheels/pull/122). Pushed on 2026-12-16; PO decisions recorded on 2026-12-17 and submitted for preliminary human review (section 2).
- **Approved input:** this folder; PO decisions on PR #122 (RQ-01 to RQ-05, 12, 19, 20, 22, 23), `MAX_DURATION` (PR #102 and #123, 2026-12-15) and BR20 (2026-12-16). AD-29-01/02/04/05 and RQ-09/RQ-21 PO confirmations are recorded in [autonomous-decisions.md](autonomous-decisions.md). `spec.md`, `plan.md` and the oracles have no independent approval yet.
- **Dependencies:** WW-30 `12ddb51` is merged in this branch. WW-13, 22, 23, 24, 33, 86 and 91 are in open pull requests and pinned in [compose.sh](composition/compose.sh). WW-105 and WW-117 are on main.
- **Author / tools:** Afonso Amorim; first implementation with Codex (GPT-6), audit and corrections with Claude Code (Opus 5.5). See [ai-log.md](ai-log.md).
- **Changed here:** search API, page, shared availability service, reads of `booking`, migration V23, tests, load scripts, this folder.
- **Left out on purpose:** merge, Xray, deployment, the branches of other stories.

## 2. Verification

On the composed tree; results and revisions in [test results](test-design/results/README.md).

- [x] Every check of WW-29 passes: unit, PostgreSQL, acceptance, page and browser tests
- [ ] `make verify` as one command: stops at 2 tests of `BookingConcurrencyIT` that also fail without WW-29
- [ ] `make e2e` without failures: 2 tests of `bookings.spec.ts` also fail without WW-29
- [x] Negative controls (19 of 19 detected), mutation testing (188 of 190) and local load runs
- [ ] CI: the backend does not compile, because the dependencies are not on main. Backend, E2E and quality gate fail

**Why the pull request is not ready to merge (preliminary human review is requested):** it cannot compile or pass CI on main yet, the last composed verification had two inherited test defects, and the specification, plan and oracles have no independent approval.

## 3. Risks and open decisions

What the audit found and how each point was resolved: [independent-ai-review.md](independent-ai-review.md).

| Open | Who |
|---|---|
| Approval of spec and plan, review of the oracles (also those changed for BR20) | PO, QA |
| The tests of WW-30 that fail without WW-29 too ([causes](test-design/results/README.md#failures-that-come-from-dependencies)) | WW-30 |
| Empty searches are slow under load since RQ-21 ([numbers](test-design/performance/no-time-limit-2026-12-16/README.md)); limit per user | PO, Nuno |
| Split of WW-44, Xray Tests and executions; the executable feature carries no test key | QA |
| Technical approval of RQ-09 (fleet read) and RQ-10 (role gate), PO policy already accepted | Francisco |
| AD-29-01/02/04/05 accepted by PO; coordinate shared V23 with WW-30 and verify evidence independently | WW-30, QA |
| The fixes in shared code: [patch for WW-30](composition/README.md#fixes-in-code-that-ww-30-owns) | WW-30 |
| `/error` is denied, so technical failures of the other controllers reach the client as 403 | owner of security |
| Telemetry is read one vehicle at a time | owner of telemetry |
| The official SLO2 measurement | WW-84, QA |
| Product Specification (SLO2 route, BR20) and ADR 0010 are behind the decisions | their owners |
| Migrations are renumbered before the merge (XD-20) | whoever merges second |

Known limits (accepted by PO for the MVP): the list and its alternatives come from two transactions, so a change between them can appear in one only. Alternatives have no time limit of their own (RQ-21), so under saturation empty searches get slower and are never cut short.

## 4. Text for the pull request

The text is in [PR #122](https://github.com/Amorim3000/work-wheels/pull/122), updated for preliminary review on 2026-12-17.

## 5. Sign-off

- **Author handoff:** prepared on 2026-12-16 by the agent; the author confirms it.
- **Independent review / QA verification:** pending (a human reviewer decides; never filled in by the author or an agent)
