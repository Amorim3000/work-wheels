> Status: **In implementation** (2026-12-16). PO decisions of 2026-12-14 and 2026-12-16 are applied: [decisions.md](../decisions.md). Go-ahead: the PO's statement recorded there, not a formal review. Independent human review and QA verification: pending.

# WW-85 oracle matrix

How to read it. One row = one behaviour to check. "Oracle source" is the independent text the expected result comes from (never the code). "Existing coverage" compares with `origin/main` 20e7711 **by test name only** (`git show`); I did not copy assertions, and a name that sounds right is "covers?" until a human has read the body. Values: **covers?** (a test with that purpose exists), **partial** (exists but misses the stated part), **gap** (nothing found), **n/a** (nothing exists to cover: feature not built).

Abbreviations. JA1..JA6 = Jira WW-85 acceptance criteria. PS = Product Specification (live document). C = public contract in `specs/WW-85-domain-registration/contracts/`. Feature files are in [features/](features/): `ac1` = ww85-ac1-registration, `ac26` = ww85-ac2-ac6-sign-in-and-session, `ac3` = ww85-ac3-access-matrix, `ac4` = ww85-ac4-tenant-isolation, `ac5` = ww85-ac5-deactivated-and-roles. Xray keys: no atomic Test exists yet; `TBD-AC1a` means "TBD-new-split-of-WW-92, AC1 invitation part" (umbrella WW-92, see README F-03). Levels: U unit, P property, IT integration/Testcontainers, API (MockMvc or HTTP), C contract, E2E Playwright, DB database-level.

## A. AC1 registration

