> Status: **In implementation** (2026-12-16). PO decisions of 2026-12-14 and 2026-12-16 are applied: [decisions.md](decisions.md). Go-ahead: the PO's statement recorded there, not a formal review. Independent human review and QA verification: pending.

# Test strategy: WW-85

## Principle

Most behaviour already had tests. The work was to prove each acceptance criterion with named, tagged tests and to fill the real gaps. Oracles come from `test-design/`, written by the test designer from the spec and never from the implementation. Where the running system differs from an oracle, the difference is recorded in [decisions.md](decisions.md#regression-references-w85-q18), not hidden by changing the oracle.

Registration by domain is out of the MVP (PO, 2026-12-14): every row marked "out of scope" below was not built.

## Levels and tools

| Level | Tool | Used for |
| --- | --- | --- |
| Unit and web slice | JUnit 5, MockMvc, Vitest | Sign-in page message, invitation body and the roles it offers, chain selection, CSRF |
| Integration | Spring on a real port, Testcontainers PostgreSQL with the non-BYPASSRLS `workwheels_app` role, a stub identity provider (code flow with PKCE, signed tokens) | Refusal at the callback, session limits, role matrix, existence hiding |
| API acceptance | Cucumber, `@REQ_WW-85`, `@TEST_pending`, `@AC1` to `@AC6` | The six criteria through HTTP (nine parts of WW-92) |
| End to end | Playwright with the real Authentik | Landing per role, refused sign-in, equal answers for deactivated and unknown accounts, expiry in real time |
| Negative controls | One deliberate fault at a time in a copy of the backend | Proof that the tests see the fault (results in [handoff.md](handoff.md)) |
| Concurrency | JUnit with threads | First requests of one person; deactivation against binding (`AccountConcurrencyIT`) |
| Not used | PIT, jqwik, PICT, ZAP, k6, axe | The first three targeted the domain rules, which are out of scope. ZAP is optional and needs authorization. No SLO applies. No new screen was added, only one message |

How expiry is proved: `SignInAndSessionIT` ages Tomcat's own session and checks both sides of the configured limits (29:55 and 30:01 idle; 7:59 and 8:01 hours of age); `session-expiry.spec.ts` waits in real time with limits shortened through `WW_SESSION_TIMEOUT` and `WW_SESSION_MAX_AGE`. Neither removes a cookie.

## Rules for the executable suite

- Tags `@TEST_TBD-new-split-of-WW-92-<part>` are test-design placeholders. The executable feature uses the project's `@TEST_pending` until QA creates the keys.
- `@wip` only for scenarios of stories not yet built (reported skipped, never passed); RED is a separate commit and the PR head must be green; no mandatory scenario stays `@wip` or `@Disabled` at acceptance (QA Manual §5.1).

## Matrix

"Existing" lists the tests found before the implementation. The last column says what closed the gap.

### A. Credential and role (AC3), `main` routes

| # | Case | Expected | Existing tests | Gap / action |
| --- | --- | --- | --- | --- |
| A1 | No credential on each protected route, GET and mutation | 401 `UNAUTHENTICATED` | `SecurityApiTest.meRejectsMissingTokenWithJson401`; `BrowserSessionTest.noCookieAndNoTokenIsRefusedWith401Json`, `anUnauthenticatedMutationIsA401NotACsrfError`; `authorization.spec.ts` "requests without a token or with an invalid token are unauthenticated"; stack `AccountAdminApiIT.everyAdminRoute...WithoutCredentials` | Closed: `AccessMatrixIT`, every protected route, both chains |
| A2 | Invalid, expired, wrong-issuer, wrong-audience token, ID token as bearer | 401 | `JwtValidationTest`, `AccessTokenValidatorTest.rejectsAnIdTokenWhichHasNoScopeClaim` | None |
| A3 | Wrong role, bearer | 403 `ACCESS_DENIED` | `SecurityApiTest.employeeCannotReadFleetManagerDemonstration`, `employeeAndTechnicianCannotInviteOrCreateOrganizations`, `operationalMetricsAreRestrictedToTheFleetManager`, `unlistedEndpointsAreDeniedByDefault`; `VehicleApiIT.onlyAFleetManagerMayRegisterOrEdit`, `employeeAndTechnicianCannotReadTheInventory`, `headRequestsFollowTheSameRoleRuleAsGet` | Closed: `AccessMatrixIT`, role x route x method incl. HEAD. An allowed role must get the one exact answer of its route; a redirect fails |
| A4 | Wrong role, cookie session | 403 | `authorization.spec.ts` "the API enforces the same matrix, independent of the UI" | Closed: `AccessMatrixIT`, same table with a session |
| A5 | ADMIN on business routes, business role on admin routes | 403 | `SecurityApiTest.adminDoesNotInheritBusinessPermissions`; `authorization.spec.ts` "the administrator is technical only"; stack admin feature | None |
| A6 | Valid sign-in, group claim, no membership | 403, no authority | `ProvisionedJwtConverterTest.aTokenWithAKnownGroupButNoMembershipGetsNoAuthorities`; `invitations.spec.ts` "a token with a business group but no membership is refused..." | None |
| A7 | Token claims ADMIN or unknown `ww_role` | Ignored | `AuthentikAuthoritiesConverterTest` (4); `invitations.spec.ts` "role and organization cannot be manipulated" | None |
| A8 | Unlisted or newly added route | Denied until listed (authenticated 403, anonymous 401) | `SecurityApiTest.unlistedEndpointsAreDeniedByDefault` (one path) | Closed: `RouteCoverageIT` |

### B. CSRF and mode separation (AC2, AC3)

| # | Case | Expected | Existing tests | Gap |
| --- | --- | --- | --- | --- |
| B1 | Cookie mutation without CSRF token | 403 `CSRF_TOKEN_REQUIRED`, state unchanged | `BrowserSessionTest.aSessionAuthenticatedMutationWithoutAValidCsrfTokenIsRefused`; `bff.spec.ts` "a cookie-authenticated mutation needs the CSRF token..." | Closed: `AccessMatrixIT`, every mutating route |
| B2 | Same call with a token of another session | refused | `BrowserSessionTest.aTokenOfAnotherSessionIsRefused` | None |
| B3 | Anonymous mutation | 401 not CSRF | `anUnauthenticatedMutationIsA401NotACsrfError`; `bff.spec.ts` "a mutation without any credential is unauthenticated" | None |
| B4 | Bearer mutation without CSRF | success, no session | `aBearerRequestNeedsNoCsrfTokenAndNeverCreatesASession`; `bff.spec.ts` "a bearer token works for machine clients..." | None |
| B5 | CSRF helper to bearer clients | not served | `theCsrfEndpointIsNotServedToBearerClients` | None |
| B6 | Cookies readable by scripts, tokens in browser storage | none | `noCookieReadableByScriptsIsEverIssued`; `bff.spec.ts` "the browser holds only an HttpOnly session cookie..."; `authorization.spec.ts` "Authentik flows are CSRF-safe..." | None |
| B7 | Cookie and bearer resolve the same roles | equal | `bff.spec.ts` "the cookie session resolves the same business roles as a bearer token" | None |
| B8 | Request with both cookie and bearer | bearer chain wins, no CSRF needed, cookie ignored | not found | Closed: `SignInAndSessionIT` |
| B9 | `POST /api/v1/registrations` with and without cookie/CSRF (Proposed) | 202 identical | none (route new) | Out of scope |

### C. Tenant isolation (AC4)

| # | Case | Expected | Existing tests | Gap |
| --- | --- | --- | --- | --- |
| C1 | Foreign vehicle id, GET/HEAD/PUT | 404, body equal to a missing id | `VehicleApiIT.clientManagersSeeOnlyVehiclesAllocatedToTheirOwnOrganization`; Cucumber `vehicle-registration.feature` "A client manager of another organization cannot read the inventory" | Closed: `ExistenceHidingIT` (PUT is 403 for both ids, see decisions.md) |
| C2 | Unfiltered query, `findById`, native SQL, no context, cross-write, pooled connection | no foreign rows | `TenantIsolationIT` (7); `TenantContextFilterTest` (4); `VehicleScopeMultiRoleTest` (3) | None for vehicles |
| C3 | Identity tables (`organization`, `department`, `membership`, `invitation`) | invisible across organizations | stack `OrganizationTenantIsolationIT`; none on main (no RLS) | In the base: `OrganizationTenantIsolationIT` |
| C4 | Invitation to another organization and to an unknown one | same answer for both for a Client Manager (403 today; XD-14 says 404); 409 `INVITATION_PENDING` / `IDENTITY_EXISTS` of another organization (W85-Q16) | `ProvisioningIT.clientManagerInvitesEmployeesOfTheirOwnOrganizationOnly`, `membershipsAreIsolatedPerOrganization`; `TenantScopeTest` (3); `authorization.spec.ts` "two organizations are isolated from each other" | Closed: `ExistenceHidingIT`, 403 and equal answers (W85-Q11); the 409 is the accepted limitation of W85-Q16 |
| C5 | Existence not revealed: body and headers equal for existing-foreign vs missing id on every id-bearing route | equal | vehicles only | Closed: `ExistenceHidingIT`, every route with an id |
| C6 | Domain list of another organization (Proposed) | 404 | none | Out of scope |
| C7 | Unique-domain conflict never leaks to a client scope | no 409 text naming the other organization | none | Out of scope |
| C8 | Operator roles cross organizations only where allowed | allowed | `TenantIsolationIT` operator scope | None |

### D. Registration (AC1)

| # | Case | Expected | Existing | Gap |
| --- | --- | --- | --- | --- |
| D1 | Valid invitation registers | role and organization of the row | `invitations.spec.ts` (activation tests); `ProvisioningIT`; `ProvisionedJwtConverterTest.aFirstLoginBindsTheInvitationHereAndGrantsItsStoredRole` | None |
| D2 | Invalid, expired, reused, e-mail mismatch invitation | no membership | `invitations.spec.ts` "an invalid invitation token is rejected", "an expired invitation is rejected", "the activation link works once..."; `ProvisionedJwtConverterTest.anInvalidOrReusedInvitationGrantsNothing` | None |
| D2b | Field outside the contract; role outside the inviter's matrix | 400 / 403, nothing created | `ProvisioningControllerTest`, `SecurityApiTest` | Closed: the same class and the feature (`@AC1a`), no row, identity or mail |
| D2c | Roles offered by the invitation form | union of the person's roles | none | Closed: `Areas.test.ts`, `invitations.spec.ts` |
| D3 | Domain, eligible | one invitation, one mail, EMPLOYEE after activation | none | Out of scope |
| D4 | Domain, unknown / malformed / look-alike / sub-domain / denied | nothing created; response identical to D3 | none | Out of scope |
| D5 | Existing account, deactivated account, pending invitation | nothing created; identical response | partial (`IDENTITY_EXISTS` for inviters) | Out of scope |
| D6 | Two concurrent requests, one e-mail | one invitation | partial (index) | Out of scope |
| D7 | Domain removed before binding | binding fails, no membership | none | Out of scope |
| D8 | Authentik or mail down | 202, local row withdrawn, no live link | `ProvisioningIT` mail failure / IdP failure for invitations | Out of scope |
| D9 | Token e-mail differs from stored e-mail at first sign-in | no membership | `ProvisionedJwtConverterTest`, binding SQL | Out of scope |
| D10 | Throttle, caps and no revoke-and-replace | 429 on source throttle or full queue; throttle key shared by `ana+1@` and `ana+2@`; a repeat inside 72 h creates nothing and keeps the live link | none | Out of scope |
| D11 | Timing independent of eligibility | latency of eligible, unknown, existing within a tolerance with the identity-provider stub delayed 2 s | none | Out of scope |
| D12 | Invalid bearer header, switch off | 401 / 401 anonymous, 403 authenticated | none | Out of scope |

### E. Deactivated sign-in (AC5) and session (AC6)

| # | Case | Expected | Existing | Gap |
| --- | --- | --- | --- | --- |
| E1 | Disabled Authentik user | password refused | `login.spec.ts` "a deactivated account cannot sign in" (seed user disabled in the identity provider: it does **not** prove AC5, which is about the application's own deactivated state) | Closed for the application state by E2 |
| E2 | Deactivated, sync PENDING, correct password | per W85-Q9: no session, `/login?error` | stack `AccountAdminApiIT.deactivationTakesAllAuthorityFromTheNextRequest...`, `aBrowserSessionOpenedBeforeTheDeactivationGetsNothing...`, `anAuthentikFailureLeavesTheAccountDeactivatedPending...` (authority only) | Closed: `SignInAndSessionIT`, `deactivated-sign-in.spec.ts` |
| E3 | Stale invitation or ADMIN claim of a deactivated subject | never re-provisioned | stack `AccountAdminApiIT.staleInvitationAndAdminClaimsNeverProvisionADeactivatedAccount` | Also at the callback: `SignInAndSessionIT` |
| E4 | Session ended | next call 401, SPA to sign-in | `session.spec.ts` "when the backend session ends the next call returns the user to sign in" (removes the cookie, so it does **not** prove that a session expires, AC6) | Closed: `SignInAndSessionIT`, `session-expiry.spec.ts` |
| E5 | Absolute age | anonymous after limit | stack `AccountAdminApiIT.aBrowserSessionOlderThanItsMaximumAgeMustSignInAgain` | Closed: `SignInAndSessionIT`, `session-expiry.spec.ts` |
| E5b | Wrong password and recovery: deactivated versus unknown | same public answer | `login.spec.ts`, `recovery.spec.ts` (unknown only) | Closed: `deactivated-answers.spec.ts`. Response times are not compared |
| E5c | Recovery by a deactivated person | stays disabled | none | Closed: `deactivated-answers.spec.ts` |
| E6 | Sign-out, back button, other tab | session ended | `session.spec.ts` (4) | None |

## Concurrency, isolation, restart risks

Binding is idempotent for one person (`ProvisioningIT`, `AccountConcurrencyIT`, and eight parallel first requests in `SignInAndSessionIT`). A deactivation that commits during a sign-in either refuses the sign-in or leaves a session without authority; both ends are tested. The session store is in memory, so a backend restart signs browsers out (known limitation in `authentication.md`).

## Left to people

Splitting WW-92 and creating the keys (QA), the Xray import of an execution, acceptance by the PO and QA.
