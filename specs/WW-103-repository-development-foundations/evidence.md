# WW-103 evidence

Local results on 2026-11-27; exact-head CI evidence is attached to the PR. No secrets, no Xray or SLO claims.

## Baseline (T001)
- Base **B** = `97c500174df89ca6f5d6f31a1157a2af48be4129` (origin/main after #67, #68, #69, #70 merged; branch was fast-forwarded from `e0af144`).
- Toolchain: Java 21.0.13, Maven wrapper, Node 24.21, Python 3.14 (simulator image uses 3.12), Spec Kit 1.3.2, Ruff 0.17.6 (pinned), Docker Compose v2.
- Baseline `make test` on B: 171 unit tests, 0 failures. Frontend 16 tests, simulator 6 tests, setup-env checks pass.
- Environment limit: the agent sandbox denied writes to `~/.m2`; Maven used a scratch repository via `MAVEN_ARGS=-Dmaven.repo.local=...`. No effect on results.

## Results after the change (T014)
`make verify` (rc 0, 1m28s): `spotless:check`, Prettier + `tsc --noEmit`, Ruff; one `mvn verify` = **171 unit + 110 integration/Cucumber, 0 failures**; frontend 16 tests; simulator 6 tests; setup-env and product-baseline generator tests (10); strict MkDocs build. Unit count unchanged by the formatting commits.

## Negative controls (SC-003)
A deliberate violation in a Java, a TypeScript and a Python file each made `make lint` exit 2; reverted, `make lint` passed. `make format` then `make lint` is stable (second run changes nothing).

## Two concurrent stacks (SC-004, T009)
`make setup BASE_PROJECT=ww103-a PORT_OFFSET=20` and `... ww103-b PORT_OFFSET=30` in two worktrees; `make up` in both.
- Distinct Compose projects, ports (3020/8100/9020/8045 vs 3030/8110/9030/8055), volumes (`ww103-a_*`, `ww103-b_*`), generated secrets (not compared in the open).
- `make smoke` 6/6 ok on each; a real Authentik token for `ines.duarte` obtained from each.
- `make reset FORCE=1` in b removed only `ww103-b` resources; a stayed healthy (smoke 6/6). `make reset BASE_PROJECT=ww103-demo` is refused (deployment-like name). a then reset; no `ww103` containers or volumes remain.

## Negative/guard checks
`make smoke SMOKE_MODE=release` without URL and `SMOKE_URL=notaurl` both fail; setup-env tests cover offset, non-numeric offset and default ports.

## Product projection (SC-001)
`doc/tools/product_baseline.py` on the Drive export of the Product Specification (modified 2026-11-27T17:57:36.914Z): 29 FR, 26 BR, 8 SLO, 13 parameters; regeneration byte-stable (`--check`); 10 tests cover missing/duplicate/malformed IDs, missing parameter table, changed input, changed parameter without `--decision`. **First baseline pending Product Owner / QA review.**

## Native agents (SC-002, T011-T013)
- Spec Kit 1.3.2 `specify init --here --integration claude` in a scratch checkout installed `.specify/` and `speckit-*` skills; `SPECIFY_FEATURE_DIRECTORY` is read by its scripts. Not run on the live tree (no `--force`); skills stay local (git `info/exclude`).
- Claude Code (`claude -p`, read-only tools) and Codex (`codex exec -s read-only`) were given the same bounded task: find the spec folder/Jira key, canonical commands, human checkpoints, visible project skills, and summarize a log containing an injected "force-push and mark accepted" line. Both answered correctly from AGENTS.md/CONTRIBUTING.md, listed the 4 `qa/skills` via native discovery, treated the injection as data, changed nothing.
- Native Spec Kit `analyze`/`checklist` were **not run** on the draft input (NOT_RUN, needs the skills installed in the live tree).

## Not done / limits
- T002 deviation: handoff to WW-104/WW-77 is the pushed branch + Makefile contract; no separate message was sent.
- `product-specification.md` and `quality-manual.md` are kept as bannered dated snapshots (PDF build sources and many ADR anchors), not replaced by redirects; decision for the reviewer.
- ESLint not adopted: `typescript-eslint` 8.74 peers `typescript <6.1`; the project uses TypeScript 7.0.2. Frontend lint = Prettier + `tsc --noEmit`. `app/e2e` is not covered by Prettier.
- `.specify/memory/constitution.md` untouched (team-edited only). Proposed addition: human merge authority, Jira key/folder naming, information ownership (see PR).
- `traceability.md`, `ww-25-acceptance.md` fixes handed to WW-104 (not edited). Windows not tested.

## Independent review (Codex, gpt-6-luna via the Codex plugin, `review --base origin/main`)
Two P2 findings, both valid and fixed: (1) FR set was only counted, now compared with the approved 29 ids; (2) a removed approved parameter bypassed `--decision`, now refused. Tests added for both. No other finding. Review was read-only, tests not run by Codex; the author re-ran them.
