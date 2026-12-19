# Decisions and go-ahead: WW-85

One place for what was decided, by whom and where it is written. Everything else in this folder links here.

## Go-ahead for the implementation

| Field | Value |
| --- | --- |
| Who | Afonso Amorim, Product Owner and owner of WW-85 |
| When and where | 2026-12-16, instruction that opened the implementation session (Claude Code) |
| What was stated | Francisco Correia reviewed and approved the spec, the plan and the expected results of the tests; the implementation may go ahead without another round of prior approval |
| What this is **not** | A GitHub review, a QA sign-off or an independent approval. PR #127 has no recorded review at this date. The pull request still needs an independent human review (CONTRIBUTING, Definition of Done) |

The PO is also the story owner and the spec was prepared with AI help, so the reviewer should read the oracles as carefully as the code.

## Product decisions (PO), 2026-12-14

Source: comments by the PO on [PR #127](https://github.com/Amorim3000/work-wheels/pull/127), 2026-12-14 11:31 and 12:03 UTC. W85-Q14 is also on PR #112 (Q16).

| Question | Decision | Effect here |
| --- | --- | --- |
| W85-Q1 to Q8, Q17 | Registration by e-mail domain is **out of the MVP**: only invitations | Tasks T017 to T028, 25 scenarios (AC1b), the PICT model and the domain contracts are out of scope. No table, route or switch is added |
| W85-Q9 | **Option B**: refuse at the callback and drop the session | T013 to T016 |
| W85-Q10 | 30 minutes idle, 8 hours absolute | AC6 oracles |
| W85-Q11 | Keep **403** on `POST /invitations`, same answer for another organization's id and for an unknown one | Documented exception to XD-14 |
| W85-Q14 | **Proposal A**: name and verified e-mail stored on the account (WW-86 Q16) | Existing in #112 |
| W85-Q16 | **Option A**: keep the global 409 `INVITATION_PENDING` and `IDENTITY_EXISTS` | Accepted limitation, below |

### Accepted limitation (W85-Q16)

Someone who may invite and already knows an e-mail address can learn that it has a pending invitation or an account somewhere in Work Wheels. The answer never says in which organization.

## Final decisions (PO), 2026-12-16

Source: the PO's instruction that opened the session of final corrections (Claude Code), after an independent review of the published branch by Codex. They are not yet written on the pull request.

| Subject | Decision | Effect here |
| --- | --- | --- |
| Registration | Stays by invitation only | None: confirms 2026-12-14 |
| Silent sign-in again while the Authentik session is valid | Kept | None |
| Session limits (30 min idle, 8 h absolute) | Kept | None |
| A deactivated person who tries to sign in loses both sessions (Work Wheels and Authentik) | Kept | None |
| Home page of a person with several roles | The present order is kept: fleet, client, employee, technician, admin | None |
| Who may invite whom | The present matrix is kept ([existing-access-surface.md](contracts/existing-access-surface.md#who-may-invite-whom)) | None in the backend |
| Invitation form | Offers exactly the roles the person may invite: the union over the roles they hold | Changed: the list used to depend on the page, not on the person |
| Invitation for a role outside the matrix | 403, nothing created | Existing; now tested for the whole matrix and for two roles |
| Invitation with a field outside the contract (`roles`, `status`, `inviter`, ...) | **400**, nothing created, no side effect. Only this contract: the other routes keep ignoring unknown fields | Changed: replaces "ignored" |
| Employee who leaves the client organization | Deactivated by hand; access lasts until then | None: accepted limitation |
| The other reference behaviours of W85-Q18 | Approved, with the present precision of the time tests | None |
| Role authority | Not changed while the ADR 0014 amendment waits for technical approval | None |

The same instruction asked for a direct comparison of the public answers for a deactivated and an unknown account. The answers are equal. The comparison uncovered a defect, now fixed: recovering the password enabled a deactivated person again in Authentik ([handoff.md](handoff.md)).

## Not decided

| Question | Owner | What the code does meanwhile |
| --- | --- | --- |
| W85-Q12, XD-15d: business roles from local memberships alone (ADR 0014 amendment) | Team | Keeps the approved rule, `CLAIMS_AND_MEMBERSHIPS` |
| W85-Q15: atomic Tests split from WW-92 | QA | Done in #152: every scenario carries its Xray Test key; WW-92 stays the umbrella (PO's call) |

## Regression references (W85-Q18)

The test design left these answers open. The tests pin what the approved contract or the delivered code does, as a regression reference and not as a new requirement. **Approved by the PO on 2026-12-16**, with the last row changed.

| Point | Reference used | Finding |
| --- | --- | --- |
| Wrong role **and** missing CSRF token on a cookie mutation | 403 `CSRF_TOKEN_REQUIRED` (the CSRF check runs first) | F-02 |
| Anonymous call to an unlisted route | 401 `UNAUTHENTICATED`; signed in: 403 | F-04 |
| Home page of a person with two roles | The first of fleet, client, employee, technician, admin; the other area is in the navigation | F-06 |
| Who may invite whom | The table of `MembershipPolicy`, as in [existing-access-surface.md](contracts/existing-access-surface.md) | F-07 |
| Valid cookie with an invalid bearer token | 401: the bearer chain decides alone | F-10 |
| Request from another origin | No `Access-Control-Allow-Origin` for it | F-11 |
| Sign-out route | `POST /logout` with the CSRF token | F-13 |
| `GET /api/v1/csrf` with a bearer token | Not served: 401 for an invalid token, 403 for a valid one | F-14 |
| Exact instants 72 h, 30 min, 8 h | Not asserted; the tests use one second or more on each side | F-05 |
| Malformed JSON | `MALFORMED_REQUEST` on vehicles, hubs and rules ([vehicle contract](../../doc/content/requirements/vehicle-contract.md)); `INVALID_REQUEST` on invitations and organizations. The design expected one code | new |
| `PUT /api/v1/vehicles/{id}` by a client manager of another organization | 403 for an existing and for an unknown id alike: the route belongs to the fleet manager. The design expected 404; what it protects (the two answers are equal) holds | new |
| `HEAD` on `/api/v1/me`, `/api/v1/demo/*`, `/api/v1/organizations` | 403 to everybody (no rule names it) | new |
| Membership lookup fails during a request | Never authorised: 403 with a session, 401 with a bearer token, as the design expected | F8 |
| Extra field (`roles`, `status`) in `POST /api/v1/invitations` | 400 `INVALID_REQUEST`, nothing created, as the design (A3) expected. Until 2026-12-16 the field was ignored | A3 |

## CSRF only with a session (SonarCloud S4502)

`BrowserSecurityConfiguration` requires the CSRF token on a mutation of the cookie chain only when the request has a server session (`getSession(false) != null`). SonarCloud reports this as S4502 ("disabling CSRF protection"). It is a reviewed design, not a gap:

- CSRF abuses an ambient credential. On this chain the only one is the session cookie; bearer tokens use their own chain and are never sent by the browser on its own.
- Without a session, no mutation can succeed: every mutating route needs an authenticated role (`RouteCoverageIT` proves that no public route mutates), so the answer is 401. The OIDC sign-in starts with a `GET` and is protected by `state`; `POST /logout` without a session has nothing to end.
- With a session, authenticated or not, every mutation needs that session's own token (`AccessMatrixIT.everyCookieMutationNeedsTheTokenOfItsOwnSession`, all mutating routes).
- The default matcher would not be safer. With `HttpSessionCsrfTokenRepository`, it would create a session to hold a new token for each anonymous mutation and answer 403 instead of 401. That contradicts the approved answers (401 without a credential, no `Set-Cookie`: `AccessMatrixIT.withoutACredentialOrWithGarbageEveryProtectedRouteIs401`) and lets anonymous callers allocate sessions.

Reviewed by QA on #127 ("CSRF only when a session exists … With a session, CSRF is unchanged"). The finding should be marked *Safe* in SonarCloud with this rationale. A change to the code would only move the rule, not add protection.
