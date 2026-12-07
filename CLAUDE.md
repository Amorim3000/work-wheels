@AGENTS.md

# Claude Code

- Commands and Definition of Done: [CONTRIBUTING.md](CONTRIBUTING.md). Do not repeat rules from `AGENTS.md`.
- Spec Kit skills (`/speckit-*`) are local to each checkout; the feature is selected with `SPECIFY_FEATURE_DIRECTORY`.
- Create worktrees with `git worktree add` as in the [workspace guide](doc/content/development/workspace.md), not `claude -w` (it nests them inside the checkout).
- Skills catalogue and handoff format: [qa/README.md](qa/README.md), [qa/handoff-contract.md](qa/handoff-contract.md).
