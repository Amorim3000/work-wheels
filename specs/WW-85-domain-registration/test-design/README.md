> Status: **In implementation** (2026-12-16). PO decisions of 2026-12-14 and 2026-12-16 are applied: [decisions.md](../decisions.md). Go-ahead: the PO's statement recorded there, not a formal review. Independent human review and QA verification: pending.

> **Changes after the PO decisions (2026-12-14), made by the implementation session and listed here for QA:** the 25 AC1b scenarios are tagged `@out_of_scope` and the PICT model, P1 to P3, P7, M2, C1 to C3, C7 and F1 to F6 for the domain path are not used. Three oracles were aligned with a decision: the global 409 conflict (Q16), the 403 of a foreign organization id (Q11), and the sign-in refusal and the 8 h limit (Q9, Q10: `@pending_po` removed, oracle unchanged). No other expected result was changed.
>
> **Changes of 2026-12-16:** the PO approved the open oracles listed under "Oracles needing human approval" that concern the delivered scope ([decisions.md](../decisions.md)). C5 now expects the exact answer of each route for an allowed role (it was "not 401/403"), and E8 (equal public answers) has an executable test. A3 (400 for an extra field) is now what the product does.

# WW-85 — Independent test design

Story: registration, sign-in and role-based access (Jira WW-85; umbrella Test WW-92). Branch `WW-85-domain-registration`, base `origin/main` 20e7711.

| File | What |
|---|---|
| [features/](features/) | 5 Gherkin files, 115 scenarios and outlines (outlines counted once; about 295 cases when outline rows are expanded) |
| [oracle-matrix.md](oracle-matrix.md) | 5 sections, 89 rows: requirement, AC, scenario, Xray, level, data, oracle source, expected, existing coverage |
| [concurrency-and-isolation.md](concurrency-and-isolation.md) | 9 concurrency cases, 8 failure-injection cases, 10 isolation cases, flakiness rules |
| [properties-and-mutation.md](properties-and-mutation.md) | 7 jqwik properties, 6 metamorphic relations, a stateful model, 12 PIT mutation targets by rule |
| [registration-eligibility.pict](registration-eligibility.pict) | PICT model for the domain-registration request with the expected-outcome rule |

## Independence statement

