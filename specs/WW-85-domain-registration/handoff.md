> Status: **In implementation** (2026-12-16). PO decisions of 2026-12-14 are applied: [decisions.md](decisions.md). Go-ahead: the PO's statement recorded there, not a formal review. Independent human review and QA verification: pending.

# Handoff: WW-85 for an implementation session

## Where

Branch `WW-85-domain-registration` (own worktree), base origin/main 20e7711. Feature dir `specs/WW-85-domain-registration/`; select with `SPECIFY_FEATURE_DIRECTORY=specs/WW-85-domain-registration`. The directory was created by hand: `create-new-feature.sh --dry-run` would name it `085-domain-registration` and a branch `085-...`, which does not match the Jira-key naming rule.

## Dependency refs (all open PRs, nothing approved; read 2026-12-13)

| Ref | SHA | PR | Provides |
| --- | --- | --- | --- |
| origin/main | 20e7711 | | V1 to V8, invitations, BFF, role gate |
| WW-86-account-foundation | 1d4ea45 | #120 | V15 `account` |
| WW-22-departments | 517a430 | #110 | V16 RLS identity tables, V17 invariants |
| WW-86-account-admin | c4700fc | #112 | V18, deactivation, 8 h session age, `BusinessRoleAuthority` |
| WW-91-integration-base | 4518f49 | #121 | composition of the above plus WW-105/23/117 and PR #79 head 10f0211 |
| WW-153-consolidated-review-decisions | c1d6ae5 | #102 | XD-nn register |
| WW-107-open-product-decisions-for-i-4 | a1670bd | #80 | D-xx / P-x records and ADR 0019/0020 (unmerged) |

Sibling specs (branches `WW-30-booking`, `WW-87-start-use`, `WW-29-availability-search`, `WW-31-modify-cancel`, `WW-88-end-use`, path `specs/<branch>/` in each worktree): WW-30 `contracts/required-api-additions.md` A5 (`AccountGuard`) is consumed, not implemented here; WW-87 shares the 429 limiter component (first to merge builds it in `api`).

Migration number: first free on the composed tree is V22 (WW-33 reaches V21); re-check at rebase; the migration is named "organization e-mail domains and invitation source".

## Doc map

spec.md (what, rules, pending decisions) · plan.md (design, locks, order) · research.md (options) · data-model.md · contracts/ (4 files) · test-strategy.md (matrix) · traceability.md (matches `test-design/oracle-matrix.md`) · review-questions.md · quickstart.md · tasks.md · checklists/requirements.md · `test-design/` (written by an independent agent; designed only, README lists the changes after the cross-story review and the oracles that need re-approval).

## Approvals required before code

1. Checkpoint 1 (QA Manual §2.3): the Product Owner approves `spec.md` and `plan.md`; QA approves the test oracles. The AI author, the story assignee approving their own proposals, and the co-preparing developer do not count as approval. Who the independent PO is: pending.
2. PO answers W85-Q1 to Q5 (domain rules). Without them, only the matrix and AC5 work may start.
3. W85-Q9 (AC5 meaning), W85-Q11 (status on `/invitations`), W85-Q16 (409 leaks), W85-Q17 (proof of domain control), W85-Q18 (oracles needing a human answer).
4. Independent security review of the public registration route (CSRF exemption, neutral answer, throttle).
5. Team ADR 0014 amendment (W85-Q12) before merging the domain path.

## Position in the implementation order

Independent of the booking family. The matrix tests (tasks T004 to T012) can start now and touch no production file. AC5 needs WW-86's `isDeactivated` contract. Domain registration comes last, Proposed and off by default (`work-wheels.registration.enabled=false`). Migration order: WW-30 `booking`, then WW-87 trip and ledger, WW-85's own migration (organization e-mail domains and invitation source) independent; numbers taken at rebase (first free V22 today).

## Known risks

Public mail route (constant-work queue, abuse limits and proxy source key to agree with Nuno; queued items lost on restart); no proof that an allocated domain belongs to the client; shared files with #110/#112/#120; JDK IDNA 2003; former employees keep access (no re-check of the domain); in-memory session store; Jira estimate 3 is likely too small for the full scope (not agreed, Jira text).

## Checks to run

`make test`, `make integration`, `make frontend-build`, `make verify`; `make docs-build` for documentation (strict build run once on a preparation worktree: exit 0; the CI job MkDocs strict runs on the PR).

## AI assistance and sign-off

This package was written by an AI agent (tool and model: to be filled in by the human who ran it, not guessed here) and its test design by a second, independent agent session. Independent review: pending. Sign-off: pending, never filled in by the author or an agent. `specs/README.md` is not edited here: a row for this folder is added when the package is merged.

## Limits of the author

All code claims were checked with `git show` and `git grep` at the refs above; no test was run, no Authentik behaviour was exercised (in particular whether `AuthentikClient.userExists` finds disabled users was not verified), the Product Specification was read from a local copy of the live document, Jira WW-85 was read on 2026-12-13, and the reverse-proxy rate limiting (ADR 0015) was not read.

## Documents omitted or merged

`contracts/` has no separate OpenAPI file: the REST contract is in `registration-api.md`. No `diagrams/` folder: two Mermaid diagrams are in spec.md and data-model.md.

## Not done in this phase

No code, no migration, no test, no Jira edit, no ADR edit, no Xray key created, no `/speckit-implement`; test-design scenarios are designed only, not implemented or executed; no approval by anyone.
