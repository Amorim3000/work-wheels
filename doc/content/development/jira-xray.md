# Jira and Xray linkage

Jira is the canonical backlog for the TQS course. Each story should have a Jira key, story points, iteration, Given/When/Then acceptance criteria and one or more Xray Tests. The GitHub issue mirrors the canonical story and detailed specification; it must not be mistaken for a Jira ticket.

## Process

1. Create the Jira story (or link the existing Jira story) and add its key to the GitHub issue.
2. Rename development branches to `<JIRA-KEY>-short-description`; include the key in commits and PR title.
3. Create Xray Tests from accepted Gherkin scenarios and link them to the Jira story.
4. Run Cucumber and JUnit, retaining results as CI artifacts; after securing the Xray import credentials, upload test execution evidence to Xray.
5. Record the Xray Test Execution links in the PR and QA Manual compliance matrix.

**Current status:** Jira `WW` is accessible. Fifteen stories are created or updated, with 15 new linked Test issue records. See the [traceability matrix](traceability.md). No actual Xray test runs or JUnit imports have been validated.
