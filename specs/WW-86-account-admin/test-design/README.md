# WW-86 test design (independent agent, 2026-12-11)

These tests were designed from the requirements by an agent that did not write the spec, before any implementation exists. Nothing has run, and nothing is approved. No requirement was changed; anything unclear is recorded under findings below.

| File | What it holds |
| --- | --- |
| [WW-86.feature](WW-86.feature) | 39 Gherkin scenarios (85 after outline expansion): AC1 6, AC2 13, AC3 10, AC4 4, AC5 3, AC6 3 |
| [concurrency-and-isolation.md](concurrency-and-isolation.md) | 12 concurrency cases (C-86-01..12), 7 isolation cases (I-86-01..07), 11 UI/E2E checks (E-86-01..11) |
| [../traceability.md](../traceability.md) | Section "Test design 2026-12-11": AC → scenarios → proposed Xray Test |

The feature file was parsed with the official Gherkin parser (`io.cucumber:gherkin` 42.0.1). It has no parse errors, and every pickle has exactly one `@TEST_` and one `@REQ_` tag.

## Tags

- `@REQ_WW-86` on the feature. On every scenario: `@TEST_pending` and its AC id; `@FR-012` marks the identity-provider synchronization scenarios as well.
- `@pending_po` marks items that wait for the PO: XD-15a (last client manager), XD-15b (open-window booking), FR-026 (`LAST_ROLE`) and AC6, which Jira says is "to be confirmed at refinement". These scenarios assert the official rule. The proposal's oracle is written as Gherkin in a comment above each one.
- `@depends_<x>` (WW-30, WW-31, WW-87, WW-88, DEC-09) marks scenarios that cannot run before that dependency exists.
- `@e2e` marks scenarios that run in Playwright, not Cucumber.
- When these scenarios are moved under `app/`, they also need `@wip` until the story is implemented.

## Derivation sources

- `spec.md` (Jira AC1–AC6 as quoted; D-10, WW86-D01..D10, WW86-E01..E08, D-WW22-02; FR-001..FR-051; edge cases; SC-001..SC-009), `contracts/admin-accounts.md`, `data-model.md` (status table and transitions), `test-strategy.md` (scenario list and boundary values, followed and extended), `traceability.md`.
- WW-22 `contracts/departments-api.md`, the one place where the shared refusal codes are defined.
- Register `review-decisions-i4.md`: XD-14, XD-15a/b/d, XD-16, XD-17, XD-18; the PR #108 answers (multi-role FLEET_MANAGER + ADMIN fixture, refresh on focus, navigation and accessibility conventions).
- ADR 0014 (separate roles; ADMIN grants nothing else), ADR 0016 (Problem Details, `workwheels_app` without BYPASSRLS), ADR 0018. WW-117 `contracts/technical-metrics-api.md` for `platformHealth`.
- Style: the existing `vehicle-registration.feature`, `authorization.spec.ts` (personas, `/api/v1/demo/*` probes), `login.spec.ts` (a seeded inactive user cannot sign in).
- `.claude/skills/invariant-testing`, `.claude/skills/qa-review`.

## Findings (ambiguous, contradictory or not testable as written)

