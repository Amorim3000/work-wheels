> Status: **In implementation** (2026-12-16). PO decisions of 2026-12-14 and 2026-12-16 are applied: [decisions.md](decisions.md). Go-ahead: the PO's statement recorded there, not a formal review. Independent human review and QA verification: pending.

# Review questions: WW-85

## Part 1. Domain registration (no approved source defines it)

### W85-Q1. Who maps an e-mail domain to an organization?
- **Answer:** domain registration is out of the MVP, only invitations (PO, 2026-12-14). Closes this question.
- **Owner:** PO, with Afonso (story author). Not answered by Jira, ADR 0014, WW-13, WW-22 or WW-86.
- **Options:** (A) Fleet Manager (operator) on the organization record, set after the contract is signed; (B) Admin (technical role, no business permission); (C) the client's Client Manager, self-service; (D) fixed in configuration or seed.
- **Example:** Hospital da Ria is created by the Fleet Manager (WW-13); under A she also enters `hospitaldaria.example`. Under C a Client Manager could type any domain, including another client's.
- **Recommendation:** A. C needs proof of domain ownership that the product does not have. B contradicts "admin rights are never implied" for business data.
- **Consequence:** A means a new `email-domains` sub-resource on the WW-13 organization record and a role rule on one PUT route; C or B changes the route's role list and the matrix rows.

### W85-Q2. Is domain registration offered for the operator organization?
- **Answer:** domain registration is out of the MVP, only invitations (PO, 2026-12-14). Closes this question.
- **Owner:** PO. **Options:** yes / no. **Recommendation:** no; fleet managers, technicians and admin come by invitation or the Authentik admin group. The stack database already forbids an EMPLOYEE in the operator organization (V17 trigger), so a domain there could not work for the role proposed in Q3.
- **Consequence:** if yes, a different default role would be needed, which no source defines.

### W85-Q3. Which role and department does a domain-registered person get?
- **Answer:** domain registration is out of the MVP, only invitations (PO, 2026-12-14). Closes this question.
- **Owner:** PO. ADR 0014 says only that registration is open to the domain.
- **Options:** (A) EMPLOYEE in the organization's default department; (B) no role until a Client Manager approves (see Q7); (C) role chosen by the person (rejected).
- **Example:** `ana@hospitaldaria.example` registers and lands on `/app/employee` in the default department "General"; the Client Manager can move her with WW-22.
- **Recommendation:** A. **Consequence:** B adds a pending state and a UI.

### W85-Q4. Sub-domains, one domain in two organizations, public mailbox domains
- **Answer:** domain registration is out of the MVP, only invitations (PO, 2026-12-14). Closes this question.
- **Owner:** PO for product intent, engineering for mechanics.
- **Options:** exact match only, or parent matches children; one organization per domain, or several; free-mail domains allowed or denied.
- **Example:** `hospital.pt` is allocated; `mail.hospital.pt` is not. With "parent matches children" a different company owning `mail.hospital.pt` would be admitted. If two clients share `shared.example`, one registration cannot decide which organization.
- **Recommendation:** exact match, globally unique, deny a configured list of public mailbox providers. **Consequence:** shared domains need an invitation.

### W85-Q5. Invitation versus domain registration for one e-mail
- **Answer:** domain registration is out of the MVP, only invitations (PO, 2026-12-14). Closes this question.
- **Owner:** PO / engineering. **Options:** (A) invitation wins, registration answers neutrally and sends nothing; (B) registration consumes the invitation; (C) registration replaces the invitation. **Recommendation:** A, which falls out of the single-PENDING index. **Example:** Rui invites `eva@hospitaldaria.example` as Client Manager; Eva also asks to register; she must use Rui's link and keep the Client Manager role. **Consequence:** C could silently downgrade a role.

