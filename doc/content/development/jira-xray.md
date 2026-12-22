# Jira and Xray linkage

Jira is the canonical backlog for the TQS course. Each story should have a Jira key, story points, iteration, Given/When/Then acceptance criteria and one or more Xray Tests. The GitHub issue mirrors the canonical story and detailed specification; it must not be mistaken for a Jira ticket. How issues are written is in [Writing Jira issues](#writing-jira-issues).

## Process

1. Create the Jira story (or link the existing Jira story) and add its key to the GitHub issue.
2. Rename development branches to `<JIRA-KEY>-short-description`; include the key in commits and PR title.
3. Create Xray Tests from accepted Gherkin scenarios and link them to the Jira story.
4. Run Cucumber and JUnit in CI and keep both reports as artifacts. JUnit is CI evidence only and is **never** imported into Xray (it creates new Tests). Xray receives only the Cucumber JSON of a successful `push` run on `main`, through `.github/workflows/xray-import.yml` (two read-only modes import nothing: `check-test-types` lists the Xray Test Type of each `@TEST_` key; `readback` lists the Test Runs of a Test Execution, by Test Type and status, and the Tests and Test Executions of a Test Plan, with the `@TEST_` keys missing from it), whose preflight (`.github/scripts/xray-preflight.py`) rejects any scenario that does not map to exactly one existing `@TEST_` key. The generated [traceability matrix and dashboard](../qa/traceability-matrix.md) (built from these tags by `.github/scripts/traceability-matrix.py`) shows story, criterion, Test, scenarios and result.
   Three steps are separate and each needs its own evidence (QA Manual §2.3, D07): the import succeeded; the Test Run outcomes were read back in Xray; the Tests belong to the iteration's Test Plan. The `readback` mode gives the evidence of the last two steps. Run [50884495924](https://github.com/Amorim3000/work-wheels/actions/runs/50884495924) (21 Dec) read back two things. First, WW-245 (the import of 18 Dec): 63 Test Runs, all PASSED, 30 of them on Tests of type Manual, so a Manual Test does receive Cucumber results. Second, the plans WW-129 and WW-130: 0 Tests and 0 Test Executions each. Plan membership is added in Xray (WW-294).
5. Record the Xray Test Execution links in the PR and QA Manual compliance matrix.

**Current status:** Jira `WW` is the live source for issue counts and status; this page deliberately does not repeat them, because they go stale. The original 15 stories and their linked Test issues are mapped in the [traceability matrix](traceability.md). Execution evidence exists only where a Xray Test Execution is linked there or in [WW-25 acceptance](../qa/ww-25-acceptance.md); a Test issue alone is a specification, not a result.

## Jira: keep the product backlog separate from QA

The WorkWheels Jira project (`WW`) is **team-managed** and uses its built-in Scrum board (board ID 1). Jira Stories and Xray Tests are different Jira work types, even when they cover the same use case. Do not merge or delete Tests to remove an apparent duplicate.

To make the default board easier to use, Jira Stories carry label `product-backlog` and Jira Test issues (including original WW-15) carry label `qa-test`. Tests also carry `domain-organization`, `domain-fleet`, `domain-booking` or `domain-maintenance` so they can be grouped by feature area. Story labels include `xray-linked` rather than the outdated `xray-planned`.

1. For product planning in Jira, open the board's **Filter** panel and filter by label `product-backlog`. Only feature Stories should be visible under this label.
2. For QA work, filter by label `qa-test` or use Xray's **Test Repository**; this yields the Test issue records.
3. To see Epics, tasks and bugs alongside Stories but exclude Xray work items, use Jira advanced issue search with the following JQL:

```jql
project = WW AND issuetype in (Epic, Story, Task, Bug) ORDER BY Rank ASC
```

For a test-only view:

```jql
project = WW AND issuetype in (Test, "Test Plan", "Test Execution", "Test Set", Precondition) ORDER BY Rank ASC
```

Both queries were checked against the live Jira project when written. The built-in team-managed board cannot currently be reconfigured through the available integration; the labels and searches provide separate usable views without removing test traceability.

## Writing Jira issues

Write issues so that a new issue looks like the existing ones and so that an agent can work from a Jira key alone (see `AGENTS.md`, "Where to start"). Examples to copy: **WW-30** (complex story), **WW-89** (simple story), **WW-76** (task), **WW-107** (decision list).

### Story

- **Title:** what the user can do, in a few words ("Book a vehicle", "End a trip at a hub").
- **Description:** one or two sentences on what we are building and why.
- **Acceptance criteria:** a short bullet list in Given/When/Then, with real numbers and edge cases ("Given a 120 min booking, when it is confirmed, then it is accepted; 121 min is refused"). Give each criterion a stable id (AC1, AC2, …) so specs, Tests and scenarios can refer to it.
- **Depends on:** a line with issue keys.
- **Out of scope:** only when it avoids confusion.

### Task

- **Title:** the job to do.
- **Description:** one or two sentences on the goal and why it matters, then a checklist of what "done" means.

### Bug

- **Title:** the symptom.
- **Description:** what happens; what should happen (link the requirement or acceptance criterion); steps to reproduce with environment and build SHA; the impact.

### Implementation details

A collapsed section at the end of every issue, as detailed as needed:

- Requirements and rules (FR/BR/UC/SLO ids), MoSCoW priority, suggested estimate if not yet agreed.
- Links to the Product Specification and QA Manual sections, and to ADRs.
- Existing code to reuse (paths), design constraints, module contracts.
- Edge cases and invariants.
- **Provenance** of every rule or decision listed: official requirement (Product Specification / QA Manual), Product Owner decision, reviewer decision, engineering recommendation, or **pending**, with who owns it. A link to the versioned spec that records this is enough. Agents treat anything not marked as decided as a proposal, never as a requirement.
- Tests: Xray Test keys per criterion, tags, test levels and techniques.
- Branch name and the evidence Done needs.
- Open decisions that must not be taken alone.
- For bugs: logs, CI run links, suspected area, and the regression test to add (it must fail before the fix).

### Keep out of the description

Status, priority, assignee, sprint and story points. They live in the Jira fields.

Suggested estimates stay in Implementation details, with the label `estimate-suggested`, until Planning Poker sets the Story Points field.

### Writing through the Jira API or MCP

The collapsed section is a Jira expand block:

```html
<details><summary>Implementation details</summary>…</details>
```

- The API/MCP returns the block in full. When the body contains an expand or panel, the description comes back as HTML even if markdown is requested, and JQL text search finds words inside it (checked on WW-30 on 29 Nov).
- **Always write descriptions back as HTML (`contentFormat: html`).** Writing markdown drops the expand block.

## QA model for later implementation

- **Epic**: functional area, not a test case.
- **Story**: user-visible goal and observable acceptance criteria, under exactly one relevant Epic.
- **Xray Test**: one acceptance criterion, with explicit input, steps and expected result. A criterion may need several scenarios (or outline examples) under the same `@TEST_` key; the preflight aggregates them, and any failing scenario fails the Test. The current AT-US01–AT-US15 issue records are preliminary scenario collections (not executed yet); split them into atomic Tests as actual test implementations are written, without deleting source coverage.
- **Test Repository**: group Tests by functional area; avoid multiplying Test Set issues unnecessarily.
- **Test Plan**: scoped subset of Tests for an iteration, milestone or release. **Test Execution**: evidence of running them; link actual pass/fail results and CI artifacts before reporting coverage.

The original [PR #4](https://github.com/Amorim3000/work-wheels/pull/4) was closed without merge after its content was consolidated and credited in PR #21.