| # | Requirement | AC | Scenario (feature) | Xray | Level | Data | Oracle source | Expected | Existing coverage |
|---|---|---|---|---|---|---|---|---|---|
| A1 | FR-M1, UC11 | JA1 | Valid invitation creates exactly the invited role (ac1) | TBD-AC1a | IT + E2E | Org-A, `ana@a.example`, EMPLOYEE | JA1, N5 | One membership, invited role and organization, invitation consumed | covers?: `ProvisioningIT.invitationBindsOnceWithTheStoredRoleAndOrganization`, e2e `invitations: a client manager invites an employee...` |
| A2 | JA1 + ADR 0014 | JA1 | Inviter matrix outline (ac1) | TBD-AC1a | API | 4 inviters x roles x orgs | existing-access-surface (F-07, approved by the PO on 2026-12-16) | Rows of the outline | covers?: `ProvisioningIT.adminProvisionsFleet...`, `fleetManagerInvitesClientManagers...`, `clientManagerInvitesEmployeesOfTheirOwnOrganizationOnly`, `SecurityApiTest.employeeAndTechnicianCannotInvite...` |
| A3 | Role not client-chosen | JA1, PS 5.2 | Extra fields refused (ac1) | TBD-AC1a | API | body with `roles` | PS 5.2, FR-M2 | 400 INVALID_REQUEST, nothing created | partial: `ProvisioningControllerTest.rejectsMalformedRequestsWithAMachineCode`; e2e `role and organization cannot be manipulated` |
| A4 | Single use | JA1 | Link works once (ac1) | TBD-AC1a | E2E | one link | ADR 0014 | Second use refused | covers?: e2e `the activation link works once...`; `ProvisioningIT.invitationBindsOnce...` |
| A5 | 72 h validity | JA1 | Boundary outline (ac1) | TBD-AC1a | IT | clock | spec text "72 h" | accepted at 71:59:59, refused at 72:00:01 | partial: `ProvisioningIT.expiredInvitationCannotBeUsed`, e2e `an expired invitation is rejected` (no boundary) |
| A6 | One pending per e-mail | JA1 | Expired replaced; pending conflict; existing identity (ac1) | TBD-AC1a | IT | clock | contract error table | 201 / 409 INVITATION_PENDING / 409 IDENTITY_EXISTS | covers?: `duplicateIdentityOrPendingInvitationIsAConflict`, `anExpiredPendingInvitationIsReplaced...` |
| A7 | E-mail trust | JA1, FR-005 | E-mail changed before first sign-in (ac1) | TBD-AC1a | IT | token e-mail differs | spec edge case + ADR 0018 (possession of the mail) | No membership; never bound to the other address | partial: `ProvisionedJwtConverterTest.anInvalidOrReusedInvitationGrantsNothing` (no e-mail change case named) |
| A8 | Claims never create access | JA1 | Token claims invitation/role without membership (ac1) | TBD-AC1a | API | token | PS 5.2 "authorities come from explicit local memberships" | 403, no membership | covers?: `ProvisionedJwtConverterTest.aTokenWithAKnownGroupButNoMembershipGetsNoAuthorities`, e2e `a token with a business group but no membership...` |
| A9 | Refusal without invitation | JA1 | Activation flow without token (ac1) | TBD-AC1a | E2E | none | JA1 | Flow does not continue | covers?: e2e `an invalid invitation token is rejected` |
| A10 | BR17 | JA1 | Org-B cannot see Org-A's pending invitation (ac1) | TBD-AC1a | API | two orgs | BR17 | 409 INVITATION_PENDING must not reveal Org-A | gap (and a likely oracle conflict, F-09) |
| A11 | FR-M1, N5 | JA1 | Unknown domain: no account, invitation or mail (ac1) | TBD-AC1b | API+IT | `bob@other.example` | JA1, N5 "registration is refused" | Nothing created, nothing mailed, no access | n/a (feature absent) |
| A12 | W85-Q6 | JA1 | Refused and accepted are indistinguishable (ac1) | TBD-AC1b | API | two addresses | pending proposal; security principle | Same status, body, headers | n/a, @pending_po |
| A13 | W85-Q1..Q3 | JA1 | Allocated domain: one link, only EMPLOYEE (ac1) | TBD-AC1b | IT + E2E | `a.example` | proposal | role EMPLOYEE, default department | n/a, @pending_po |
| A14 | Normalization | JA1 | Case, dot, sub-domain, look-alike, two `@`, quoted local, header injection, 255 chars (ac1) | TBD-AC1b | API + P | 12 + 4 + 1 rows | spec edge cases + RFC 5321/3490 (IDNA) | Only exact normalized domain of one well-formed address matches | n/a; also property P1/P2 |
| A15 | Existing or deactivated account | JA1 | Neutral answer, no second account (ac1) | TBD-AC1b | IT | active, deactivated | FR-008 proposal; WW-86 FR-011 | No mail, no new row, still deactivated | n/a |
| A16 | Pending invitation vs domain | JA1 | Incompatible invitation outline (ac1) | TBD-AC1b | IT | 3 invitations | W85-Q5 proposal | Invitation unchanged, no second row | n/a, @pending_po |
| A17 | Unverified e-mail | JA1, FR-005 | Verified-looking token is not proof (ac1) | TBD-AC1b | API | `email_verified:true`, no link | FR-005, PS 5.2 | 403, no membership | n/a (similar to A8) |
| A18 | Account takeover | JA1 | Attacker registers victim's address (ac1) | TBD-AC1b | IT | attacker, victim | possession-of-mail principle | Link only to victim; response carries no secret | n/a |
| A19 | Role over-assignment | JA1 | Extra fields in registration body (ac1) | TBD-AC1b | API | `role`, `organizationId` | FR-006 proposal | 400, nothing created | n/a |
| A20 | Domain removed | JA1 | Link of removed domain is dead (ac1) | TBD-AC1b | IT | domain removal | proposal (F-12) | Link refused, no membership | n/a, @pending_po |
| A21 | Domain-registered person changes e-mail | JA1 | Organization is fixed (ac1) | TBD-AC1b | IT | `ana@b.example` | FR-009 | Stays in Org-A | n/a (the DB trigger is on an open PR) |
| A22 | Abuse | JA1 | Switch off 404, throttle 429, 429 independent of eligibility (ac1) | TBD-AC1b | API | counters | W85-Q8 | status per outline | n/a, numbers pending |
| A23 | IdP/mail failure | JA1 | Four failures outline (ac1) | TBD-AC1b | IT w/ fault injection | fake IdP, fake mail | FR-010 | Same answer; no local row, no IdP row; later retry works | partial: `ProvisioningIT.aMailFailureWithdrawsTheAuthentikInvitation...`, `aLocalRollbackAfterTheMailWasSentStill...`, `aLostResponseToTheAuthentikCreateCallStill...` (invitation path only) |
| A24 | Deny list, uniqueness | JA1 | Public mailbox; domain in one org; conflict visible to operator only (ac1) | TBD-AC1b | API + DB | `gmail.com`, `A.Example` | W85-Q4 proposal | 422 / 409 DOMAIN_TAKEN to operator only | n/a |
| A25 | Domain API access | JA1 | Allocation access outline + same-404 (ac1) | TBD-AC1b | API | 11 rows | contract | rows of outline | n/a |
| A26 | Concurrency | JA1 | C1, C2, C3 (ac1) | TBD-AC1b | IT race | 10 requests / 2 orgs | ADR 0014 one pending per e-mail | See concurrency file | partial: `ProvisioningIT.concurrentFirstRequestsOfTheSameIdentityBothGetTheMembership` (binding only) |

