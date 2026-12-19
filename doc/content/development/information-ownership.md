# Information ownership

Each class of information has one owner. Everything else links to it; nothing is copied as a second source.

| Information | Authority (edit here) | Projection or link elsewhere |
| --- | --- | --- |
| Product requirements: FR, BR, SLO, approved parameters | Product Specification (Google Doc, Product Owner) | [Product baseline](../requirements/product-baseline.md), generated and one-way. [Product specification v1](../requirements/product-specification.md) is a dated snapshot |
| QA policy and practices | [QA Manual (Google Doc)](https://docs.google.com/document/d/1pk6avKXwXixY2oFsnq31O88akmcvGH-KMkrFohSYmrk/edit) | [Quality manual v2](../qa/quality-manual-v2.md) (19 Dec) and [v1](../qa/quality-manual.md), dated snapshots; [QA index](../qa/index.md) |
| Story scope, acceptance criteria, status | Jira (WW project) | [User stories](../requirements/user-stories/index.md) are historical story inputs, not current acceptance criteria |
| Test mapping and execution evidence | Xray (owned by WW-104) | [Traceability](traceability.md), [Jira and Xray](jira-xray.md) |
| Architecture decisions | ADRs in `architecture/decisions/` (never rewritten, superseded by a new ADR) | [Components](../architecture/components.md), [implementation gaps](../architecture/implementation-gaps.md) |
| What is implemented today | Source and tests; then [implementation gaps](../architecture/implementation-gaps.md) | README "Current progress" |
| Technical contracts | [Telemetry contract](../architecture/telemetry-contract.md), [vehicle contract](../requirements/vehicle-contract.md), OpenAPI | |
| Commands, standards, contribution rules | `Makefile`, `CONTRIBUTING.md` | `AGENTS.md` and `CLAUDE.md` point to them |
| Local workspace layout, worktrees, local files | [Local workspace and worktrees](workspace.md) | `CONTRIBUTING.md`, `AGENTS.md` and `CLAUDE.md` link to it |
| Agent rules and handoff | `AGENTS.md`, `qa/handoff-contract.md` | `CLAUDE.md` imports `AGENTS.md` |
| Specification-time principles | `.specify/memory/constitution.md` (team-edited) | |
| CI, quality gate, release evidence | Workflows and [CI docs](ci.md) | |

## Rules

- A discrepancy is resolved by the owner. Never edit a requirement to match the implementation; record the source and the owner and ask.
- Historical PDFs (`docs/`) and ADRs are preserved. The PDFs are dated checkpoints and are never edited by hand.
- Source of truth on what exists: code and tests. Documents describe intent; check the code before claiming a capability.
