> Status: **In implementation** (2026-12-16). PO decisions of 2026-12-14 and 2026-12-16 are applied: [decisions.md](decisions.md). Go-ahead: the PO's statement recorded there, not a formal review. Independent human review and QA verification: pending.

# Feature Specification: WW-85 — Registration, sign-in and role-based access

**Feature Branch**: `WW-85-domain-registration` (base `origin/main` 20e7711)
**Created**: 2026-12-13
**Input**: Jira [WW-85](https://work-wheels-tqs.atlassian.net/browse/WW-85) (read 2026-12-13, In Progress, assignee Afonso Amorim, parent WW-68, umbrella Test WW-92); Product Specification §5.2, §4.3, FR-M1, FR-M2, BR17, UC11, gap N5; ADR 0004, 0014, 0016, 0018; `doc/content/architecture/authentication.md`; decision register PR #102 (XD-14, XD-15a to XD-15d, XD-16, XD-17, XD-20); recorded decisions D-10 on PR #80 (unmerged, branch WW-107-open-product-decisions-for-i-4).

## Scope after the PO decisions (2026-12-14)

Registration is **by invitation only**. Registration by e-mail domain is out of the MVP (W85-Q1 to Q8, Q17): User Story 1 scenarios 2 and 3, FR-002 to FR-004, FR-006, FR-007, FR-011, SC-001 to SC-003, the "Main flow of domain registration" and the domain edge cases below are **kept as the record of a design that was not chosen**. They are not requirements of this delivery and nothing of them is built. The other decisions (W85-Q9, Q10, Q11, Q14, Q16, and those of 2026-12-16) are in [decisions.md](decisions.md) and are applied in the text.

## Plain summary

Most of this story is already on `main`: Authentik sign-in through the backend, a server-side session with a secure cookie, bearer tokens for machines, CSRF protection, invitations, roles, and tenant isolation. This spec does **not** redesign any of that. It covers what was still missing: (1) a deactivated account that really cannot sign in, and (2) one verified 401/403/404 test matrix, mapped to atomic Xray Tests split from WW-92. The Jira text also names registration with an organization's e-mail domain; the PO left it out of the MVP.

**Record of the design that was not chosen.** The Jira text does not say who tells the system which e-mail domain belongs to which organization, which role a domain-registered person gets, or what happens when a domain is claimed twice. No approved source defines this either: Jira WW-85, ADR 0014 (which only says registration is open to the domain), PR #80 and PR #102 are silent. So the domain-registration rules below were written as proposals, each with options and a recommendation in [review-questions.md](review-questions.md). The design was deliberately small: a domain-eligible person asks for registration, the backend sends the same e-mailed activation link an invited person receives, and the existing invitation binding creates the account. No new sign-in mechanism, no self-service account creation, no new role.

## Provenance labels

Each statement carries one label: **Official requirement** (Product Specification, Accepted ADR, Jira text); **Recorded decision** (D-xx / P-x on PR #80, not separately approved by the PO); **Existing behaviour** (verified in code at the cited ref); **Engineering recommendation**; **Proposed (pending <owner>)** (not approved; may not be built as if it were); **Developer contract with <story>** (not agreed unless stated). New open questions use local ids `W85-Qn`; existing ids (XD-nn from PR #102, D-nn from PR #80, WW86-D01, WW-86 review question Q16) are reused, never re-created. `W85-Xn` labels the contradictions listed in review-questions.md Part 4.

## What is already implemented (do not rebuild)

Verified at `origin/main` 20e7711 unless a ref is named (evidence: [research.md](research.md) R0, [contracts/existing-access-surface.md](contracts/existing-access-surface.md)).

| Capability | Where | Note |
| --- | --- | --- |
| Authentik, OIDC authorization code + PKCE, confidential client, server-side tokens | `iam/BrowserSecurityConfiguration` | Fixed redirect URI from `work-wheels.public-url` |
| Session cookie `ww_session` (HttpOnly, SameSite=Lax, Secure), session id changed at sign-in, idle timeout 30 min | `application.yml`, `authentication.md` | No absolute limit on `main` |
| Bearer tokens for machine clients (stateless, no CSRF, issuer/audience/access-token-only checks) | `iam/SecurityConfiguration` (`@Order(1)`) | |
| CSRF: token from `GET /api/v1/csrf`, header `X-XSRF-TOKEN`; signed-in mutation without it is 403 `CSRF_TOKEN_REQUIRED`, anonymous mutation 401 `UNAUTHENTICATED` | `BrowserSecurityConfiguration`, `CsrfTokenController` | |
| Role gate: authority = Authentik claim AND local membership; ADMIN only from group `work-wheels-admin` | `iam/ProvisionedJwtConverter`, `ProvisionedSessionFilter` | Re-run on every request |
| Default deny; explicit role per route; shared by both chains | `SecurityConfiguration.routes()` | |
| Invitations (who may invite whom, single use, 72 h, one PENDING per e-mail, IdP/mail failure compensation, first-login binding) | `organization/InvitationService`, `JdbcMembershipService.bindInvitation`, `AuthentikClient` | |
| Tenant isolation: RLS on `vehicle` tables; vehicle id of another organization is 404, same body as a missing id | V7, `VehicleApiIT` | Identity tables get RLS only on WW-22 (V16) |
| Deactivation, one organization per account, RLS on identity tables, absolute session limit 8 h | WW-86 (#112, #120) and WW-22 (#110) | Open PRs, nothing approved; not on `main` |

**Gaps found at that ref, closed by this story except the Xray split (QA):** a Cucumber set tagged `@REQ_WW-85`; the atomic Tests split from WW-92; a deactivated account that ends with no usable session. Registration by e-mail domain is not implemented on any ref and is not a gap of this delivery.

## Scope

In scope: the gaps above, plus recording the ADR-versus-code contradictions and their owners.

Out of scope, owned elsewhere (declared, not duplicated):

| Topic | Owner | Why |
| --- | --- | --- |
| Deactivation, reactivation, role change, last-Client-Manager rule, admin account list | WW-86 (#112, #120; XD-15a/b) | WW-85 only consumes `account.status` (Jira WW-85 AC5 versus D-10, PR #80) |
| Registration by e-mail domain | Nobody: out of the MVP (PO, 2026-12-14) | Only invitations |
| Memberships, departments, placing an employee, client-organization data | WW-22, WW-13 | WW-13 owns organization creation |
| Local memberships as the single role authority (XD-15d) | Team ADR amendment; Afonso named | Not approved; this spec works under both modes |
| Password recovery, sign-out, invitation e-mail look | Existing | Already tested (`recovery.spec.ts`, `session.spec.ts`) |
| Booking, trip and billing authorization | WW-30/87/88 | They inherit the matrix and RLS rules; they add their own rows |

## Actors and permissions

| Actor | Registration / sign-in | Notes |
| --- | --- | --- |
| Unregistered person | Accepts an invitation | Never gets a role without an invitation row, created by an authorized inviter |
| Employee, Client Manager, Fleet Manager, Technician, Admin | Sign in through the BFF | Roles are separate; ADMIN is never implied (ADR 0014) |
| Admin, Fleet Manager, Client Manager | Invite, each within the [inviter matrix](contracts/existing-access-surface.md#who-may-invite-whom); several roles add up | The invitation form offers only those roles |
| Machine client | Bearer token | Same role and tenant checks as the browser |

## User scenarios and acceptance criteria

Scenarios keep the meaning of each Jira criterion (AC1 to AC6). None was added or reworded; where Jira is silent the gap is noted in the last column of the origin table.

### User Story 1 — Register with a valid invitation (P1) — AC1

**Independent test**: with two client organizations, register one person through an invitation and check that a person without one gets no account and no access.

1. *(AC1, invitation, Existing behaviour)* **Given** a valid, unexpired, unused invitation for `ana@x.example`, **When** Ana completes the activation link and signs in, **Then** she holds exactly the invited role in the invited organization.
2. **Out of scope (PO, 2026-12-14)** *(AC1, domain)* **Given** organization A owns domain `a.example` and `ana@a.example` has no account and no pending invitation, **When** Ana asks to register, **Then** she receives an e-mail with an activation link, and after activating and signing in she holds the role EMPLOYEE in A's default department (and nothing else).
3. **Out of scope (PO, 2026-12-14)** *(AC1, domain refusal)* **Given** no organization owns `other.example` and no invitation exists for `bob@other.example`, **When** Bob asks to register, **Then** no account, no invitation and no e-mail are created, and the response is identical to the response of scenario 2. Jira says "refused"; here it is observable only as "nothing created, nothing sent" (PO to accept, W85-Q6).
4. *(AC1, refusal, Existing behaviour)* **Given** Bob has no invitation and tries the activation flow directly, **When** he opens `/if/flow/ww-invitation-enrollment/` without a valid token, **Then** the flow does not continue (`continue_flow_without_invitation: false`).
5. *(AC1, PO decision 2026-12-16)* **Given** a person who may invite, **When** they open the invitation form, **Then** it offers exactly the roles the matrix allows for the roles they hold; **When** a request names any other role, **Then** the answer is 403 and nothing is created.
6. *(AC1, PO decision 2026-12-16)* **Given** an invitation request with a field outside the contract, such as `roles`, `status` or `inviter`, **When** it is sent, **Then** the answer is 400 `INVALID_REQUEST`, and no invitation, identity or e-mail is created.

### User Story 2 — Sign in, land on the role's home page, tokens stay on the server (P1) — AC2

1. *(AC2, Existing)* **Given** each of the five roles, **When** the person signs in, **Then** the browser lands on `/app/fleet`, `/app/client`, `/app/employee`, `/app/technician` or `/app/admin` and shows only that role's navigation (`login.spec.ts`; the area list is from `e2e/tests/support/env.ts`, Jira does not list it).
2. *(AC2, Existing)* **Given** a signed-in browser, **Then** it holds only the `HttpOnly`, `SameSite=Lax`, `Secure` (over HTTPS) session cookie; no access, ID or refresh token and no script-readable cookie reaches it (`bff.spec.ts`, `BrowserSessionTest.noCookieReadableByScriptsIsEverIssued`).
3. *(AC2, Existing)* **Given** a machine client with a valid access token, **When** it calls the API, **Then** no cookie and no CSRF token are needed and no session is created (`BrowserSessionTest.aBearerRequestNeedsNoCsrfTokenAndNeverCreatesASession`).

### User Story 3 — 401, 403 and CSRF (P1) — AC3

1. *(AC3, Existing)* **Given** no session and no token, **When** any protected route is called, **Then** the answer is 401 `UNAUTHENTICATED` as `application/problem+json`.
2. *(AC3, Existing)* **Given** a caller whose role the route does not allow, **Then** the answer is 403 `ACCESS_DENIED`, on both authentication modes.
3. *(AC3, Existing)* **Given** a cookie-authenticated mutation without a valid CSRF token, **Then** it is refused with 403 `CSRF_TOKEN_REQUIRED` and nothing changes.
4. *(AC3, Engineering recommendation)* **Given** any route that exists in the application, **Then** it has an explicit role rule; a route added without one is unreachable (a route-coverage test enforces this, see [test-strategy.md](test-strategy.md)).

### User Story 4 — Another organization's resources are refused without revealing that they exist (P1) — AC4

1. *(AC4, Existing for vehicles)* **Given** a Client Manager of B and a vehicle of A, **When** B asks for A's vehicle id, **Then** the answer is 404 with the same body as for an id that does not exist (apart from `instance`).
2. *(AC4, PO decision W85-Q11, W85-Q16)* **Given** a Client Manager of B who invites into organization A's id, **Then** the answer is 403 `ACCESS_DENIED`, identical to the answer for an unknown id. The 409 conflicts for an address that is already invited or registered stay as they are (accepted limitation, W85-Q16). On `main` the code refuses with 403 any organization that is not the caller's (the check runs before any lookup, so nothing leaks); the contract table also lists 400 `INVALID_REQUEST` for an unknown organization, which a test must show cannot be reached by a Client Manager. XD-14 says "404 for an unknown or other-organization id"; 403 on `POST /invitations` is the single documented exception (W85-Q11).
3. *(AC4, Existing on the stack)* **Given** two organizations, **Then** `organization`, `department`, `membership` and `invitation` rows of the other organization are invisible even to a query that forgets its filter (WW-22 V16, `OrganizationTenantIsolationIT`).

### User Story 5 — A deactivated account cannot sign in (P1) — AC5

1. *(AC5, Existing on the stack)* **Given** an account deactivated by WW-86, **When** any request arrives with its old session or token, **Then** it gets no authority (the role gate joins `account.status = 'ACTIVE'`).
2. *(AC5, PO decision W85-Q9 option B)* **Given** a deactivated account whose Authentik user is still enabled (synchronization `PENDING`), **When** the person signs in with the right password, **Then** the backend ends the attempt at the callback: no session is kept, the identity provider's session ends as well, the browser lands on `/login?error`, and no stale invitation or ADMIN claim re-provisions the account. If the account status cannot be read, the sign-in is refused too (fail closed).
3. *(AC5, Existing)* **Given** the Authentik user is disabled, **Then** Authentik refuses the password (`login.spec.ts`, seed user `ex.employee`).
4. *(AC5, PO request 2026-12-16)* **Given** a deactivated account and an address that never existed, **When** somebody enters a wrong password or asks for a password recovery, **Then** the public answers are the same (`deactivated-answers.spec.ts`).
5. *(AC5, defect found on 2026-12-16)* **Given** a deactivated person who still has the mailbox, **When** they recover the password, **Then** the account stays disabled in Authentik and the new password is refused.

### User Story 6 — Session expiry asks for sign-in again (P2) — AC6

1. *(AC6, Existing)* **Given** a browser whose backend session has ended (idle 30 min, `WW_SESSION_TIMEOUT`), **When** it calls the API, **Then** it gets 401 and the SPA sends the user to sign in; the sign-in is silent while the Authentik session (8 h) lives (`session.spec.ts`).
2. *(AC6, PO decision W85-Q10)* **Given** an absolute session age of 8 hours (from #112), **When** it is exceeded, **Then** the next request is anonymous and the browser signs in again.

## Main flow of domain registration (out of scope, not built)

```mermaid
sequenceDiagram
    actor P as Person
    participant API as POST /api/v1/registrations
    participant S as RegistrationService (organization)
    participant DB as organization_domain, invitation, account
    participant IdP as Authentik
    P->>API: e-mail, name
    API->>API: parse, normalize, throttle, enqueue (bounded queue; full: 429)
    API-->>P: 202 same body in every case, same work
    API-)S: worker takes the item later
    S->>DB: system scope: exact domain -> organization
    alt eligible, no account, no pending invitation
        S->>DB: INSERT invitation (source DOMAIN, EMPLOYEE, default department), commit
        S->>IdP: create invitation (reuses AuthentikClient), no transaction open
        S-->>P: mail with activation link
    else every other case
        Note over S: nothing created, nothing sent
    end
    P->>IdP: activation link, set password
    P->>API: first sign-in, GET /api/v1/me
    API->>DB: bindInvitation (existing, one UPDATE)
```

## Edge cases

The rows about domains, the registration request and its queue belong to the design that was not chosen.

| Case | Expected result | Label |
| --- | --- | --- |
| E-mail with upper case, spaces, trailing dot, quoted local part, two `@`, more than 254 characters | Normalized or refused as malformed before any lookup; never matched on a partial string | Proposed (engineering) |
| Internationalized domain (`ria.pt` written with a non-ASCII look-alike) | Compared as ASCII (punycode), lower case; a mixed-script or look-alike label does not match an allocated domain | Engineering recommendation |
| Sub-domain (`mail.hospital.pt` when `hospital.pt` is allocated) | No match unless listed (no implicit wildcard) | Proposed W85-Q4 |
| Same domain allocated to two organizations | Impossible: the normalized domain is a global key | Proposed W85-Q4 |
| Public mailbox domain (`gmail.com`) allocated by mistake | Refused when allocated (deny list), so a client cannot be opened to the whole internet | Proposed W85-Q4 |
| Existing Authentik user or local account for the e-mail | Neutral answer, no mail; never a second account | Existing rule (`IDENTITY_EXISTS`) applied neutrally |
| Deactivated person registers again | Neutral answer; account stays deactivated (WW-86 FR-011) | Existing on the stack |
| Pending invitation for the e-mail (any role or organization), including a DOMAIN invitation younger than 72 h | Neutral answer, nothing created; the invitation keeps its role and organization (one PENDING per e-mail). A repeat never revokes and replaces a live link | Proposed W85-Q5, W85-Q8 |
| Same mailbox written with a sub-address (`ana+1@a.example`, `ana+2@a.example`) | One throttle key (domain + local part cut at the first `+`); the invitation goes to the address as entered | Proposed W85-Q8 |
| Burst of requests, in-process queue full | 429 `TOO_MANY_REQUESTS` (load, not eligibility); queued items are lost on a restart and the person repeats | Proposed W85-Q6, W85-Q8 |
| Domain typed wrongly, owned by someone else, or later expired and re-registered | Every holder of an address there can register as EMPLOYEE; no proof of control exists | Risk, PO decision W85-Q17 |
| Two simultaneous requests for one e-mail | One invitation and one mail (partial unique index on PENDING e-mail); the other request is neutral | Existing index |
| Domain removed from the organization after the mail was sent | Pending domain invitations of that domain are revoked in the same transaction as the removal | Proposed |
| Authentik or mail down during registration | Local row withdrawn (as invitations), answer unchanged, failure logged and counted | Proposed W85-Q6 |
| Person changes the e-mail in Authentik before first sign-in | Binding compares token e-mail with the stored one: no membership | Existing |
| Domain-registered person later changes e-mail to another organization's domain | Organization never changes (V17 trigger on the stack) | Existing on the stack |
| Employee leaves the client but the mailbox still works | Access continues until an administrator deactivates the account by hand | Accepted limitation (PO, 2026-12-16) |

## Requirements

Functional requirements (origin of each in the table at the end):

- **FR-001** Registration is possible only by a valid invitation. Anyone else is refused. There is no open self-registration. *(Jira AC1; ADR 0014 also allows an e-mail domain, which the PO left out of the MVP on 2026-12-14)*
- **FR-002** Each allocated domain is stored normalized (ASCII, lower case) and belongs to exactly one client organization, and is managed by the Fleet Manager. *(**Out of scope (PO, 2026-12-14)**)*
- **FR-003** The e-mail is normalized and validated before lookup (rules in [data-model.md](data-model.md) §Normalization). *(**Out of scope (PO, 2026-12-14)**)*
- **FR-004** A registration request returns the same status and body, after the same amount of work on the request thread, whether the domain is unknown, the account exists, an invitation is pending, a mail will be sent, or delivery later fails. The request thread only parses, normalizes, throttles, enqueues and answers 202; eligibility, the identity-provider lookup, the invitation and the mail run in a worker, with no database transaction held across a remote call. *(**Out of scope (PO, 2026-12-14)**)*
- **FR-005** The only proof of e-mail ownership is the single-use link sent to that address; no membership exists before the first verified sign-in binds the invitation. The e-mail, `email_verified` or role claims from the token alone never create a membership. *(Existing)*
- **FR-006** A domain-registered account gets exactly role EMPLOYEE in the allocating client organization and its default department; never an operator role, Client Manager or ADMIN. The role and organization are read from the stored row, never from the request or the token. *(**Out of scope (PO, 2026-12-14)**)*
- **FR-007** An explicit invitation takes precedence over the domain path; there is at most one PENDING invitation per e-mail. *(At most one PENDING: Existing; the domain path: **Out of scope (PO, 2026-12-14)**)*
- **FR-008** An existing or deactivated account is never re-provisioned by registration, invitation or an ADMIN claim. *(Existing on the stack, WW-86 FR-011)*
- **FR-009** The organization of an account is fixed at its first membership and is not re-derived from the e-mail domain at later sign-ins. *(Existing on the stack, V17)*
- **FR-010** Local rows and Authentik state never diverge for good: a rollback withdraws the Authentik invitation; a lost response is cleaned up by name. *(Existing pattern, reused)*
- **FR-011** The registration route is limited per address (key: lower-case domain + local part cut at the first `+`), per domain (mails per hour), per organization (PENDING DOMAIN invitations) and per source (the client address forwarded by the trusted reverse proxy only, ADR 0015). While a PENDING DOMAIN invitation for the address is inside its 72 h validity a repeat creates nothing (no revoke-and-replace). Limits are configuration. *(**Out of scope (PO, 2026-12-14)**)*
- **FR-012** After sign-in the browser lands on its role's home page; tokens never reach the browser. *(Official AC2; Existing)*
- **FR-013** Machine clients use bearer tokens, with the same role and tenant checks and no cookie or CSRF. *(Official AC2; Existing)*
- **FR-014** A deactivated account cannot complete sign-in and holds no session with authority. The refusal happens at the sign-in callback, the session is dropped, and an unreadable account status refuses as well. Recovering the password never enables it again, and the public answers do not tell it from an unknown address. *(Official AC5; mechanism PO decision W85-Q9 option B)*
- **FR-015** A session ends after 30 minutes without a request and 8 hours after its sign-in, however active. The next call is then 401 and the user is asked to sign in again. *(Official AC6; limits PO decision W85-Q10)*
- **FR-016** No credential is 401, wrong role is 403, a cookie mutation without CSRF is refused. All errors are Problem Details with a stable `code`. *(Official AC3, ADR 0016; Existing)*
- **FR-017** Another organization's resource is indistinguishable from a missing one. The documented exception is `POST /invitations`: 403 for another organization's id and for an unknown one alike (W85-Q11). *(Official AC4)*
- **FR-018** Every route has an explicit rule; the 401/403/404/CSRF matrix is tagged `@REQ_WW-85` and mapped to atomic Xray Tests (nine tags: AC1a, AC2a, AC2b, AC3a, AC3b, AC3c, AC4, AC5, AC6; W85-Q15). *(Jira "Tests and Xray"; Engineering recommendation for the route-coverage test)*
- **FR-019** An invitation request may hold only `email`, `name`, `role` and `organizationId`; any other field is 400 with no effect. The invitation form offers only the roles the person may invite. *(PO decision 2026-12-16)*

Business rules used: BR17 (tenant isolation, Official). No new business rule is introduced as approved.

## Contracts with other stories (summary; details in [contracts/](contracts/))

| With | Need | State |
| --- | --- | --- |
| WW-86 | `account.status` read at sign-in (new method on `MembershipService`); profile e-mail source (Q16, proposal A); refusal of disabled identities at sign-in is WW-85's (WW-86 contract table) | Developer contract, not agreed |
| WW-13 | Nothing: the allocated domains are out of scope | Closed (PO, 2026-12-14) |
| WW-22 | Default department of a client organization (V8 `is_default`); RLS V16 on `invitation` and `organization` | Existing on the stack |
| Team / PO | ADR 0014 amendment (registration by invitation only in the MVP, XD-15d), ADR 0018 status text fix | Pending |

## Security and tenant isolation

This section describes the registration route of the design that was not chosen (**Out of scope (PO, 2026-12-14)**). None of that surface exists.

- The registration route is unauthenticated and sends e-mail: the main new attack surface. Controls: neutral answers with constant work on the request thread (queue and worker), throttles per address, domain, organization and source, mail only to addresses of allocated domains, single-use 72 h links never revoked by a repeat request, public-mailbox deny list. Residual risks, recorded in [plan.md](plan.md): queued requests are lost on a restart; no proof that the allocated domain belongs to the client (W85-Q17).
- The domain lookup runs before any tenant exists. It is a bounded system-scope read of one exact normalized domain, the same pattern as `JdbcMembershipService.findBySubject` on the stack (XD-16: system scope is never a substitute for authorization). It returns the organization id to the service and nothing to the caller.
- `organization_domain` has RLS: a Client Manager sees only its organization's domains; only the Fleet Manager writes them.
- A uniqueness violation on a domain must never be reported to a non-operator caller as "taken by another organization" (it would leak that organization's domain). Only the operator, who sees every organization, gets the conflict code.
- Security-critical parts (public route, CSRF exemption, enumeration, token e-mail trust) need an independent security review before implementation. This is not an approval.

## Success criteria

- **SC-001** (**Out of scope (PO, 2026-12-14)**) Every domain-registration outcome (eligible, unknown domain, existing account, pending invitation, deactivated, delivery failure) returns byte-identical status and body (apart from `instance` and a request id), asserted by one parameterized test, and a planned timing test (identity-provider stub delayed 2 s) shows request latency independent of eligibility.
- **SC-002** (**Out of scope (PO, 2026-12-14)**) No domain-registered account can ever hold a role other than EMPLOYEE, asserted across 100 generated e-mail/domain combinations including case, whitespace, punycode and sub-domain variants (jqwik, planned).
- **SC-003** (**Out of scope (PO, 2026-12-14)**) Two organizations cannot both own one normalized domain, asserted at database level with concurrent inserts.
- **SC-004** A deactivated account ends with no session at sign-in and a 401/403 on every route on both authentication modes.
- **SC-005** The matrix in [test-strategy.md](test-strategy.md) §Matrix has no row without a named test; rows without a test are listed as gaps with an owner.
- **SC-006** Every scenario carries `@REQ_WW-85`, one part tag (nine parts) and `@TEST_pending` until QA splits WW-92 and gives the real keys; none is claimed executed in Xray.

## Decisions and open points

Answers are in [decisions.md](decisions.md). The table keeps the original question and recommendation. Still open: W85-Q12 (team), W85-Q15 (QA creates the keys). W85-Q18 was approved by the PO on 2026-12-16.

| Id | Question | Owner | Recommendation |
| --- | --- | --- | --- |
| W85-Q1 | Who maps a domain to an organization? | PO / Afonso | Fleet Manager, through the organization record owned by WW-13 |
| W85-Q2 | Is domain registration offered to the operator organization? | PO | No: client organizations only |
| W85-Q3 | Role and department of a domain-registered person | PO | EMPLOYEE, default department |
| W85-Q4 | Sub-domains, one domain in two organizations, public mailbox domains | PO / engineering | Exact match, globally unique, deny list |
| W85-Q5 | Invitation versus domain registration for the same e-mail | PO / engineering | Invitation wins |
| W85-Q6 | Neutral answer, constant work, delivery failure, loss of queued items on restart | Engineering / security review; PO for the residual | Always 202 after constant work; accept the residual |
| W85-Q7 | Approval step by the Client Manager | PO | None for EMPLOYEE |
| W85-Q8 | Abuse limits, throttle key, source key behind the proxy | Engineering / Nuno (proxy); PO for the values | Throttle key without `+tag`, per-domain and per-organization caps, no revoke-and-replace |
| W85-Q9 | Meaning of "cannot sign in" for a deactivated account | Afonso / Francisco / PO | Refuse at the callback and drop the session |
| W85-Q10 | Confirm 30 min idle and 8 h absolute | PO | Confirm both |
| W85-Q11 | 403 versus 404 on `/invitations` | PO / Afonso / Francisco | Keep 403, document the exception |
| W85-Q12 | ADR 0014 amendment, ADR 0018 text, XD-15d | Team | One amendment, after PO answers |
| W85-Q13 | Shared-file order with #112 and #110 | Afonso / Francisco | Rebase late |
| W85-Q14 | Q16: account e-mail from the verified invitation | Afonso with Francisco | Accept proposal A |
| W85-Q15 | Split WW-92 into atomic Tests: ten tags (AC1a, AC1b, AC2a, AC2b, AC3a, AC3b, AC3c, AC4, AC5, AC6) or six | QA / story author | Ten; never edited by an agent |
| W85-Q16 | 409 `INVITATION_PENDING` and `IDENTITY_EXISTS` reveal another organization's invitation or an account anywhere | PO / Afonso / Francisco | Accept for authorized inviters and record it, or answer neutrally |
| W85-Q17 | No proof that an allocated domain belongs to the client | PO | Client Manager confirmation or DNS proof before the domain becomes active |
| W85-Q18 | Oracles from the test design that need a human answer (CSRF versus role precedence, landing page of a two-role person, inviter matrix, CORS, sign-out route, CSRF endpoint for bearer) | QA / Afonso | Answered in review-questions.md W85-Q18 |

## Requirement origin

| Requirement | Origin |
| --- | --- |
| FR-001 | FR-M1, UC11, N5, ADR 0014, Jira AC1 |
| FR-002 to FR-004, FR-006, FR-007, FR-011 | None approved (no source defines domain registration): Proposed W85-Q1 to Q8 |
| FR-005, FR-010 | ADR 0014, Product Specification §5.2 (possession of the mail; ADR 0018 is superseded, historical context only), `InvitationService` |
| FR-008, FR-009 | WW-86 FR-011, V17, ADR 0016 amendment (PR #67), PO answer PR #108 |
| FR-012, FR-013 | FR-M1, Jira AC2, ADR 0014, §5.2 |
| FR-014 | Jira AC5, D-10 (PR #80); Jira does not define "sign in" |
| FR-015 | Jira AC6, Product Specification §5.2; Jira gives no duration |
| FR-016 | FR-M2, Jira AC3, ADR 0016, §5.2 |
| FR-017 | BR17, Jira AC4, XD-14 (pending), §5.2 |
| FR-018 | Jira "Tests and Xray", XD-16, QA Manual |
| FR-019 | PO decision 2026-12-16 ([decisions.md](decisions.md)) |

## Verification strategy (summary)

Existing JUnit, MockMvc and Playwright tests are mapped to the six ACs, but two of them do not prove what their name says: the Playwright "deactivated account cannot sign in" uses a user disabled in Authentik (nothing about the application's own deactivated state, AC5), and "when the backend session ends" clears the cookie instead of expiring a session (AC6). The real gaps were the deactivated-sign-in end state, the idle-timeout configuration, a route-coverage test, and a two-organization row for every new route. Details and the matrix: [test-strategy.md](test-strategy.md). The scenario-level oracles are in `test-design/` (written by an independent designer, designed only, not approved).

## Approval status

PO decisions recorded on 2026-12-14 and 2026-12-16, and go-ahead for the implementation stated by the PO on 2026-12-16 ([decisions.md](decisions.md)). Not yet given: independent human review of the pull request, QA verification, the team's approval of the ADR 0014 amendment.