## B. AC2 sign-in and AC6 session (ac26)

| # | Requirement | AC | Scenario | Xray | Level | Data | Oracle source | Expected | Existing coverage |
|---|---|---|---|---|---|---|---|---|---|
| B1 | FR-M1/M2 | JA2 | Landing page per role (5 rows) | TBD-AC2a | E2E | 5 persons | JA2; areas = existing behaviour (F-06) | Role home, role navigation, `/me` roles | covers?: e2e `login: <role> signs in and lands...`, `authorization: <role> sees only their own navigation...` |
| B2 | PS 5.2 | JA2 | Cookie attributes; no tokens in browser | TBD-AC2a | E2E + API | cookie jar, storage, bodies | JA2, PS 5.2 | One `ww_session`, HttpOnly, SameSite=Lax, Secure on HTTPS; no token anywhere | covers?: e2e `bff: the browser holds only an HttpOnly session cookie...`, `BrowserSessionTest.noCookieReadableByScriptsIsEverIssued` |
| B3 | Session fixation | JA2 | Session id changes at sign-in | TBD-AC2a | API | cookie before/after | OWASP session management (independent) | New value; old one anonymous | gap (named as existing behaviour, no test found by name) |
| B4 | OIDC callback | JA2 | Unknown state, replayed code; PKCE, fixed redirect | TBD-AC2a | API + E2E | state/code | OIDC / PKCE RFCs | No session; S256 challenge; configured redirect | covers?: `BrowserSessionTest.signInRedirectsToTheAuthorizationEndpointWithPkce...`, e2e `an invalid OIDC callback (unknown state)...`; replayed code gap |
| B5 | Failed sign-in | JA2 | Wrong password, unknown user, empty form | TBD-AC2a | E2E | 3 inputs | JA2; enumeration principle | No session; same message | covers?: e2e `a wrong password is refused...`, `an unknown user is refused without revealing...`, `empty fields are not accepted` |
| B6 | No membership | JA2/JA3 | Unprovisioned identity gets nothing | TBD-AC2a | E2E + API | no membership | PS 5.2 | `/me` 403, routes 403 | covers?: `SecurityApiTest.meDeniesAnUnboundIdentityWithoutInvitationClaims`, e2e `an unprovisioned identity cannot use the API...` |
| B7 | Account switching | JA2 | Other person after sign-out | TBD-AC2a | E2E | two persons | privacy | Only the new person's data | covers?: e2e `signing in with a different account after sign out shows that account` |
| B8 | Machine clients | JA2 | Bearer needs no cookie/CSRF; no Set-Cookie | TBD-AC2b | API | token | JA2, PS 5.2 | 201, no cookie header | covers?: `BrowserSessionTest.aBearerRequestNeedsNoCsrfTokenAndNeverCreatesASession`, e2e `bff: a bearer token works...` |
| B9 | Token validation | JA2 | 8 invalid-token rows (signature, issuer, audience, ID token, `none`, empty, malformed, expired) + expiry boundary | TBD-AC2b | API/U | crafted tokens | PS 5.2 "issuer, audience, expiry and token type are checked" | 401 UNAUTHENTICATED problem+json | partial: `JwtValidationTest` (audience, expired, issuer), `AccessTokenValidatorTest` (ID token); `none` algorithm, empty, malformed, boundary: gap |
| B10 | Parity | JA2 | Cookie and bearer of one person give same roles and data | TBD-AC2b | E2E | one person | PS 5.2 "both authentication modes" | Equal | covers?: e2e `bff: the cookie session resolves the same business roles as a bearer token...` |
| B11 | Chain selection | JA2 | Invalid bearer is not rescued by a cookie | TBD-AC2b | API | cookie + bad bearer | contract (F-10) | 401 | gap |
| B12 | Idle timeout | JA6 | 29:59 ok, 30:01 401, 5 h 401 | TBD-AC6 | IT with clock/short timeout | clock | Jira gives no number; spec/W85-Q10 "30 min" proposal | rows | partial: e2e `session: when the backend session ends the next call returns the user to sign in` clears the cookie; it does not test expiry or the timeout value |
| B13 | Sliding window | JA6 | Activity extends | TBD-AC6 | IT | 4 calls at 20 min | same | 200 each | gap |
| B14 | After expiry | JA6 | 401 on GET and on mutations (old CSRF) | TBD-AC6 | API | expired session | JA3 + JA6 | 401 UNAUTHENTICATED, not 403 CSRF | partial: `BrowserSessionTest.anUnauthenticatedMutationIsA401NotACsrfError` (anonymous, not expired) |
| B15 | UX | JA6 | Message and `/login`; silent vs password | TBD-AC6 | E2E | two IdP states | JA6 | per scenario | covers?: e2e `session: when the backend session ends...` (message and URL); silent/password gap |
| B16 | Fixation after expiry | JA6 | Old cookie never revives | TBD-AC6 | API | `S1` | OWASP | anonymous | gap |
| B17 | Absolute age | JA6 | 7:59 ok, 8:01 401 | TBD-AC6 | IT | clock | W85-Q10 pending | rows | n/a on main (only on open PR), @pending_po |
| B18 | Sign-out | JA6 | Ends app and IdP session; needs CSRF; other tab; back button | TBD-AC6 | E2E + API | tabs | JA6 | per scenario | covers?: e2e `sign out ends...`, `the back button after sign out...`, `signing out in one tab...`, `BrowserSessionTest.logoutNeedsTheCsrfTokenThenEnds...` |

