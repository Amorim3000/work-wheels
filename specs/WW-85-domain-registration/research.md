> Status: **In implementation** (2026-12-16). PO decisions of 2026-12-14 and 2026-12-16 are applied: [decisions.md](decisions.md). Go-ahead: the PO's statement recorded there, not a formal review. Independent human review and QA verification: pending.

# Research: WW-85

Sources are cited as file + ref. Refs: `main` = origin/main 20e7711; `stack` = origin/WW-91-integration-base 4518f49 (merges WW-86 #120 1d4ea45, WW-22 #110 517a430, WW-86 #112 c4700fc). Tests were read, not run.

## R0. What exists (summary of the audit, re-verified)

- Role gate: `iam/ProvisionedJwtConverter.java:44-81` (main). First login with no membership calls `memberships.bindInvitation` using claims `ww_invite`, `ww_role`, `email` (:73-81).
- Binding: `organization/JdbcMembershipService.java:71-124` (main); on stack `:164-230`, which first locks the account row (`lockedStatus`, `:299-304`, `FOR UPDATE`) and refuses a DEACTIVATED subject, then consumes the invitation with one UPDATE (status, role, `lower(email)`, expiry) and inserts membership.
- Invitation creation with Authentik compensation: `organization/InvitationService.java:62-122, 158-179`; `invitation` table V3 (`invited_by NOT NULL`, partial unique index `uq_invitation_pending_email` on `lower(email)` where PENDING).
- Authentik enrollment flow `ww-invitation-enrollment`, `continue_flow_without_invitation: false` (`app/authentik/blueprints/work-wheels.yaml:209-239`); claims `ww_role`, `ww_invite` mapped at `:256-270`.
- Route gate: `iam/SecurityConfiguration.java:82-140` (main), stack adds routes (lines ~100-246 there).
- `GET /api/v1/me` on a subject with no active membership: AccessDenied, 403 (`api/MeController.java:27-31` stack; `SecurityApiTest.meDeniesAnUnboundIdentityWithoutInvitationClaims`).

## R1. Where does the domain check run? (decision: backend, Engineering recommendation)

| Option | For | Against |
| --- | --- | --- |
| A. Backend endpoint issues the existing invitation (recommended) | Reuses invitation table, partial unique index, binding, compensation, mail, Authentik flow; mapping data stays in one database; account row and role come from a stored row | New unauthenticated route; needs abuse controls |
| B. Authentik self-enrollment flow with e-mail stage and an expression policy | No new public backend route | The domain list would have to be mirrored into Authentik (two sources of truth); role/organization would have to be set by Authentik attributes, which the code deliberately never trusts (`ww_role` claim ADMIN/unknown ignored, role read from the stored row); needs a new blueprint and a new test harness |
| C. Social or external IdP login with verified e-mail | Verified e-mail from the IdP | Not in any ADR; new dependency; out of scope |
| D. Backend trusts the `email` claim at first sign-in and auto-creates the membership if the domain matches | No mail step | Unverified e-mail (`email_verified` is false by design, ADR 0018): account takeover. Rejected |

Decision: A. Rejected: B (duplication), C (scope), D (security).

## R2. Neutral answer versus useful error

Login says "unknown user is refused without revealing" (`login.spec.ts`) and recovery does not reveal whether an account exists (`recovery.spec.ts`). Invitations return explicit 409 `IDENTITY_EXISTS` only to an authorized inviter. A public route has no authorized caller, so it must answer identically. Cost: a person with a mistyped domain gets no feedback; the page text says "if your address is eligible, you will receive an e-mail", and the Client Manager can invite instead.

Delivery failure: returning 502 only in the eligible branch would reveal eligibility during an outage. Options: always 202 and log/count the failure (recommended); 202 plus an outbox with retry (more code, not needed for the first version). Timing is the same problem: identical bodies do not hide eligibility if an eligible request takes longer (identity-provider call, mail) and holds a connection meanwhile. So the request thread does constant work and a bounded queue feeds a worker (plan.md); the cost is that queued items are lost on a restart, an accepted residual. Proposed W85-Q6.

## R3. Role and department of a domain-registered person

| Option | Result |
| --- | --- |
| A. EMPLOYEE, default department (V8 `is_default`) (recommended) | Lowest privilege; the DB trigger (stack V17) already refuses an EMPLOYEE in the operator organization and guarantees one organization per account; a Client Manager moves the person with WW-22 |
| B. No role until a Client Manager approves | Safer against a mailbox that no longer belongs to the client; adds a pending state, a queue UI and an endpoint; ADR 0014 says registration "is open" for the domain |
| C. Role chosen by the person | Rejected: privilege escalation |

Recommendation A, with B kept as the option if the PO wants approval (W85-Q7).

## R4. Domain matching rules

- Exact match on normalized ASCII domain, no implicit sub-domain: avoids a parent domain owner taking over a sub-domain owned by another client; list sub-domains explicitly when wanted.
- Global uniqueness: a primary key on the domain. A per-organization unique index would allow two organizations to claim the same domain.
- Deny list of public mailbox providers when allocating, so the Fleet Manager cannot open an organization to anyone with a free mailbox.
- Normalization: lower-case; strip surrounding whitespace; reject trailing dot, spaces, control characters, quoted local parts, comments, more or fewer than one `@`; max 254 characters for the address, 253 for the domain, 63 per label. IDN: convert with `java.net.IDN.toASCII(..., USE_STD3_ASCII_RULES)`. Note: the JDK class implements IDNA 2003, not 2008; not verified here whether that is sufficient for the languages of the client domains. Fallback: accept only ASCII-LDH domains in v1 and treat non-ASCII input as not eligible. To settle at implementation.
- Plus-addressing: the address is kept as typed (`a+b@x` is a distinct address, as in invitations). Only the throttle key cuts the local part at the first `+`, so sub-addresses of one mailbox share one limit (abuse control, W85-Q8). Whether they are "the same person" is not decided and not needed.

## R5. Deactivated sign-in (AC5)

On the stack, deactivation commits locally first, then disables the Authentik user with persistent retry (`AccountAdministration.deactivate`, state `DEACTIVATED_SYNC_PENDING` until done). Between the two steps Authentik still accepts the password; the backend creates a session; `JdbcMembershipService.findBySubject` returns nothing for a non-ACTIVE account, so the person gets 403 everywhere and the SPA shows an unprovisioned state. That is "no authority", not "cannot sign in".

| Option | Effect |
| --- | --- |
| A. Keep as is | No code; AC5 wording not literally met in the sync window |
| B. At the OIDC success handler, if the account is DEACTIVATED, invalidate the session and redirect to `/login?error` (recommended) | Literal AC5; one small status read; needs a distinguishing read (a new `MembershipService` method) because an invited-but-not-yet-bound subject also has no memberships |
| C. B plus invalidating a live session in `ProvisionedSessionFilter` | Kills sessions opened before deactivation; WW-86 already guarantees no authority on the next request, and the filter is a file #112 changes |

Risk of B: silent re-login loop if the SPA retries; the error route must not start a new authorization request (test). Owner of the decision: Afonso with Francisco; the product wording is the PO's.

## R6. Session expiry (AC6)

Main: idle 30 min (`WW_SESSION_TIMEOUT`), Authentik 8 h; ADR 0018 point 7 says the backend session is shorter and renews silently. Stack: absolute 8 h (`browser-session-max-age`, `ProvisionedSessionFilter.tooOld`), labelled "behaviour change to confirm" in #112. WW-85 owns the AC, WW-86's PR owns the code: the PO must confirm both values (W85-Q10). No new session code is proposed.

## R7. 403 versus 404 for other organizations (AC4, W85-X7)

Vehicles: 404 identical to a missing id. `POST /invitations`: 403 for a Client Manager acting outside its own organization (the check runs before any lookup); 400 `INVALID_REQUEST` for an unknown organization when a Fleet Manager asks. A Client Manager sees 403 for every organization other than its own, existing or not, so nothing leaks. Options: keep 403 and record an exception to XD-14 (recommended: no change to delivered PR #67 behaviour, a refusal about the caller's authority, not a lookup of a resource by id); or change to 404 (consistent, but the WW-86 stack already uses 404 `MEMBER_NOT_FOUND` for role targets and 403 `TARGET_NOT_ALLOWED` for policy refusals, so the product has both for good reasons). New routes follow XD-14 (404, e.g. `GET /organizations/{id}/email-domains`); the `/invitations` 403 is the single documented exception. A test must show that no organization id makes a Client Manager see a different answer (the designer's reading of the contract table is 403 for an existing id and 400 for an unknown one). W85-Q11.

## R8. CSRF on the public registration route

Anonymous mutations on the browser chain are refused 401 today. `GET /api/v1/csrf` allows anonymous callers but binds a token to a new session. Options: (a) exempt only `POST /api/v1/registrations` from CSRF (recommended: no session or victim state is acted on; the action is reachable by any direct caller anyway; throttling is the real control); (b) require the token, creating an anonymous session per attempt. Needs the security review. Whichever is chosen, a signed-in user calling the route with a cookie but no token must get the same answer as anyone else (tested).

## R9. Rejected: reserving a migration number

First free number on the composed tree is V22 (branch WW-33-relocate-vehicles, a797945, reaches V21), but the number is taken at rebase, named by purpose: "organization email domains and invitation source".
