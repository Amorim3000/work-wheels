# Quality strategy and evidence register

Evidence is required for compliance with TQS 2026/27. A test specification, a workflow YAML file, an accepted ADR and an executed test are **four distinct things**.

## Current verification summary

- Jira `WW` contains four Epics, 15 feature Stories and linked acceptance Test issue records. [Requirement-to-test matrix](../development/traceability.md).
- Xray issue type and Jira `tests` links were checked. The Tests are **not executed**, and no Xray Test Plan or real Test Execution is yet verified.
- CI has previously passed for the skeleton ([example successful run](https://github.com/Amorim3000/work-wheels/actions/runs/43895351404)); review the latest PR execution independently before merging.
- Seven architecture decisions are Accepted in [the merged architecture](../architecture/decisions/index.md). The [implementation gap register](../architecture/implementation-gaps.md) is explicit about missing modules.

## TQS practice matrix

The 34-practice matrix (PM, T, Q, D, AI) with level, status, evidence, owner and missing work is section 1 of the [quality manual v2](quality-manual-v2.md) (19 December; the [v1 snapshot](quality-manual.md) keeps the November matrix). Unresolved items are in the [gap register](gap-register.md); stories and Tests are reviewed in the [story and Test review](story-review.md); AI use and review dispositions are in the [AI review log](ai-log.md).

Do not mark any requirement complete without a link to a real check, Xray execution, PR review, report or deployed environment. Submission PDF files live in [`docs/`](https://github.com/Amorim3000/work-wheels/tree/main/docs) **after they are created**.