| Id | Where | Finding | How the design handles it |
| --- | --- | --- | --- |
| F-86-01 | `spec.md:105` (Jira AC5) vs `spec.md:169` (FR-040) | AC5 refuses "an active account **in the organization**". FR-040 refuses any account, in any status and any organization, plus pending invitations. The code is already broader than the AC (recorded as Q5). | The official AC case is a scenario of its own. The broader cases are a separate outline under AC5, labelled WW86-E06. |
| F-86-02 | `spec.md:84` | "No authority (401/403 as for an unprovisioned identity)" leaves the expected status open, and `test-strategy.md:25` says "next request 403" for bearer only. | The oracle is relative: the same status and code that a control identity with no membership gets on the same request, and never 2xx. |
| F-86-03 | `spec.md:163` (FR-030) vs WW-117 `contracts/technical-metrics-api.md` (FLEET_MANAGER and CLIENT_MANAGER allowed) | FR-030 lists the "platform health page" among operations that "MUST return 403" to non-admins. That page is a frontend route; its data comes from the WW-117 endpoint, which fleet managers and client managers may call. A 403 is therefore possible only at UI level ("Access denied"), not at API level. | E-86-06 checks the UI refusal. No API 403 is asserted for the WW-117 endpoint. |
| F-86-04 | `spec.md:155` (FR-022), `contracts/admin-accounts.md:85-86` | No refusal code is defined for a role change that would move an account to another organization (admin grants `FLEET_MANAGER` to a client employee; fleet manager grants `CLIENT_MANAGER` to a technician). | The scenario asserts "refused with a 4xx, nothing changed, organization unchanged". Open question below. |
| F-86-05 | `test-strategy.md:33` vs `contracts/admin-accounts.md:9` | **Contradiction.** The test strategy expects "Client Manager of B gets 404 on A's accounts", but every admin route refuses a client manager with `403 ACCESS_DENIED` at the route gate, before any lookup. | I-86-01 expects 403 for both a foreign and an unknown subject, with equal bodies. The 404 belongs to WW-22's endpoint. |
| F-86-06 | `contracts/admin-accounts.md:36` vs `:65` | An unknown subject is `404 ACCOUNT_NOT_FOUND` on deactivation but `404 MEMBER_NOT_FOUND` on role change. `ACCOUNT_NOT_FOUND` is not among the XD-14 resource codes. This is not a contradiction, but it is an inconsistency for clients. | Each scenario follows its endpoint's contract. |
| F-86-07 | `contracts/admin-accounts.md:50` | The body "must not" contain `departmentId`, an organization or roles the actor does not manage. Unmanaged roles are a policy refusal (403), but the outcome for an extra `departmentId` or `organizationId` field (ignored, or 422?) is not stated. | Not tested. Open question below. |
| F-86-08 | `app/e2e/package.json` | No axe dependency exists in the E2E project, but WW86-D10 and PR #108 require axe scans. | E-86-09 assumes `@axe-core/playwright` is added. |
| F-86-09 | `contracts/admin-accounts.md:11` | The `query`, `status` and `page` parameters have no defined semantics (match on what, which status values, page size). | Only an organization filter is used, as a fixture helper (AC1 "no per-row call" scenario), and E-86-02 does a basic e-mail search. Open question below. |
| F-86-10 | `traceability.md:10-13` vs the Xray convention in the register (PR #104) | AC2 was split into three proposed Tests (AC2a/b/c) plus AC2d; the agreed convention is one Test per criterion, with several scenarios under one key. | The new section proposes one AT-US17-AC2. QA decides; the older rows were kept. |
| F-86-11 | `spec.md:228` | Authentik behaviour (disable blocks sign-in, service-account permission, API shape) is not validated on 2026.11 (PR #96). | E-86-03 runs against the real Authentik of the E2E stack; Cucumber uses a WireMock stub whose request shape must be confirmed then (Q13). |
| F-86-12 | `spec.md:143` (FR-012), `data-model.md:22-25` | "Retried automatically" has no maximum delay or backoff limit, so "within the retry period" has no number. | The test needs a configured upper bound for the test profile. Open question below. |
| F-86-13 | `spec.md:82-84` vs `spec.md:228`, ADR 0014 | "Can no longer sign in" is owned on the sign-in side by WW-85 (`spec.md:185`). WW-86 can show only the disable call and the end-to-end refusal. | Cucumber asserts the disable call; Playwright asserts the refusal (E-86-03). |

## Genuine open questions

1. Which code does a role change that would cross organizations return (F-86-04): `403 TARGET_NOT_ALLOWED`, or a 409?
2. Is an extra `departmentId` or `organizationId` in the role-change body ignored, or a `422` (F-86-07)?
3. What do `query`, `status` and `page` mean on the admin list (F-86-09)?
4. What is the longest time before an Authentik retry, so that "synchronization pending → done" can be asserted with a deadline (F-86-12)?
5. One Xray Test per AC, or keep the AC2a/b/c split (F-86-10)?
6. Should the two "unknown subject" codes be aligned (F-86-06)?

## What waits for dependencies

| Dependency | Tests that wait |
| --- | --- |
| WW-22 shared role-change service and last-client-manager guard | AC3 role-change scenarios, the `@pending_po` last-client-manager scenarios, C-86-04..06, C-86-09 |
| WW-85 profile data (Q16) | name and e-mail in the admin list |
| DEC-09 / XD-15d (ADR 0014 amendment, team) | "An added role applies from the next request", the addition half of C-86-07 |
| WW-30 / WW-31 (booking, cancellation in the caller's transaction) | the bookings scenarios of AC2, the no-cancellation scenario of AC3, C-86-02, C-86-03 with n > 0 |
| WW-87 / WW-88 (active trip, deposit `PENDING`, trip end) | the active-trip and pending-deposit scenarios, C-86-01, E-86-04 |
| PO: XD-15a, XD-15b, FR-026, AC6 confirmation | the `@pending_po` oracles switch to the proposal if accepted |
| WW-117 endpoint, `platformHealth`, panel | AC6, E-86-07 |
| Authentik service-account permission (Q13, PR #96) | E-86-03 real disable; the WireMock request shape |
| PR #108 conventions and axe dependency | E-86-08..11 |