### W85-Q6. Neutral answer, constant work, delivery failure, queue loss
- **Answer:** domain registration is out of the MVP, only invitations (PO, 2026-12-14). Closes this question.
- **Owner:** Engineering with an independent security review; PO for the residual. **Options:** (A) always 202 after constant work on the request thread (parse, normalize, throttle, enqueue); a worker does eligibility, identity lookup, invitation and mail with no transaction held across a remote call; failures logged and counted; (B) A plus an outbox table that survives a restart; (C) synchronous processing with 502 on failure (leaks eligibility by status and by timing). **Recommendation:** A. **Example:** with synchronous processing an eligible request takes about 2 s (identity provider and mail) and an unknown domain 5 ms; an attacker needs no body difference to tell them apart. **Consequence:** with A a person may wait for a mail that never comes, and queued items are lost on a restart (the person repeats); the alert on `registration_delivery_failed`, the planned timing test and the Client Manager's invitation path are the remedies. Queue full is 429, a statement about load. **PO:** accept the crash-loss residual, or ask for B. Jira says "refused": under A it is observable only as "no account, no invitation, no mail" (PO to accept).

### W85-Q7. Should a Client Manager approve domain registrations?
- **Answer:** domain registration is out of the MVP, only invitations (PO, 2026-12-14). Closes this question.
- **Owner:** PO. **Options:** no approval (recommended: the role is the lowest and the domain is the control ADR 0014 names); approval before any access. **Consequence:** approval adds a pending state, a list endpoint and a notification.

### W85-Q8. Abuse limits on the public route
- **Answer:** domain registration is out of the MVP, only invitations (PO, 2026-12-14). Closes this question.
- **Owner:** Engineering; Nuno (reverse proxy, ADR 0015) for the source key and where the limit lives; PO for the values. **Proposed:** throttle key = lower-case domain + local part cut at the first `+` (the invitation still goes to the address as entered); existing per-address cooldown; per-domain mails per hour; PENDING DOMAIN invitations per organization (values Proposed: 1 mail per address per 15 minutes, 10 requests per source per minute, caps to be set by the PO); source = client address forwarded by the trusted proxy only. **No revoke-and-replace:** while a PENDING DOMAIN invitation is inside its 72 h validity a repeat creates nothing, so nobody can invalidate a victim's link.
- **Example:** without the `+` rule, `victim+1@a.example` to `victim+9999@a.example` each get a mail, a row and an Authentik invitation; any local part at an allocated domain also bounces to non-existent mailboxes, hence the per-domain and per-organization caps. **Not verified:** whether the proxy already limits requests or sets a trusted forwarded address. **Consequence:** without limits an attacker can mail-bomb a client's staff and damage the sender reputation. WW-87 reuses the same limiter component for its payment routes (429 + `Retry-After`).

## Part 2. Sign-in, session, status codes

