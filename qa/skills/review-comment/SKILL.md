---
name: review-comment
description: Write pull request review comments for Work Wheels in the team's two-part format (a plain summary for people, then a detailed brief for their AI agents), following the review rules of the QA manual, AI log and branch ruleset. Use when asked to write, draft or post a review comment or review findings on a PR.
---

# Review comment

## Purpose
Turn each review finding into one comment that two readers can use:
1. **Colleagues (humans):** they read only Part 1 and must understand the problem in under a minute.
2. **Their AI agents:** a colleague pastes the comment into Claude/Codex and asks about it, so Part 2 must hold everything an agent needs to verify and fix the problem without re-doing the review.

Write every comment in English (the language of the repository, the AI log and earlier review comments), using plain words in Part 1.

## Rules (from the repository; read the sources if in doubt)
- `doc/content/qa/quality-manual.md` §3.2 and §6.1: review the PR diff against the checklist: Jira scope, ADRs respected, acceptance criteria independently testable, tests added, no secret or cross-tenant leak, CI green on the final SHA, AI use declared. Every claim needs a link or a command that produced it.
- `doc/content/development/branch-ruleset.md`: an AI review is **advisory**. It never approves, requests changes as a gate, merges or resolves conversations. Only a human approval counts.
- `doc/content/qa/ai-log.md`: every significant finding gets a row `| ID | Source | Finding | Verification | Class | Human decision |`. The class is what you verified (`true`, `false positive`, `possible flake, open`, `open decision, not a defect`). **Human decision is always `pending`**: only a person fills it in.
- Never invent results. When you did not run something, write `NOT_RUN` and the reason. Do not present a guess as a verified fact: mark it as `unverified`.
- No secrets, tokens, personal data or real tenant data in a comment, not even in a log excerpt.

## Before writing
1. Pin the exact PR head SHA (`gh pr view <n> --json headRefOid`). Every file/line reference is at this SHA.
2. Verify each finding yourself: read the code around it, run the test or command when you can, and look for the test that should catch it. Drop findings you cannot support; a false positive costs a colleague's time.
3. One finding per comment. Put it inline on the line when the problem has a location; otherwise use a general PR comment.

## Format
Write the comment in exactly this structure:

```markdown
**[<severity>] <one-line title in plain words>**

<Part 1: for people, 2–5 short sentences.>

<details>
<summary>Details for AI agents (context, evidence, suggested fix)</summary>

<Part 2>

</details>

<sub>AI-assisted review (<tool and model>): advisory, not an approval. Disposition pending a human.</sub>
```

`<severity>`: `blocker` (wrong behaviour, data leak, security or broken acceptance criterion), `should-fix` (real defect with limited impact, missing failure-path test), `nit` (style, naming, clarity), `question` (cannot decide without the author).

### Part 1: for people
- Say **what is wrong**, **why it matters** (what a user or the team would see) and **what to do**, in that order.
- Plain, everyday words, as if explaining to a first-year student. Use a technical term only when there is no simpler way to say it, and explain it in a few words the first time (e.g. "tenant isolation (one organisation must never see another's data)").
- No code blocks, stack traces or long paths: at most one file name.
- If you are not sure, say so here ("I think…, please confirm").

### Part 2: for AI agents
Be complete and precise; length is fine here. Use these headings, leaving none out (write `n/a` when one does not apply):

- **Location:** `path/to/File.java:line` at `<SHA>`, plus the symbol (class/method).
- **Rule or requirement broken:** the exact source: ADR number, FR/BR/SLO id from `product-baseline.md`, acceptance criterion (Given/When/Then), `AGENTS.md`/`CONTRIBUTING.md` rule, or invariant (domain purity, tenant isolation, valid states, idempotency).
- **What happens now:** the concrete failure scenario: inputs or state → wrong output, crash or leak.
- **Evidence:** what you actually did and saw: commands exactly as run with their result, code read, test output, CI/Sonar links. Label each item `verified`, `unverified` or `NOT_RUN (<reason>)`.
- **Why the current tests do not catch it:** the missing or weak test, by name.
- **Suggested fix:** the smallest change that fixes it, and the test that would fail before and pass after (a negative control). Never suggest weakening or deleting a test.
- **Risks and open questions:** side effects of the fix, decisions that belong to a person (PO, author, reviewer).
- **AI log row:** the ready-to-paste row for `doc/content/qa/ai-log.md`, with `Human decision` set to `pending`.

## Example
The finding below is invented to show the format; it does not describe the current code.

```markdown
**[blocker] Client managers can see vehicles of other organisations**

When a client manager asks for one vehicle by its id, the app does not check that the vehicle belongs to their organisation. So someone from Hospital da Ria could open a Universidade de Aveiro bike just by guessing its id. The list screen is fine; only the "open one vehicle" call is affected. Suggest adding the organisation check and a test with two organisations.

<details>
<summary>Details for AI agents (context, evidence, suggested fix)</summary>

- **Location:** `app/backend/src/main/java/pt/ua/workwheels/fleet/adapter/web/VehicleController.java:88` at `abc1234`, `VehicleController#get`.
- **Rule or requirement broken:** ADR 0002 (multi-tenancy), ADR 0016 (tenant isolation); invariant "tenant isolation".
- **What happens now:** membership `CLIENT_MANAGER` of org A, `GET /api/v1/vehicles/{id-of-org-B-vehicle}` → `200` with the vehicle body; expected `404` problem+json.
- **Evidence:** verified: read `VehicleController#get`, it calls `findById` without the caller's scope. NOT_RUN: `make integration` (no Docker in this session).
- **Why the current tests do not catch it:** `TenantIsolationIT` covers the list endpoint only.
- **Suggested fix:** resolve through the tenant-scoped query used by the list; add an `*IT` case with two synthetic organisations asserting `404`.
- **Risks and open questions:** whether `404` or `403` is the agreed answer (ADR 0016 says …; confirm with the author).
- **AI log row:** `| F-xx | Claude Code (<model>), PR #NN | Single-vehicle read ignores tenant scope | Code read at abc1234; integration NOT_RUN | true | pending |`

</details>

<sub>AI-assisted review (Claude Code, <model>): advisory, not an approval. Disposition pending a human.</sub>
```

## After writing
- Show the comments to the user before posting. Post to GitHub only when the user explicitly says so; posting is visible to the whole team.
- Do not edit `ai-log.md` unless the task says so; hand the rows to the user instead.
- Never approve the PR, never choose "Request changes" as a gate, never resolve a conversation.