Read: Jira WW-85 and the Xray Test WW-92 (read 2026-12-13), the decision registers (PR #80 and PR #102), the live Product Specification and the Quality Manual, the story's `spec.md` and its four files in `contracts/` (all public), the existing test **names** on `origin/main` 20e7711 (`git show`, test method and Playwright test titles; I read only three Playwright bodies (deactivated sign-in, backend-session end, authorization matrix) to judge F-17, plus the route table lines of `SecurityConfiguration` for the route list), and Francisco's WW-33 test design for shape. Not read: `plan.md`, `research.md`, `data-model.md`, `test-strategy.md`, `tasks.md`, `quickstart.md`, `handoff.md`, `review-questions.md`, other stories' plans and any audit notes. Every oracle comes from a Jira criterion, a Product Specification rule, a decision (XD-nn, D-nn) or a general rule of the technique (HTTP/OIDC/RFC 9457/OWASP). Where the only source is the existing behaviour, the row says so and asks a human to approve it (F-07).

The spec is not independent of the design, so its proposed domain rules (202 neutral answer, role EMPLOYEE, default department, deny list, cooldown) are treated as **proposal**: the scenarios assert only what the official criterion forces, and the proposal sits in `# PROPOSAL:` lines or in scenarios tagged `@proposal_contract`.

## Method

Per acceptance criterion: positive, negative and boundary cases; a metamorphic oracle for tenant isolation (the answer for another organization's id equals the answer for an unknown id); a route registry drives the 401/403/CSRF matrix so a new story adds a row, not a test; every route group has a row, and a completeness scenario fails when a route has none. Existing tests are marked "covers?", "partial" or "gap" by name only; a human or the implementer must read the bodies before relying on "covers?".

## Coverage per acceptance criterion

| AC | Xray (TBD-new-split-of-WW-92-...) | Scenarios | Notes |
|---|---|---:|---|
| AC1 registration | AC1a invitation 12; AC1b domain 25 | 37 | AC1b is entirely `@pending_po` (nothing built, no approved rule) |
| AC2 sign-in, tokens, machine clients | AC2a browser 9; AC2b machine 5 | 14 | 1 `@pending_po` (multi-role landing page) |
| AC3 401 / 403 / CSRF | AC3a 7; AC3b 14 (6 of them in the roles feature); AC3c 8 | 29 | rows for other stories are an open table filled by their authors |
| AC4 tenant isolation | AC4 | 16 | all `@isolation`; DB-level rows for 8 tables |
| AC5 deactivated account | AC5 | 9 | the mechanism is `@pending_po` (W85-Q9); some `@needs_WW-86` |
| AC6 session expiry | AC6 | 10 | the absolute age is `@pending_po` (W85-Q10) |

## Findings

| # | Kind | Finding | Effect |
|---|---|---|---|
| F-01 | Ambiguity (known: W85-Q1..Q8) | Jira AC1 says other domains "are refused" but no source says who owns the domain-to-organization mapping, the role, or whether refusal is visible. The spec's neutral 202 is a design that satisfies "refused" only if refusal means "nothing is created or sent". | Domain scenarios assert only the floor; proposal marked `@pending_po` |
| F-02 | Ambiguity | Precedence of CSRF versus role: a wrong-role cookie mutation without a CSRF token is 403 either way, but the code is `CSRF_TOKEN_REQUIRED` or `ACCESS_DENIED` undefined | One row has code "pending"; ask Afonso |
| F-03 | Xray | WW-92 is one umbrella with no atomic Tests. AC1, AC2 and AC3 each hold different behaviours (invitation vs domain; browser vs machine; 401 vs 403 vs CSRF). The spec says six Tests; I recommend ten tags (AC1a, AC1b, AC2a, AC2b, AC3a, AC3b, AC3c, AC4, AC5, AC6) | QA to decide. If six, merge the tags; no Test key is invented |
| F-04 | Oracle conflict | AC3 says no session returns 401, the contract says an unlisted route is 403. An anonymous call to an unlisted route is expected 401 here, the authenticated 403 | Needs confirmation; existing test covers the 403 only |
| F-05 | Underspecified | Invitation validity "72 h": the instant 72:00:00 (inclusive or not) is not stated. Idle timeout of 30 minutes: same | Boundary scenarios use 59:59 and 01 seconds either side; the instant is untested on purpose |
| F-06 | Underspecified | Jira lists no home pages and no landing page for a person with two roles | Five areas come from existing behaviour; multi-role oracle accepts either |
| F-07 | Oracle without an approved source | The inviter matrix (who invites whom) and the allowed-role set of each route exist only as code and the route table. PS N5 mentions invitation by the client manager only, while the code also lets the fleet manager and admin invite | Human approval of the matrix before it is the oracle |
| F-08 | Possible defect (AC4) | Per the contract table, an invitation to another organization's id answers 403 and to an unknown id 400: a client manager can tell which organization ids exist | Metamorphic scenario would fail today; status choice is W85-Q11 / XD-14, the equality is not optional |
| F-09 | Possible defect (AC4) | `409 INVITATION_PENDING` is global per e-mail: Org-B learns that another organization invited that address | Decision needed; oracle written as isolation |
| F-10 | Underspecified | A request with a valid cookie and an invalid bearer header: contract selects the bearer chain, so 401; not stated as a rule | Scenario marks it as contract-derived |
| F-11 | Missing | No CORS policy stated | Weakest safe oracle |
| F-12 | Proposal only | Revoking pending domain invitations when a domain is removed is the spec's proposal | `@pending_po` |
| F-13 | Documentation gap | The sign-out route is not in the route table | The CSRF row uses the contract's sign-out path; confirm it |
| F-14 | Underspecified | Status of `GET /api/v1/csrf` for a bearer caller is not given ("not served") | Oracle: not a 200 with a token |
| F-15 | Question for PO | Plus-addressing (`ana+x@a.example`): same person or not; sub-addresses of one mailbox | PICT row `PlusTag`; not asserted |
| F-16 | Oracle conflict | Product Specification 5.2: authorities come from explicit local memberships, not unverified group claims. Existing behaviour requires the token claim AND the membership. XD-15d (pending) moves to memberships | Claim x membership outline has one row that depends on the decision |
| F-17 | Existing tests do not prove the ACs | `login: a deactivated account cannot sign in` uses a user disabled in the identity provider, so it proves nothing about the application's own deactivated state; `session: when the backend session ends` clears the cookie rather than expiring a session. The "no tokens in the browser" check is by name only | Rows B12, E4 stay partial |
| F-18 | Dependencies | Deactivation state, RLS on identity tables, absolute session age live on open PRs (WW-86 #112/#120, WW-22 #110) | Scenarios tagged `@needs_WW-86`; AC4 DB rows for identity tables wait for WW-22 |
| F-19 | Limit, untested | An employee who leaves the client keeps access until deactivated (domain checked only at registration) | No test; to be accepted by the PO |
| F-20 | Untestable now | The ZAP baseline scan in Jira ("optional") and any SLO: none of the eight SLOs concerns identity | Not designed |

## Step vocabulary

Existing steps reused (VehicleSteps): `I am signed in as a fleet manager`, `the response status is {int}`, `the error code is {string}`, `the response does not mention {string}`. New steps this design needs, to be written with the implementation: person and credential setup (`"x" is signed in as a <role> of "<org>"`, bearer/cookie caller kinds), clock (`the clock is fixed at`, `the clock moves to`), identity provider and mail fakes (invitation count, mail count, fault switches), cookie and storage inspection, concurrent request harness, direct database reads under a scope, route registry enumeration. Scenario wording is natural language on purpose; the final step wording belongs to the implementer.

## Status table

| Item | designed | implemented | executed | approved | imported-to-Xray |
|---|---|---|---|---|---|
| 5 feature files / 115 scenarios | yes | no | no | no | no |
| oracle matrix | yes | no | no | no | no |
| concurrency and isolation design | yes | no | no | no | no |
| properties, PICT model, mutation targets | yes | no | no | no | no |

## Umbrella Tests to split

WW-92 (AT-US16) into AC1a, AC1b, AC2a, AC2b, AC3a, AC3b, AC3c, AC4, AC5, AC6 (or six if QA keeps one per criterion). The existing Playwright specs map as: `login`, `authorization`, `bff`, `session`, `recovery` to AC2a/AC3/AC6; `invitations` to AC1a; no spec yet for AC1b, and none that proves AC5 inside the application.

## Oracles needing human approval

1. F-07 inviter and route role matrices. 2. F-01 floor reading of "refused". 3. F-08/F-09 the isolation equalities (they change existing behaviour). 4. F-04 anonymous unlisted route 401. 5. F-05 timeouts and 72 h edge. 6. F-06 landing pages. 7. F-17 whether deactivation is tested with the application's own state. 8. Everything tagged `@pending_po` or `@pending_afonso`.

## Syntax check

Validated with `io.cucumber:gherkin:43.0.0` (5 files, 115 scenarios, 295 pickles, 0 parse errors). Audit note (2026-12-13): 3 scenarios (`ac3:336` `@completeness` -> IT + 2 redundant) and 18 bloat/prose pickles (`ac1:184`, `ac3:65-71` & `ac3:184-188` non-runnable prose rows) are flagged for consolidation (target 112 scenarios / 274 pickles, delegating exhaustive `route × role × method` to parameterized `SecurityApiTest`).

## Changes after the cross-story review (spec side, not the oracles)

- Local-only citations removed (Jira file, digest, guides, audit notes, `sources/` path); the original sources are named instead. Oracles and expected outcomes are unchanged.
- Open after review (not applied, oracles untouched): `PlusTag` sits in the `MAIL_SENT` set of the PICT rule although plus-addressing is undecided (W85-Q8, PO), and the line between 400 and the neutral answer for odd address forms is not defined (PO); the concurrency case C5 compares the client's start time with a database time and should use causality instead (QA).
- **Findings left open:** removal vs registration race: scenario to be designed and approved by QA (plan.md worker flow now serializes removal and the worker on the `organization_domain` row; `test-strategy.md` lists the concurrency case; no oracle added or changed).
- Spec decisions taken from the findings: F-03 ten Xray tags recommended (W85-Q15); F-08 equality of the answers for a foreign and an unknown organization id, kept as the oracle (W85-Q11); F-09 409 leaks (W85-Q16); F-15 plus-addressing: throttle key only, the address is never rewritten (W85-Q8); F-17 the two existing tests that do not prove AC5/AC6 are marked in test-strategy.md and traceability.md; F-01, F-02, F-04 to F-07, F-10 to F-14, F-16, F-19 collected in W85-Q18 or W85-Q12; F-12 stays a Proposed rule; F-18, F-20 unchanged.
- **Oracle needs re-approval (three places):** (1) matrix row C15 and `features/ww85-ac3-access-matrix.feature:311` (registration exemption from CSRF) expect "202/404"; (2) `features/ww85-ac1-registration.feature:308` expects 404 with the feature switch off; (3) the rule "Switch=Off -> 404" in `registration-eligibility.pict`. The contract (`contracts/registration-api.md`) registers the route only when the switch is on, so with the switch off an anonymous call is 401 and an authenticated one 403 (an unlisted route), not 404. Scenarios about the throttle (A-section domain rows) now also cover: queue full 429, throttle key shared by `+tag` sub-addresses, a repeat inside 72 h keeps the live link, timing independent of eligibility; these are spec additions the designer has not yet turned into scenarios.
