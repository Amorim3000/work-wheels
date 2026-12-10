# Quality assurance: handoff, AI evidence and skills

- [`handoff-contract.md`](handoff-contract.md): what a developer or agent gives the reviewer.
- [`ai-log-template.md`](ai-log-template.md): record of AI sessions (owned by WW-104's evidence work).
- `skills/<name>/SKILL.md`: project skills, discovered natively (symlinked from `.claude/skills/` and `.agents/skills/`, so Claude Code and Codex load the same source).
- Rules, commands and the Definition of Done are not repeated here: [AGENTS.md](../AGENTS.md), [CONTRIBUTING.md](../CONTRIBUTING.md).

## Capability catalogue

| Capability | Purpose | Origin / version | Scope and permissions | Validation |
| --- | --- | --- | --- | --- |
| Spec Kit `/speckit-*` | Spec-driven workflow: specify, clarify, plan, tasks, analyze, implement | [github/spec-kit](https://github.com/github/spec-kit) 1.3.2, installed locally with `specify init --here --integration claude\|codex` (not committed) | Reads/writes only the selected `specs/<WW-KEY>-slug/` | `specify` scripts honour `SPECIFY_FEATURE_DIRECTORY` (checked in a scratch checkout) |
| Superpowers | Process skills (TDD, debugging, verification, worktrees) | Claude Code plugin, installed per user; not vendored | Per-session; use the skill that fits the task | Listed in the agent session |
| `qa-review`, `review-comment`, `exploratory-testing`, `invariant-testing`, `failure-triage` | Project QA skills (`review-comment`: two-part PR review comments, a plain summary for people and a detailed brief for AI agents) | This repository, `qa/skills/` | Read-only analysis; edits only when the task says so | Discovered natively by both agents (see the WW-103 evidence) |
| MCP servers (Jira, GitHub, Sonar, docs) | External context | Per user; none is configured in the repository | Least privilege: read-only unless the user authorises a write; no secrets in Git | Unavailable server: report NOT_RUN, continue locally |

Only load a skill when the task needs it. An unavailable tool is reported, never replaced by invented results.
