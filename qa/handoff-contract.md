# Handoff contract

What the author (developer or agent) gives the reviewer. Facts only: no secret, and no approval or result that was not actually obtained. Rules and commands: [AGENTS.md](../AGENTS.md), [CONTRIBUTING.md](../CONTRIBUTING.md#definition-of-done).

## 1. Input and scope
- **Jira key / branch / PR / exact head SHA:**
- **Approved input** (spec folder, product baseline revision, Jira version read): 
- **Author / agent and tool versions:**
- **Changed scope** (paths or areas) and what was deliberately left out:

## 2. Verification (commands exactly as run, with results)
- [ ] `make verify`, or the targets that apply: `make test`, `make integration`, `make frontend-build`, `make docs-build`
- [ ] Negative controls where a check was added (a violation that must fail)
- Result per command: PASS / FAIL / NOT_RUN with the reason; counts where relevant; report paths or CI run link.

## 3. Evidence, risks and decisions
- Evidence links (CI run and attempt, reports, logs). Real executions only.
- Risks and known limits; open decisions with the owner who must decide.
- AI assistance: tool, what it did, how its output was independently reviewed.

## 4. Sign-off
- **Author handoff:** completed on <date> at <SHA>
- **Independent review / QA verification:** pending (a human reviewer decides; never filled in by the author or an agent)