## C. AC3 401 / 403 / CSRF (ac3, ac5 for authority)

| # | Requirement | AC | Scenario | Xray | Level | Data | Oracle source | Expected | Existing coverage |
|---|---|---|---|---|---|---|---|---|---|
| C1 | FR-M2, PS 5.2 | JA3 | 401 on every protected route, anonymous and garbage bearer (15 main rows + one row family per later story) | TBD-AC3a | API | route registry | JA3 | 401 UNAUTHENTICATED problem+json, no cookie, no leakage | partial: `SecurityApiTest.meRejectsMissingTokenWithJson401`, `BrowserSessionTest.noCookieAndNoTokenIsRefusedWith401Json`, e2e `requests without a token or with an invalid token are unauthenticated` (a few routes, not the whole table) |
| C2 | PS 5.2 | JA3 | Public routes (5) | TBD-AC3a | API | five paths | route table | 200, no business data | covers?: `SecurityApiTest.publicStatusDoesNotRequireAToken` (one route) |
| C3 | Default deny | JA3 | Path-variant outline (10) and role-widening (4) | TBD-AC3a | API | variants | OWASP path normalization | Never 200 | gap |
| C4 | Default deny | JA3 | Unlisted route/method outline (9) | TBD-AC3a | API | methods | JA3; F-04 on anonymous status | 401 anonymous, 403 signed in | partial: `SecurityApiTest.unlistedEndpointsAreDeniedByDefault` (signed-in only) |
| C5 | FR-M2 | JA3 | Role x route x mode matrix (16 main rows x 5 roles x 2 modes) | TBD-AC3b | API | route table | route table of C + stories' AC | allowed: the exact answer of the route's contract, never a redirect (tightened 2026-12-16, review finding F1); other: 403 ACCESS_DENIED | partial: e2e `the API enforces the same matrix...` (6 routes, bearer only), `SecurityApiTest.employeeCannotReadFleetManagerDemonstration`, `operationalMetricsAreRestrictedToTheFleetManager`, `VehicleApiIT.onlyAFleetManagerMayRegisterOrEdit`, `employeeAndTechnicianCannotReadTheInventory`, `headRequestsFollowTheSameRoleRuleAsGet`; cookie mode, `POST /invitations` and `/organizations` full rows: gap |
| C6 | ADR 0014 | JA3 | ADMIN technical only | TBD-AC3b | API | admin | PS 5.2 | 403 on business routes | covers?: `SecurityApiTest.adminDoesNotInheritBusinessPermissions`, e2e `the administrator is technical only...` |
| C7 | PS 5.2 | JA3 | Roles chosen by the client change nothing (6 rows) | TBD-AC3b | API + E2E | headers, cookies | PS 5.2 | 403 | partial: e2e `changing roles or organization from the browser changes nothing` |
| C8 | Info leak | JA3 | 403 carries no role/org names | TBD-AC3b | API | one call | security principle | body check | gap |
| C9 | Check order | JA3/JA4 | 6-row order outline | TBD-AC3b | API | six calls | JA3 + JA4 + XD-14 | 401 before 403 before 404; CSRF-vs-role code open (F-02) | gap |
| C10 | CSRF | JA3 | Missing/empty/random/other session/query/body/wrong header on 4 routes + logout (11 rows) | TBD-AC3c | API | 11 rows | JA3, PS 5.2 | 403 CSRF_TOKEN_REQUIRED, nothing changed | partial: `BrowserSessionTest.aSessionAuthenticatedMutationWithoutAValidCsrfTokenIsRefused`, `aTokenOfAnotherSessionIsRefused`, e2e `bff: a cookie-authenticated mutation needs the CSRF token...` (one route) |
| C11 | CSRF | JA3 | Token works; safe methods exempt; renewed at sign-in/out; helper anonymous and no-cache; bearer not served | TBD-AC3c | API | tokens | PS 5.2 | per scenario | partial: `BrowserSessionTest.theCsrfEndpointIsNotServedToBearerClients`, the "with the token" half of the e2e test; renewal and no-cache: gap |
| C12 | JA3 | JA3 | Anonymous mutation is 401 | TBD-AC3c | API | one call | JA3 | 401 | covers?: `BrowserSessionTest.anUnauthenticatedMutationIsA401NotACsrfError`, e2e `bff: a mutation without any credential...` |
| C13 | ADR 0016 | JA3 | Problem Details shape, six codes | TBD-AC3a | API | six causes | ADR 0016 (RFC 9457) | members `status`, `title`, `code` | partial: spread over several tests; no single shape check |
| C14 | FR-018 | JA3 | Route completeness check | TBD-AC3b | IT | route list | spec FR-018 | no mapping without a row | gap (spec calls it Engineering recommendation) |
| C15 | Registration exemption | JA3 | Public registration needs no CSRF | TBD-AC3c | API | one post | proposal (needs review) | 202/404, never 401/403 | n/a, @pending_po |