### W85-Q9. What does "a deactivated account can't sign in" mean?
- **Answer:** **option B**, refuse at the callback and drop the session (PO, 2026-12-14). Built.
- **Owner:** Afonso and Francisco (Jira WW-85 AC5 versus D-10 on PR #80; WW-86 says the refusal is WW-85's), PO for wording.
- **Options:** (A) no authority is enough (today on the stack: 403 everywhere, but a session exists while the Authentik user is still enabled); (B) refuse at the callback and drop the session (recommended); (C) B plus kill live sessions in the filter.
- **Example:** Marta is deactivated while Authentik retries; she enters the right password. Under A she sees an empty app that answers 403; under B she lands on `/login?error`.
- **Consequence:** B needs `MembershipService.isDeactivated` from WW-86; C touches the file that #112 changes.

### W85-Q10. Confirm session limits
- **Answer:** **confirmed**, 30 min idle and 8 h absolute (PO, 2026-12-14).
- **Owner:** PO. Main: idle 30 min. #112: absolute 8 h, "behaviour change to confirm". ADR 0018 says the backend session is shorter than Authentik's 8 h. **Recommendation:** confirm both. **Consequence:** without 8 h, a claim removed in Authentik lives as long as the session is used.

### W85-Q11. 403 or 404 for another organization on `POST /invitations`? (W85-X7)
- **Answer:** **keep 403**, a documented exception to XD-14, with the same answer for existing and unknown ids (PO, 2026-12-14).
- **Owner:** PO, Afonso, Francisco (XD-14 scope). **Options:** keep 403 and document the exception; change to 404. **Example:** a Client Manager of B posts an invitation for A's id: 403 today for any id that is not B's, existing or not, so nothing leaks. The test designer reads the contract table as 403 for an existing foreign id and 400 for an unknown one, which would let B tell which ids exist: a test must settle this, and the equality of the two answers is not optional whichever status is chosen. New routes (`email-domains`) follow XD-14 (404); `/invitations` is the single documented exception. **Recommendation:** keep 403. **Consequence:** 404 means changing delivered PR #67 behaviour and tests.

## Part 3. Documents and process

### W85-Q12. ADR amendments (W85-X1, W85-X2, W85-X4, W85-X8, W85-X9)
- **Answer:** open (team). The role authority stays `CLAIMS_AND_MEMBERSHIPS`, the approved rule.
- **Owner:** Team (the author may not edit approved ADRs). **Content:** ADR 0014 amendment recording that the MVP registers by invitation only; XD-15d (local memberships; ADMIN first-time provisioning only); `authentication.md` calling ADR 0018 "Proposed" while its status is Superseded; add `CSRF_TOKEN_REQUIRED` to the ADR 0016 code list; ADR 0004 "roles from groups claim" text.

### W85-Q13. Shared-file order
- **Answer:** the branch composes #112 and the head of #110 locally; production edits are small and additive. The merge order stays with the owners.
- **Owner:** Afonso, Francisco. WW-85 edits `SecurityConfiguration`, `BrowserSecurityConfiguration`, `JdbcMembershipService`, `InvitationService`, which #110, #112, #120 also change (WW-22 plan says "coordinate with WW-85"). **Recommendation:** matrix tests first (no production files), then rebase late on the merged stack.

### W85-Q14. Account e-mail source (Q16)
- **Answer:** **proposal A** (PO, 2026-12-14, with WW-86 Q16). Already built by #112.
- **Owner:** Afonso with Francisco. **Recommendation:** accept proposal A: e-mail of the verified invitation, refreshed at sign-in.

### W85-Q15. Split WW-92 into atomic Tests
- **Answer:** nine parts (AC1b is dropped with the domain path). The keys are still pending: QA creates them.
- **Owner:** QA or story author. Jira is never edited by an agent. Keys: `TBD-new (split of WW-92)`. **Options:** six (one per criterion) or ten tags (AC1a invitation, AC1b domain, AC2a browser, AC2b machine, AC3a 401, AC3b 403, AC3c CSRF, AC4, AC5, AC6), which the test design recommends because AC1 to AC3 each hold different behaviours. **Recommendation:** ten; if QA keeps six the tags merge and no scenario changes.

### W85-Q16. Does `POST /invitations` leak another organization's invitation or an account?
- **Answer:** **option A**, accepted and recorded as a limitation: an inviter must already know the address (PO, 2026-12-14).
- **Owner:** PO, Afonso, Francisco. **Today:** 409 `INVITATION_PENDING` is global per e-mail and 409 `IDENTITY_EXISTS` looks at accounts of every organization, so an inviter of organization B learns that another organization invited, or already has an account for, that address. BR17 (tenant isolation) and XD-14 point the other way; the test design writes the oracle as isolation, so it would fail today.
- **Options:** (A) accept it for authorized inviters and record it as a limitation (an inviter must know the address; the e-mail is not a tenant secret); (B) answer without naming the cause (same 201 or a neutral 202 for the inviter, with the mail handled as for registration); (C) scope the pending index per organization (breaks the one-PENDING-per-address rule used by binding). **Example:** Eva (B) invites `rui@a.example`; she gets 409 `INVITATION_PENDING`, which tells her A invited Rui. **Recommendation:** A with a note, unless the PO wants B; C is not advised. **Consequence:** B changes delivered invitation behaviour (PR #67) and tests.

### W85-Q17. Proof that an allocated domain belongs to the client
- **Answer:** domain registration is out of the MVP, only invitations (PO, 2026-12-14). Closes this question.
- **Owner:** PO. **Risk:** a Fleet Manager typing a wrong or third-party domain, or a domain that later expires and is re-registered by someone else, gives every holder of an address there EMPLOYEE access (bookings, deposit holds). The deny list is a partial control only; W85-Q7 (no approval step) makes it worse.
- **Options:** (A) none, trust the Fleet Manager; (B) the Client Manager confirms the domain list of its organization before it becomes active; (C) a DNS TXT proof; (D) allocated domains expire and need re-confirmation. **Example:** `hospitaldaria.example` lapses and a stranger registers it. **Recommendation:** B for the first version (no new infrastructure), C if the PO wants it; A is acceptable only if the PO records the risk. **Consequence:** B adds a pending state to a domain.

### W85-Q18. Oracles of the test design that need a human answer
- **Answer:** the prepared oracles are kept. Where they left the answer open, the existing contract and behaviour are used as a **regression reference**, listed in [decisions.md](decisions.md#regression-references-w85-q18). **Approved by the PO on 2026-12-16**, including manual deactivation of an employee who leaves; an extra field in an invitation became 400.
- **Owner:** QA, Afonso. Each is an expected outcome the test designer could not take from an approved source; the questions were: (1) wrong role plus cookie without CSRF token: `CSRF_TOKEN_REQUIRED` or `ACCESS_DENIED` (both 403); (2) anonymous call to an unlisted route: 401 (designer) versus the existing test, which covers the authenticated 403 only; (3) landing page of a person with two roles; (4) the inviter matrix and the role set of each route exist only as code (PS N5 mentions invitation by the Client Manager only, the code also lets the Fleet Manager and Admin invite); (5) CORS policy (none stated; `Idempotency-Key` and `PATCH` are not allowed by the current configuration); (6) the sign-out route name and the status of `GET /api/v1/csrf` for a bearer caller; (7) the instant of the 72 h and 30 min boundaries (inclusive or not); (8) a valid cookie with an invalid bearer header: 401 (contract-derived). The spec accepts the limitation that an employee who leaves keeps access until deactivated; the PO accepted it.

## Part 4. Contradictions found (ADR text, other ADR, code)

| # | Contradiction | Who resolves |
| --- | --- | --- |
| W85-X1 | ADR 0014 (domain or invitation) versus code (invitation only); ADR 0018's human decision says invitation-only describes the present implementation | The PO left the domain path out of the MVP (2026-12-14): the code is right for the MVP. The team amends the ADR text (W85-Q12); `po-divergences` row 8 says so |
| W85-X2 | ADR 0018 status Superseded versus `authentication.md` "Proposed" | Team (documentation) |
| W85-X3 | ADR 0004 "roles from the groups claim" versus code (claim AND membership) | Informational |
| W85-X4 | Product Specification §4.3/§5.2 (official, live: authorities come from explicit local memberships, not unverified group claims) and XD-15d (pending) versus code default (claim AND membership) | Team and PO; WW-85 developer named. The official text, not only the proposal, names the gap |
| W85-X7 | XD-14 404 versus `/invitations` 403 and 400 | W85-Q11 |
| W85-X8 | `CSRF_TOKEN_REQUIRED` not in ADR 0016 | Documentation |
| W85-X9 | ADR 0018 "session shorter, renews silently" versus 8 h absolute only in #112 | W85-Q10 |
| W85-X10 | `authentication.md` lists a deactivated account under sign-in tests; no product path on main | Resolved by WW-86 plus W85-Q9 |
| W85-X11 | Jira WW-85 AC5 versus D-10 (PR #80: blocked during an active trip) | Afonso and Francisco |
| New | Jira says "Delivered so far in PR #43 and PR #67" but `login.spec.ts` deactivated test uses an inactive seed user, so AC5 is only partly evidenced on main; `session.spec.ts` "when the backend session ends" clears the cookie instead of expiring a session, so AC6 is only partly evidenced too | QA |
