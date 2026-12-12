# WW-22 test design (independent agent, 2026-12-11)

An agent that did not write the spec designed these tests from the requirements, before any implementation exists. Nothing here has run, and nothing is approved. The tests do not change the requirements. Where a requirement is unclear, it is listed under findings below rather than resolved in a test.

| File | What it holds |
| --- | --- |
| [WW-22.feature](WW-22.feature) | 42 Gherkin scenarios (81 after outline expansion): AC1 10, AC2 11, AC3 4, AC4 4, AC5 7, DEC-08 3, Q14 1, DEC-10 2 |
| [concurrency-and-isolation.md](concurrency-and-isolation.md) | 13 concurrency cases (C-22-01..13), the two-tenant HTTP matrix, the RLS table, 10 UI/E2E checks (E-22-01..10) |
| [../traceability.md](../traceability.md) | Section "Test design 2026-12-11": AC → scenarios → proposed Xray Test |

The feature file was parsed with the official Gherkin parser (`io.cucumber:gherkin` 42.0.1): no parse errors, and every pickle has exactly one `@TEST_` and one `@REQ_` tag, which the Xray preflight requires (`doc/content/development/ci.md:39`).

## How the scenarios are tagged

- `@REQ_WW-22` on the feature. On each scenario: `@TEST_pending` and the stable AC id (`@AC1`..`@AC5`). Rules that are not Jira ACs carry their decision id instead (`@DEC-08`, `@DEC-10`, `@Q14`).
- `@pending_po`: the rule is still waiting for the PO (XD-15a, XD-15c, Q14). The asserted oracle is the **official** rule, which for these items is usually silent. In that case the scenario asserts only what the official texts require (an all-or-nothing outcome). The proposal's oracle is written as Gherkin in a comment above the scenario, ready to replace it if the PO accepts.
- `@depends_<story>` (`WW-23`, `WW-30`, `WW-31`, `WW-86`, `WW-87`, `DEC-09`): cannot run before that dependency exists.
- When these scenarios move to `app/backend/src/test/resources/features/organization/`, they also get `@wip` until the story is implemented (Quality Manual, `doc/content/qa/quality-manual.md:136`).
- Table cells use two tokens: `{sp}` for one space (Gherkin trims cells) and `{NxC}` for the character C repeated N times.

## Derivation sources

- `spec.md` (Jira AC1–AC5 as quoted; DEC-01..DEC-23; FR-001..FR-022; edge cases), `contracts/departments-api.md`, `contracts/organization-api.md`, `data-model.md`, `test-strategy.md` (its planned levels and two-tenant list were followed and extended), `traceability.md`.
- Register `review-decisions-i4.md` (WW-153 worktree): XD-08 (BR19 wording), XD-14 (codes, 404 for foreign ids in path or body), XD-15a/c/d, XD-16 (three layers, RLS, no BYPASSRLS), XD-17 (lock order).
- Product baseline: BR17, BR19. ADR 0014 (separate roles, ADMIN implies nothing), ADR 0016 (Problem Details, `instance` excluded from body comparison, `workwheels_app` without BYPASSRLS, V7 policy shape), ADR 0018.
- Style: `app/backend/src/test/resources/features/fleet/vehicle-registration.feature`, `app/e2e/tests/authorization.spec.ts` (existing permission-probe routes `/api/v1/demo/*`, personas).
- Team approach: `.claude/skills/invariant-testing` (invariants on persisted rows, tenant isolation, idempotency) and `.claude/skills/qa-review` (failure paths).

### Oracle table for the shared `MembershipPolicy` (unit test owned by WW-22, from XD-15d / DEC-07 / WW86-D02)

The full matrix is a unit test, not Gherkin. Each cell is allow (A) or `403 TARGET_NOT_ALLOWED` (–). It assumes a target outside the actor's own account and a target account that is not ADMIN; any self-target or ADMIN target is `–`.

| Actor \ role set or removed | EMPLOYEE | CLIENT_MANAGER | TECHNICIAN | FLEET_MANAGER | ADMIN |
| --- | --- | --- | --- | --- | --- |
| ADMIN | – | A | – | A | – |
| FLEET_MANAGER | – | A | A | – | – |
| CLIENT_MANAGER (own organization) | A | – | – | – | – |
| EMPLOYEE | – | – | – | – | – |
| TECHNICIAN | – | – | – | – | – |

## Findings (ambiguous, contradictory or not yet testable)

