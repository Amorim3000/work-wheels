> Status: **In implementation** (2026-12-16). PO decisions of 2026-12-14 and 2026-12-16 are applied: [decisions.md](decisions.md). Go-ahead: the PO's statement recorded there, not a formal review. Independent human review and QA verification: pending.

# Handoff: WW-85 — Registration, sign-in and role-based access

Author handoff following [qa/handoff-contract.md](../../qa/handoff-contract.md). Facts only. Nothing here is an approval.

## 1. Input and scope

- **Jira key / branch / PR:** WW-85 / `WW-85-domain-registration` / #127. The code is published up to the verified revision. The PR body has not been updated by the agent.
- **Verified revision:** a88780f. Later commits change only documents (`specs/`, `doc/`).
- **Base:** `origin/WW-86-account-admin` at 7fdcc89 (#112) and `origin/WW-22-departments` at 8e96350 (#110), merged into the branch. Not merged, on purpose: `origin/main` at 63b6ada (about ten conflicts that belong to the stack) and the newer head b10079b of #111. Both arrive when the stack is merged; the tests have to run again then.
- **Approved input:** this folder, the PO decisions and go-ahead as recorded in [decisions.md](decisions.md), ADR 0014 and 0016. Jira was not accessible to the agent; the criteria are those the PO gave in the request.
- **Author / agent:** Claude Code, model Opus 5.5, for Afonso Amorim.

**What changed in the product**

| Change | Where |
| --- | --- |
| A deactivated account is refused at the sign-in callback, in every synchronization state; an unreadable status refuses too. The session ends, the cookie expires, the Authentik session ends and the browser returns to `/login?error` | `iam/BrowserSecurityConfiguration`, `MembershipService.isDeactivated` (abstract, no default), `authentik/blueprints/work-wheels.yaml` (one more logout address) |
| The sign-in page shows that the sign-in failed | `frontend/src/App.tsx` |
| `Authorization: Bearer` with an empty token is a bearer request (401). Before, the cookie decided | `iam/SecurityConfiguration` |
| A refused anonymous call creates no session and sets no cookie | `iam/BrowserSecurityConfiguration` |
| An invitation with a field outside the contract is 400 `INVALID_REQUEST`, with no effect (PO, 2026-12-16). Other routes are unchanged | `organization/web/ProvisioningController` |
| The invitation form offers the union of what the person's roles may invite | `frontend/src/pages/Areas.tsx` |
| Recovering the password no longer enables a deactivated account in Authentik | `authentik/blueprints/work-wheels.yaml` (`activate_user_on_success: false`) |
| The 8 h limit can be configured (`WW_SESSION_MAX_AGE`), and Compose passes both limits; the defaults are unchanged | `application.yml`, `compose.yml` |

**Left out:** registration by e-mail domain (T017 to T028, PO decision). The role authority stays `CLAIMS_AND_MEMBERSHIPS` until the ADR 0014 amendment is decided by the team.

## 2. Verification

| Command | Result |
| --- | --- |
| `make verify` | **PASS**: 364 backend unit tests, 1592 integration and Cucumber tests, 0 skipped; 64 frontend tests; lint, simulator, scripts and strict docs |
| `PORT_OFFSET=20 make e2e` (own stack `ww-85-e2e`) | **PASS**: 71 of 71 in 10.1 min; stack and volumes removed afterwards |

**Tests that failed first.** Final corrections: 7 of 15 in `ProvisioningControllerTest` and 3 Cucumber examples (extra field answered 201); 6 of 12 in `Areas.test.ts`; the recovery test in `deactivated-answers.spec.ts` (the account came back as active). The role matrix of invitations and the equal public answers passed at once: they add coverage, not a correction. Before that: Refusal at the callback: 6 cases of `SignInAndSessionIT` and all 6 of `AccountStatusIT`. Empty bearer: 1. Sign-in message: 1 of 2 in `App.test.ts`. End of the identity provider's session: 7 cases of `SignInAndSessionIT`. The anonymous session was found by the role matrix.

**Negative controls.** One fault at a time in a copy of the backend, with only the named test class run. Figures are failed cases of the cases run. N05 to N08 ran before the review fixes of section 3, on a revision that was not recorded; neither the code they break nor the test methods that detect them changed afterwards (checked in the diff), so they were not repeated. N01 to N04 and N09 to N18 ran on **1f02b51**. The only later code commit, a88780f, changes one Playwright file. Without a fault, the five integration classes used pass there: 889 of 889.

| Control | Fault | Result |
| --- | --- | --- |
| N01 | callback ignores the deactivated status | 6 of 24 failed, `SignInAndSessionIT` |
| N02 | unreadable status lets the person in | 1 of 24 failed, `SignInAndSessionIT` |
| N03 | only a synchronized deactivation counts | 6 of 30 failed, `AccountStatusIT`, `SignInAndSessionIT` |
| N04 | refused sign-in keeps its session | 4 of 24 failed, `SignInAndSessionIT` |
| N05 | idle limit 8 h instead of 30 min | 5 of 24 failed, `SignInAndSessionIT` |
| N06 | no absolute age limit | 2 of 24 failed, `SignInAndSessionIT` |
| N07 | session id kept at sign-in | 1 of 24 failed, `SignInAndSessionIT` |
| N08 | empty bearer falls to the cookie | 1 of 24 failed, `SignInAndSessionIT` |
| N09 | default deny opened to signed-in callers | 91 of 763 failed, `AccessMatrixIT` |
| N10 | one route admits one more role | 4 of 763 failed, `AccessMatrixIT` |
| N11 | one route loses its rule | 4 of 763 failed, `AccessMatrixIT` |
| N12 | CSRF check switched off | 17 of 763 failed, `AccessMatrixIT` |
| N13 | refused requests are remembered in a session | 24 of 763 failed, `AccessMatrixIT` |
| N14 | client manager reads every organization | 0 of 95: **survived**, explained by the next three rows |
| N14a | controller filter off | 1 of 3 failed, `VehicleScopeMultiRoleTest` |
| N14b | database scope off (the client manager gets every organization) | 10 of 95 failed, `ExistenceHidingIT` |
| N14c | both off | 14 of 95 failed, `ExistenceHidingIT` |
| N15 | new route without a row | 1 of 1 failed, `RouteCoverageIT` |
| N16 | invitation without the same-organization check | 2 of 95 failed, `ExistenceHidingIT` |
| N17 | unknown invitation fields ignored again | 7 of 15 failed, `ProvisioningControllerTest` |
| N18 | an allowed route answers with a redirect | 19 of 763 failed, `AccessMatrixIT`. The matrix of 96d700f on the same fault: 0 of 763, which confirms F1 |
| N19 | the form offers FLEET_MANAGER to a fleet manager | 2 of 12 failed, `Areas.test.ts` (on a88780f) |
| N20 | Authentik reveals unknown addresses at recovery (`pretend_user_exists: false`) | `deactivated-answers.spec.ts` failed (text of a88780f) |
| N21 | Authentik names the unknown user after a wrong password (message patched in the disposable container) | `deactivated-answers.spec.ts` failed (text of a88780f) |

N14 survives because two layers protect the data, the controller filter and row-level security; each one has a test that fails without it.

N20 and N21 ran against the real Authentik in a disposable stack; with the faults removed the test passed again.

## 3. Evidence, risks and decisions

**Independent review by an agent** (a new Claude session that did not write the code, read only, 2026-12-16). It found no high-severity issue. The human disposition is **pending** for every row.

| Id | Finding | What the author did |
| --- | --- | --- |
| M1 | A refused person stayed in the Authentik session, so "Sign in" looped and blocked a shared browser | Fixed, test first; checked against the real Authentik |
| M2 | The path-rewrite test accepted a 404, which a bypass would produce | Fixed: only 400 or 401 (403 when signed in) |
| M3 | CSRF renewal at sign-in was compared across two browsers | Fixed: one browser |
| M4 | The second refusal in Playwright could pass before it happened | Replaced: after M1 the test signs in as another person |
| L1 | A 5xx counted as "allowed" | Fixed. The "changes nothing" check stays a weak extra: the 403 is the proof |
| L2 | The role picked for a route varied between runs | Fixed |
| L3 | The unreadable-membership test was weaker than the document | Fixed: 403 with a session, 401 with a token |
| L4 | The expiry tests could run on a developer's stack, and could hang | Fixed: they refuse a stack not named `-e2e`, with a timeout. They still run only if the other tests pass |
| L5 | `RouteCoverageIT` claimed filter endpoints | Wording fixed |

**Independent review by Codex** (reported by the PO, 2026-12-16): 883 integration tests run, all passed; no clear functional regression and no critical security problem.

| Id | Finding | What the author did |
| --- | --- | --- |
| F1 | For an allowed role the access matrix accepted a redirect | Fixed: each route has one exact expected status and code, and no `Location` (N18) |
| F2 | Some negative controls ran before the last changes to the tests | The affected ones were repeated, with their revision (section 2) |
| PO | Deactivated and unknown accounts were never compared | Compared against the real Authentik: equal. The comparison uncovered the recovery defect, fixed |

**For the reviewer to decide**

- The agent adjusted three assertions about the refusal from `/login?error` to the end-session address that returns there. The outcome the design asks for is unchanged.

**Known limits**

- A running Authentik needs the updated blueprint before this backend is deployed; otherwise it does not know the new return address and recovery still enables deactivated accounts. An account that was reactivated that way before the fix stays enabled in Authentik; Work Wheels still refuses it.
- The comparison of public answers covers status, headers, cookies, body and page, not response times.
- 409 on invitations can tell an inviter that an address is already in use (accepted, W85-Q16).
- The exact instants of 72 h, 30 min and 8 h are not asserted, only both sides of them.
- The real-time expiry tests use shortened limits; the real values are tested by ageing the container's session.
- Sessions are in memory: a backend restart signs browsers out.

**Open, with the owner**

| What | Owner |
| --- | --- |
| Formal review of this PR and disposition of the findings | A reviewer who is not the author; Francisco for `isDeactivated` (W85-Q13) |
| Split of WW-92 into nine Tests, real keys in place of `@TEST_pending`, Xray execution | QA |
| Acceptance | PO and QA |
| ADR 0014 amendment (role authority) | Team |
| PR description with the AI declaration and the decisions of 2026-12-16, merge after the stack (#110, #111, #112 and `main`) | Afonso |

**AI assistance.** Claude Code (Opus 5.5) wrote the code, the tests and these documents. The specification and the test design were prepared earlier, also with AI assistance, and according to the PO were reviewed by Francisco. The review above was done by another session of the same model, so it does not replace a human review.

## 4. Sign-off

- **Author handoff:** completed on 2026-12-16 at the verified revision above
- **Independent review / QA verification:** pending (a human reviewer decides; never filled in by the author or an agent)