## D. AC4 tenant isolation (ac4)

| # | Requirement | AC | Scenario | Xray | Level | Data | Oracle source | Expected | Existing coverage |
|---|---|---|---|---|---|---|---|---|---|
| D1 | BR17, XD-14 | JA4 | B asks for A's vehicle = unknown id (GET/HEAD/PUT, cookie/bearer) | TBD-AC4 | API | two orgs | JA4 + metamorphic | Same status, code, body | partial: `VehicleApiIT.clientManagersSeeOnlyVehiclesAllocatedToTheirOwnOrganization`, `editingAnUnknownVehicleIsNotFound`; no test name says that the two bodies are compared (the spec claims it is in `VehicleApiIT`; a human must read the body) |
| D2 | JA4 | JA4 | Invalid body does not reveal existence | TBD-AC4 | API | PUT | metamorphic | same 404 | gap |
| D3 | BR17 | JA4 | Lists scoped, filters/paging/sorting | TBD-AC4 | API | 4 callers | BR17 | exact visible set | covers?: `VehicleApiIT.clientManagersSee...`, `fleet/TenantIsolationIT`; filter/paging abuse gap |
| D4 | BR17 | JA4 | Organization list per tenant | TBD-AC4 | API | 3 callers | BR17 | exact list | covers?: `ProvisioningControllerTest.aClientManagerOnlyListsTheirOwnOrganization...`, e2e `two organizations are isolated` |
| D5 | JA4 | JA4 | Invitation to another org = unknown org | TBD-AC4 | API | two ids | JA4 + metamorphic | Equal answers | gap; current behaviour differs (F-08) |
| D6 | XD-14 | JA4 | Status of that shared answer | TBD-AC4 | API | - | W85-Q11 | 403 or 404 | n/a, @pending_po |
| D7 | BR17 | JA4 | Employee error bodies equal | TBD-AC4 | API | two ids | PS 5.2 | same 403 | gap |
| D8 | BR17 | JA4 | Cross-organization department in one call | TBD-AC4 | API | mixed ids | BR17 | refused as a whole | gap |
| D9 | BR17 | JA4 | Org-less client manager; two-org person | TBD-AC4 | API | fixtures | PS 5.2, PO answer (one org per account) | no scope, never operator/all | covers?: `VehicleApiIT.clientManagerWithoutOrganizationIsForbiddenNotUnscoped`, `TenantContextFilterTest.anAccountInTwoClientOrganizationsGetsNoScope...` |
| D10 | BR17 | JA4 | Multi-role operator/client scope | TBD-AC4 | API | fixtures | PS 5.2 | scope per route | covers?: `VehicleScopeMultiRoleTest.*` |
| D11 | BR17 | JA4 | RLS on 8 tables, not bypassing role; pooled connection | TBD-AC4 | DB | fixtures | BR17 | rows only of scope | partial: `fleet/TenantIsolationIT.*` (vehicle); identity tables only on open PR; `organization_domain` n/a |
| D12 | XD-16 | JA4 | System-scope lookup leaks nothing | TBD-AC4 | IT | registration | XD-16 | no org name in outputs | n/a, @pending_po |
| D13 | BR17 | JA4 | Invitation id is no access path | TBD-AC4 | API | two ids | BR17 | same answers | gap |

