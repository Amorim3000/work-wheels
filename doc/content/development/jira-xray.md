# Jira and Xray linkage

Jira is the canonical backlog for the TQS course. Each story should have a Jira key, story points, iteration, Given/When/Then acceptance criteria and one or more Xray Tests. The GitHub issue mirrors the canonical story and detailed specification; it must not be mistaken for a Jira ticket.

## Process

1. Create the Jira story (or link the existing Jira story) and add its key to the GitHub issue.
2. Rename development branches to `<JIRA-KEY>-short-description`; include the key in commits and PR title.
3. Create Xray Tests from accepted Gherkin scenarios and link them to the Jira story.
4. Run Cucumber and JUnit, retaining results as CI artifacts; after securing the Xray import credentials, upload test execution evidence to Xray.
5. Record the Xray Test Execution links in the PR and QA Manual compliance matrix.

**Current status:** Jira `WW` is accessible. Fifteen stories are created or updated, with 15 new linked Test issue records. See the [traceability matrix](traceability.md). No actual Xray test runs or JUnit imports have been validated.

## Jira: keep the product backlog separate from QA

The WorkWheels Jira project (`WW`) is **team-managed** and uses its built-in Scrum board (board ID 1). Jira Stories and Xray Tests are different Jira work types, even when they cover the same use case. Do not merge or delete Tests to remove an apparent duplicate.

To make the default board easier to use, all 15 Jira Stories carry label `product-backlog`; all 16 Jira Test issues (including original WW-15) carry label `qa-test`. Tests also carry `domain-organization`, `domain-fleet`, `domain-booking` or `domain-maintenance` so they can be grouped by feature area. Story labels include `xray-linked` rather than the outdated `xray-planned`.

1. For product planning in Jira, open the board's **Filter** panel and filter by label `product-backlog`. Only the 15 feature Stories should be visible under this label.
2. For QA work, filter by label `qa-test` or use Xray's **Test Repository**; this yields 16 Test issue records, one preexisting and 15 newly specified.
3. To see Epics, tasks and bugs alongside Stories but exclude Xray work items, use Jira advanced issue search with the following JQL:

```jql
project = WW AND issuetype in (Epic, Story, Task, Bug) ORDER BY Rank ASC
```

For a test-only view:

```jql
project = WW AND issuetype in (Test, "Test Plan", "Test Execution", "Test Set", Precondition) ORDER BY Rank ASC
```

Both queries were checked against the live Jira project. The built-in team-managed board cannot currently be reconfigured through the available integration; the labels and searches provide separate usable views without removing test traceability.

## QA model for later implementation

- **Epic**: functional area, not a test case.
- **Story**: user-visible goal and observable acceptance criteria, under exactly one relevant Epic.
- **Xray Test**: one independently executable scenario with explicit input, steps and expected result. The current AT-US01–AT-US15 issue records are preliminary scenario collections (not executed yet); split them into atomic Tests as actual test implementations are written, without deleting source coverage.
- **Test Repository**: group Tests by functional area; avoid multiplying Test Set issues unnecessarily.
- **Test Plan**: scoped subset of Tests for an iteration, milestone or release. **Test Execution**: evidence of running them; link actual pass/fail results and CI artifacts before reporting coverage.

The original [PR #4](https://github.com/Amorim3000/work-wheels/pull/4) was closed without merge after its content was consolidated and credited in PR #21.
