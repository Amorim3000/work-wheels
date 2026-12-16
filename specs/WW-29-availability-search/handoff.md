# WW-29 author handoff

Replaces the handoff of the implementation session (in the history up to `ffa0a4b`). Format: [handoff contract](../../qa/handoff-contract.md).

## 1. Input and scope

- **Jira key / branch / PR:** WW-29 / `WW-29-availability-search` / draft [PR #122](https://github.com/Amorim3000/work-wheels/pull/122). Nothing was pushed; the remote branch still has only the documents.
- **Approved input:** this folder; PO decisions on PR #122 (RQ-01 to RQ-05, 12, 19, 20, 22, 23), `MAX_DURATION` (PR #102 and #123, 2026-12-15) and BR20 (2026-12-16). `spec.md`, `plan.md` and the oracles have no independent approval yet.
- **Dependencies:** WW-30 `99f8538` is merged locally. WW-13, 22, 23, 24, 33, 86 and 91 are in open pull requests and pinned in [compose.sh](composition/compose.sh). WW-105 and WW-117 are on main.
- **Author / tools:** Afonso Amorim; first implementation with Codex (GPT-6), audit and corrections with Claude Code (Opus 5.5). See [ai-log.md](ai-log.md).
- **Changed here:** search API, page, shared availability service, reads of `booking`, migration V23, tests, load scripts, this folder.
- **Left out on purpose:** push, merge, Jira, Xray, deployment, the branches of other stories.

## 2. Verification

On the composed tree; results and revisions in [test results](test-design/results/README.md).

- [x] `make verify`: passes: 1,197 unit, 1,412 PostgreSQL and Cucumber, 254 page tests, no failure and none skipped; lint, simulator, scripts, alert rules and documentation too
- [x] `make e2e`: 126 of 126, among them three page tests with a stubbed API and three journeys on the real stack; screens counted for SLO8: 3 (sign-in page, sign-in form, employee page)
- [x] Negative controls, mutation testing and the local load rehearsal
- [ ] CI: not run, nothing was pushed

## 3. Risks and open decisions

What the audit found and how each point was resolved: [independent-ai-review.md](independent-ai-review.md).

| Open | Who |
|---|---|
| Approval of spec and plan, review of the oracles (also those changed for BR20) | PO, QA |
| Split of WW-44, Xray Tests and executions; the executable feature carries no test key | QA |
| RQ-09 (fleet read) and RQ-10 / AD-29-04 (only employees with a department may search) | Francisco |
| AD-29-01 (no options route), AD-29-02 ("end before start" read as a duration below 1), AD-29-05 (V23) | PO; WW-30 for V23 |
| The fixes in shared code: [patch for WW-30](composition/README.md#fixes-in-code-that-ww-30-owns) | WW-30 |
| `/error` is denied, so technical failures of the other controllers reach the client as 403 | owner of security |
| Telemetry is read one vehicle at a time | owner of telemetry |
| The official SLO2 measurement | WW-84, QA |
| Jira text, Product Specification (SLO2 route, BR20) and ADR 0010 are behind the decisions | their owners |
| Migrations are renumbered before the merge (XD-20) | whoever merges second |

Known limits: the list and its alternatives come from two transactions, so a change between them can appear in one only. Alternatives have no time limit of their own (RQ-21), so under saturation empty searches get slower and are never cut short.

## 4. Text for the pull request

> **WW-29: search available vehicles by hub, type and time**
>
> An employee chooses hub, type, start and duration and sees the vehicles that a booking would accept, with battery. If there is none, the page gives the reason, the next free start and up to three other hubs. Search and booking use the same rules.
>
> Needs WW-30 and the pull requests it depends on. Until they are on main this branch does not compile alone; `specs/WW-29-availability-search/composition` builds the tree in which the checks ran.
>
> Please look first at `SearchAvailability`, `AvailabilityService` (also used by WW-30) and migration V23. Evidence: `specs/WW-29-availability-search/test-design/results`.
>
> **AI assistance:** Codex (GPT-6) wrote the first implementation. Claude Code (Opus 5.5) audited it, corrected what it found and wrote most of the present tests. No person has reviewed the result yet.
>
> 🤖 Generated with [Claude Code](https://claude.com/claude-code)

## 5. Sign-off

- **Author handoff:** prepared on 2026-12-16 by the agent; the author confirms it.
- **Independent review / QA verification:** pending (a human reviewer decides; never filled in by the author or an agent)
