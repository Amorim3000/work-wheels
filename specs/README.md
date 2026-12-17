# Specifications

One folder per Jira story, named `<WW-KEY>-short-slug/`, holding Spec Kit's `spec.md`, `plan.md` and `tasks.md`. The Jira key comes from the user and is never guessed. Jira owns story scope and status; the spec records the approved input, the plan and the evidence.

Select the feature per worktree with `SPECIFY_FEATURE_DIRECTORY=specs/<WW-KEY>-slug`. Do not commit a global active-feature pointer. Workflow and limits: [AGENTS.md](../AGENTS.md).

| Folder | Content |
| --- | --- |
| [`WW-74-fail-closed-ci/`](WW-74-fail-closed-ci/spec.md) | Fail-closed CI (historical) |
| [`WW-103-repository-development-foundations/`](WW-103-repository-development-foundations/spec.md) | Repository and development foundations (spec, plan, tasks, evidence) |
| `WW-77-delivery-seed/` | Delivery seed (owned by WW-77; linked here when merged) |
| [`WW-85-domain-registration/`](WW-85-domain-registration/spec.md) | Registration by invitation, sign-in, role-based access and session limits (domain registration out of the MVP) |
| [`WW-116-maintenance-tickets/`](WW-116-maintenance-tickets/spec.md) | Open and assign maintenance tickets (spec, plan, tasks; draft) |
| [`WW-26-operator-dashboard/`](WW-26-operator-dashboard/spec.md) | Fleet operator dashboard (spec, plan, tasks, evidence; draft) |