| Id | Where | Finding | How the design handles it |
| --- | --- | --- | --- |
| F-22-01 | `spec.md:122`, `test-strategy.md:39` vs `spec.md:45` (DEC-21), `spec.md:27` (DEC-03) | **Contradiction.** The edge case "a person who holds both an operator role and `CLIENT_MANAGER`" needs one account in two organizations (the operator organization and a client one). DEC-21 (PO-reconfirmed) says one account belongs to one organization. | No scenario written; the test is described conditionally in concurrency-and-isolation.md. The team should drop the edge case or say how such an account exists. |
| F-22-02 | `contracts/departments-api.md:54-63` | **Ambiguous evaluation order.** When Org B's manager sends a forbidden role for Org A's subject, the answer could be `403 TARGET_NOT_ALLOWED` (policy first) or `404 MEMBER_NOT_FOUND` (lookup first). The same question arises for an unknown subject together with a foreign `departmentId`. XD-14 only requires that a foreign id is indistinguishable from an unknown one. | The AC5 outline compares the answer for Marta with the answer for a random subject (same status, code and body except `instance`), without fixing the code. The developer must choose an order and write it in the contract. |
| F-22-03 | `contracts/departments-api.md:59` vs `spec.md:121` | **Ambiguous.** The contract refuses "the caller's own subject" on the whole placement (department and roles); the spec's edge case speaks only of changing "his own roles". It is unclear whether a client manager who also holds `EMPLOYEE` may move himself to another department. | The scenario covers a self role change only. Open question below. |
| F-22-04 | `contracts/departments-api.md:61` | The `LAST_ROLE` row has the code in the status column and "provisional…" in the code column (table shifted). | Read as `409` / `LAST_ROLE`. |
| F-22-05 | `contracts/departments-api.md:82-83` | **Gap.** Removing `CLIENT_MANAGER` from a person who holds only that role, when they are the organization's last client manager, triggers both `LAST_ROLE` and `LAST_CLIENT_MANAGER`. No precedence is defined. | The `@DEC-08` scenarios give Rui an extra `EMPLOYEE` role, so only one rule applies. Open question below. |
| F-22-06 | `spec.md:34` (DEC-10), `spec.md:124` (Q14), DEC-07, DEC-21 | **Consequence worth stating.** If Q14 is accepted (no one may lose their only role), and given one organization per account and no self-change, the `EMPLOYEE`-removal effects of DEC-10 apply only to a person holding `EMPLOYEE` + `CLIENT_MANAGER`, removed by another client manager. | The DEC-10 scenarios use exactly that fixture (Paula). |
| F-22-07 | `test-strategy.md:37` vs `contracts/departments-api.md:15` | The test strategy says an `organizationId` in the creation body is "ignored or rejected"; the contract says "ignored". | The contract is used as the oracle (201 in the caller's organization). |
| F-22-08 | `spec.md:38` (DEC-14), `spec.md:134` (FR-003) | **Ambiguous.** "Unique ignoring case" is not defined for non-ASCII letters ("Ótica" vs "ótica"; PostgreSQL `lower()` depends on collation), nor whether internal runs of spaces are normalised ("Cardio  logy"). "1–120 characters" is assumed to mean characters, not bytes. | Only ASCII case and leading or trailing spaces are tested; 120 and 121 × "é" test characters against bytes. Open question below. |
| F-22-09 | `spec.md:139` (FR-008), `review-questions.md:170` | **Not testable yet.** An added role taking effect "from the next request" depends on DEC-09 (ADR 0014/0018 amendment, team approval; built by WW-86). | Scenario tagged `@depends_DEC-09`. |
| F-22-10 | `spec.md:87`, `test-strategy.md:46-49` | **Not testable yet.** AC3's quota part ("counts against Cardiology") is observable only through WW-30's quota counting; the charge part only through billing. | The `@BR19` scenarios wait for WW-30. Charges are left to billing (WW-88/WW-118), as the spec says. A scenario that runs now checks that a placement changes no row other than the moved person's membership rows. |
| F-22-11 | `contracts/organization-api.md:36` | Already reported in the spec: ADR 0007 bills "the user's department", while BR19 and §3.1 bill the booking's original department. | Not tested here (billing). Repeated so that billing's test designer sees it. |
| F-22-12 | `doc/content/development/jira-xray.md` (this branch) | The conventions this design follows (stable AC ids, one Test per criterion with several scenarios) come from PR #104 (register, "Jira and Xray conventions"), which is not merged; `jira-xray.md` on this branch does not contain them yet. | Followed the register's description. |
| F-22-13 | `app/e2e/package.json` | No axe dependency exists in the E2E project today; DEC-23 and PR #108 require axe scans. | The E2E checks assume `@axe-core/playwright` is added (by PR #108 or this story). |

## Genuine open questions (for the story author or PO, not answered here)

1. Which code wins when both `LAST_ROLE` and `LAST_CLIENT_MANAGER` apply (F-22-05)?
2. May a client manager who also holds `EMPLOYEE` change his own department (F-22-03)?
3. For a foreign subject with a forbidden role, which status and code are returned (F-22-02)? Any choice is acceptable to the tests, as long as it equals the answer for an unknown subject.
4. Is case-insensitive uniqueness meant for all letters (Unicode case folding) or ASCII only, and are internal spaces normalised (F-22-08)?
5. Is the "operator role + `CLIENT_MANAGER`" edge case still meant to exist after DEC-21 (F-22-01)?
6. May WW-22 be closed with AC3 pending WW-30? Already open as Q6 for the PO; the test design does not mark AC3 verifiable before WW-30.

## What waits for dependencies

| Dependency | Tests that wait |
| --- | --- |
| WW-86 `account` table | every lock-based concurrency case (C-22-01, 02, 05..13); the DEC-19 scenario; the deactivation scenario of DEC-08 |
| WW-23 migration (`department.quota NOT NULL`) | every department creation (AC1), DEC-20, C-22-03, C-22-04 |
| WW-30 (booking with stored department, XD-17 order accepted) | the AC3 `@BR19` scenarios, C-22-08, C-22-09 |
| WW-31 / WW-87 | DEC-10 scenarios, C-22-09, C-22-10 |
| DEC-09 (ADR amendment, WW-86 role gate) | the "granting EMPLOYEE" scenario, the addition half of C-22-11, E-22-09 |
| PO: XD-15a, XD-15c, Q14 | the `@pending_po` oracles switch to the proposal if accepted |
| WW-85 / WW-86 profile data | name and e-mail in the member list (DEC-16); until then `name`/`email` are `null` and that scenario's assertion on them waits |
| PR #108 (`SectionedArea` conventions, `refreshProfile()`, axe) | E-22-06..10 |