## E. AC5 deactivated accounts and authority (ac5)

| # | Requirement | AC | Scenario | Xray | Level | Data | Oracle source | Expected | Existing coverage |
|---|---|---|---|---|---|---|---|---|---|
| E1 | D-10, JA5 | JA5 | Old session/token has no authority after deactivation (4 rows) | TBD-AC5 | IT | deactivation | JA5 | not 2xx, 401 or 403 | n/a on main (no account status); @needs_WW-86 |
| E2 | JA5 | JA5 | New sign-in leaves no usable session | TBD-AC5 | E2E | deactivated, IdP enabled | JA5 (floor) | no authority | n/a (feature absent) |
| E3 | W85-Q9 | JA5 | Attempt ended at callback | TBD-AC5 | API | same | proposal | no cookie, `/login` | n/a, @pending_po |
| E4 | JA5 | JA5 | IdP-disabled user refused | TBD-AC5 | E2E | seed `ex.employee` | JA5 | error, no session | covers?: e2e `login: a deactivated account cannot sign in` (it exercises the IdP-disabled path only) |
| E5 | FR-008 | JA5 | Nothing re-provisions (5 rows) | TBD-AC5 | IT | attempts | WW-86 FR-011 | still deactivated | n/a; partly `ProvisionedJwtConverterTest.anInvalidOrReusedInvitationGrantsNothing` for stale invitations |
| E6 | JA5 | JA5 | Race with deactivation | TBD-AC5 | IT race | stream | linearizability | no success after commit | n/a, @needs_WW-86 |
| E7 | WW-86 | JA5 | Reactivated person signs in again | TBD-AC5 | IT | reactivation | WW-86 | role back | n/a, @needs_WW-86 |
| E8 | Enumeration | JA5 | Same public answers for deactivated and unknown | TBD-AC5 | E2E | wrong password and recovery, repeated past the limits | security principle; PO, 2026-12-16 | equal status, headers, cookies, body and page | gap on main; now `deactivated-answers.spec.ts` |
| E9 | XD-15a | JA5 | Last client manager | TBD-AC5 | API | one manager | XD-15a pending | 409 | n/a, @pending_po (WW-86) |
| E10 | FR-M2 | JA3 | Revoked membership loses roles | TBD-AC3b | IT | revoke | PS 5.2 | 403 | covers?: `BrowserSessionTest.aSessionWhoseMembershipWasRevokedLosesItsRolesOnTheNextRequest` (cookie); bearer half gap |
| E11 | FR-M2 | JA3 | Added role honoured next request, only that role | TBD-AC3b | IT | add role | PS 5.2 | 200/403 | partial: `BrowserSessionTest.aSessionResolvesRolesThroughTheMembershipGate` |
| E12 | XD-15d | JA3 | Claim x membership matrix (4 rows) | TBD-AC3b | U | combos | PS 5.2 + XD-15d | rows | covers?: `ProvisionedJwtConverterTest.aMembershipDoesNotGrantARoleTheTokenDoesNotClaim`, `aTokenClaimingARoleWithoutThatMembership...`, `onlyTheRoleOfTheLocalMembershipIsGranted`; last row @pending_po |
| E13 | ADR 0014 | JA3 | ADMIN only from the group, implies nothing | TBD-AC3b | U + API | group | PS 5.2 | 403 | covers?: `ProvisionedJwtConverterTest.adminComesOnlyFromTheAuthentikGroup...`, `adminIsNeverImpliedByAnotherRole`, `AuthentikAuthoritiesConverterTest.roleClaimCanNeverGrantAdminOrUnknownRoles` |
| E14 | XD-15d | JA3 | ADMIN auto-provision first time only | TBD-AC3b | IT | revoke + sign in | XD-15d pending | not re-granted | gap, @pending_po (current behaviour is the opposite) |
| E15 | ADR 0016 | JA3 | Several explicit roles, each route asks for one | TBD-AC3b | API | 6 rows | PO answer (several roles allowed) | rows | covers?: `ProvisioningIT.anIdentityHoldsSeveralExplicitlyAssignedRoles...`, `ProvisionedJwtConverterTest.anIdentityWithTwoMembershipsGetsBothRoles...` |
| E16 | ADR 0014 | JA3 | An invitation cannot add a second role | TBD-AC3b | API | existing account | WW-86 owns role change | 409 | partial: `duplicateIdentityOrPendingInvitationIsAConflict` |
| E17 | ADR 0014 | JA3 | Concurrent first sign-ins bind once | TBD-AC3b | IT race | 8 requests | invariant | 1 membership | covers?: `ProvisioningIT.concurrentFirstRequestsOfTheSameIdentityBothGetTheMembership` (2 requests) |

## F. Not-testable or deferred (see README)

SLO rows: none of the eight SLOs is about identity; no SLO row is claimed. A ZAP baseline scan (Jira, optional) is out of this design. The limitation "an employee who leaves the client keeps access until deactivated" (spec edge case) has no test: it is a documented limitation.
