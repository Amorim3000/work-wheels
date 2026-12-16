> Status: **In implementation** (2026-12-16). PO decisions of 2026-12-14 are applied: [decisions.md](decisions.md). Go-ahead: the PO's statement recorded there, not a formal review. Independent human review and QA verification: pending.

# Test strategy: WW-85

## Principle

Most behaviour already has tests. The work is (1) to prove each acceptance criterion with named, tagged tests, (2) to fill the real gaps, (3) to write the domain-registration RED tests before any production code. Oracles are written independently by the test designer in `test-design/` (designed only, not approved) from the spec, never from the implementation.

## Levels and tools

| Level | Tool | Used for |
| --- | --- | --- |
| Unit | JUnit 5 | `EmailAddress` normalization, `RegistrationPolicy` decision table |
| Property | jqwik | SC-002: any generated e-mail/domain never yields a role other than EMPLOYEE, never a match for look-alikes; normalization idempotent |
| Integration | Spring + Testcontainers PostgreSQL, non-BYPASSRLS `workwheels_app` | RLS on `organization_domain`, global domain key under concurrent inserts, binding of a DOMAIN invitation, Flyway upgrade |
| API acceptance | Cucumber, tags `@REQ_WW-85`, `@TEST_<key>` | The six ACs through HTTP (ten Xray tags, W85-Q15) |
| End to end | Playwright + axe | Landing per role, sign-in refusal page, registration page (new) |
| Security | optional ZAP baseline (Jira says optional) against the registration route in isolation | Not claimed as planned until authorized |
| Mutation | PIT on `EmailAddress`, `RegistrationPolicy` | Planned, per WW-104 method; goal at least 80% for critical Java modules (team objective, QA Manual §3.3, not a Sonar threshold), every survivor classified, thresholds never changed to pass |
| Concurrency | JUnit + threads/latches | Two requests for one e-mail; domain removal versus binding; domain removal versus the registration worker; deactivation versus binding (exists as `AccountConcurrencyIT` on the stack) |
| Load | k6 | Not applicable (no SLO on registration); throttle behaviour checked functionally |

Oracle ownership: expected statuses and codes come from this spec and `contracts/`, written by QA/test designer; a developer may not weaken them. Isolation tests use two organizations and the non-BYPASSRLS role (XD-16).

## Rules for the executable suite

- Tags `@TEST_TBD-new-split-of-WW-92-<part>` are test-design placeholders; `xray-preflight.py` needs the real key on every scenario, so QA renames them before the files move under `app/`.
- `@wip` only for scenarios of stories not yet built (reported skipped, never passed); RED is a separate commit and the PR head must be green; no mandatory scenario stays `@wip` or `@Disabled` at acceptance (QA Manual §5.1).
- PICT: pairwise plus order 3 for the 3-way set named in `test-design/registration-eligibility.pict`; feasible tuple coverage (covered/total) measured, model, cases, seed and results kept.

## Matrix (planned)

Rows are the callers; columns are the checks of AC3 and AC4. "Existing" lists tests found by reading (not run). "Gap" is a missing test; owner in the last column.

### A. Credential and role (AC3), `main` routes

| # | Case | Expected | Existing tests | Gap / action |
| --- | --- | --- | --- | --- |
| A1 | No credential on each protected route, GET and mutation | 401 `UNAUTHENTICATED` | `SecurityApiTest.meRejectsMissingTokenWithJson401`; `BrowserSessionTest.noCookieAndNoTokenIsRefusedWith401Json`, `anUnauthenticatedMutationIsA401NotACsrfError`; `authorization.spec.ts` "requests without a token or with an invalid token are unauthenticated"; stack `AccountAdminApiIT.everyAdminRoute...WithoutCredentials` | One parameterized test over the whole route table instead of one route per test (gap) |
| A2 | Invalid, expired, wrong-issuer, wrong-audience token, ID token as bearer | 401 | `JwtValidationTest`, `AccessTokenValidatorTest.rejectsAnIdTokenWhichHasNoScopeClaim` | None |
| A3 | Wrong role, bearer | 403 `ACCESS_DENIED` | `SecurityApiTest.employeeCannotReadFleetManagerDemonstration`, `employeeAndTechnicianCannotInviteOrCreateOrganizations`, `operationalMetricsAreRestrictedToTheFleetManager`, `unlistedEndpointsAreDeniedByDefault`; `VehicleApiIT.onlyAFleetManagerMayRegisterOrEdit`, `employeeAndTechnicianCannotReadTheInventory`, `headRequestsFollowTheSameRoleRuleAsGet` | Full role x route matrix per method incl. HEAD (gap) |
| A4 | Wrong role, cookie session | 403 | `authorization.spec.ts` "the API enforces the same matrix, independent of the UI" | Same matrix on the session chain at API level (gap: Playwright only) |
| A5 | ADMIN on business routes, business role on admin routes | 403 | `SecurityApiTest.adminDoesNotInheritBusinessPermissions`; `authorization.spec.ts` "the administrator is technical only"; stack admin feature | None |
| A6 | Valid sign-in, group claim, no membership | 403, no authority | `ProvisionedJwtConverterTest.aTokenWithAKnownGroupButNoMembershipGetsNoAuthorities`; `invitations.spec.ts` "a token with a business group but no membership is refused..." | None |
| A7 | Token claims ADMIN or unknown `ww_role` | Ignored | `AuthentikAuthoritiesConverterTest` (4); `invitations.spec.ts` "role and organization cannot be manipulated" | None |
| A8 | Unlisted or newly added route | Denied until listed (authenticated 403, anonymous 401) | `SecurityApiTest.unlistedEndpointsAreDeniedByDefault` (one path) | Route-coverage test: every handler mapping has a rule (gap, Engineering recommendation) |

### B. CSRF and mode separation (AC2, AC3)

| # | Case | Expected | Existing tests | Gap |
| --- | --- | --- | --- | --- |
| B1 | Cookie mutation without CSRF token | 403 `CSRF_TOKEN_REQUIRED`, state unchanged | `BrowserSessionTest.aSessionAuthenticatedMutationWithoutAValidCsrfTokenIsRefused`; `bff.spec.ts` "a cookie-authenticated mutation needs the CSRF token..." | Check on every mutating route, not one (gap) |
| B2 | Same call with a token of another session | refused | `BrowserSessionTest.aTokenOfAnotherSessionIsRefused` | None |
| B3 | Anonymous mutation | 401 not CSRF | `anUnauthenticatedMutationIsA401NotACsrfError`; `bff.spec.ts` "a mutation without any credential is unauthenticated" | None |
| B4 | Bearer mutation without CSRF | success, no session | `aBearerRequestNeedsNoCsrfTokenAndNeverCreatesASession`; `bff.spec.ts` "a bearer token works for machine clients..." | None |
| B5 | CSRF helper to bearer clients | not served | `theCsrfEndpointIsNotServedToBearerClients` | None |
| B6 | Cookies readable by scripts, tokens in browser storage | none | `noCookieReadableByScriptsIsEverIssued`; `bff.spec.ts` "the browser holds only an HttpOnly session cookie..."; `authorization.spec.ts` "Authentik flows are CSRF-safe..." | None |
| B7 | Cookie and bearer resolve the same roles | equal | `bff.spec.ts` "the cookie session resolves the same business roles as a bearer token" | None |
| B8 | Request with both cookie and bearer | bearer chain wins, no CSRF needed, cookie ignored | not found | Gap (low) |
| B9 | `POST /api/v1/registrations` with and without cookie/CSRF (Proposed) | 202 identical | none (route new) | New, with the security review |

### C. Tenant isolation (AC4)

| # | Case | Expected | Existing tests | Gap |
| --- | --- | --- | --- | --- |
| C1 | Foreign vehicle id, GET/HEAD/PUT | 404, body equal to a missing id | `VehicleApiIT.clientManagersSeeOnlyVehiclesAllocatedToTheirOwnOrganization`; Cucumber `vehicle-registration.feature` "A client manager of another organization cannot read the inventory" | PUT/HEAD on a foreign id (check) |
| C2 | Unfiltered query, `findById`, native SQL, no context, cross-write, pooled connection | no foreign rows | `TenantIsolationIT` (7); `TenantContextFilterTest` (4); `VehicleScopeMultiRoleTest` (3) | None for vehicles |
| C3 | Identity tables (`organization`, `department`, `membership`, `invitation`) | invisible across organizations | stack `OrganizationTenantIsolationIT`; none on main (no RLS) | Depends on V16 merge |
| C4 | Invitation to another organization and to an unknown one | same answer for both for a Client Manager (403 today; XD-14 says 404); 409 `INVITATION_PENDING` / `IDENTITY_EXISTS` of another organization (W85-Q16) | `ProvisioningIT.clientManagerInvitesEmployeesOfTheirOwnOrganizationOnly`, `membershipsAreIsolatedPerOrganization`; `TenantScopeTest` (3); `authorization.spec.ts` "two organizations are isolated from each other" | Assert the decided status once W85-Q11 is answered |
| C5 | Existence not revealed: body and headers equal for existing-foreign vs missing id on every id-bearing route | equal | vehicles only | Add per route as routes appear (WW-22 `MEMBER_NOT_FOUND`, hubs, organizations) |
| C6 | Domain list of another organization (Proposed) | 404 | none | New |
| C7 | Unique-domain conflict never leaks to a client scope | no 409 text naming the other organization | none | New |
| C8 | Operator roles cross organizations only where allowed | allowed | `TenantIsolationIT` operator scope | None |

### D. Registration (AC1, Proposed rows)

| # | Case | Expected | Existing | Gap |
| --- | --- | --- | --- | --- |
| D1 | Valid invitation registers | role and organization of the row | `invitations.spec.ts` (activation tests); `ProvisioningIT`; `ProvisionedJwtConverterTest.aFirstLoginBindsTheInvitationHereAndGrantsItsStoredRole` | None |
| D2 | Invalid, expired, reused, e-mail mismatch invitation | no membership | `invitations.spec.ts` "an invalid invitation token is rejected", "an expired invitation is rejected", "the activation link works once..."; `ProvisionedJwtConverterTest.anInvalidOrReusedInvitationGrantsNothing` | None |
| D3 | Domain, eligible | one invitation, one mail, EMPLOYEE after activation | none | RED first |
| D4 | Domain, unknown / malformed / look-alike / sub-domain / denied | nothing created; response identical to D3 | none | RED first (SC-001) |
| D5 | Existing account, deactivated account, pending invitation | nothing created; identical response | partial (`IDENTITY_EXISTS` for inviters) | RED first |
| D6 | Two concurrent requests, one e-mail | one invitation | partial (index) | RED first |
| D7 | Domain removed before binding | binding fails, no membership | none | RED first |
| D8 | Authentik or mail down | 202, local row withdrawn, no live link | `ProvisioningIT` mail failure / IdP failure for invitations | RED first for the domain path |
| D9 | Token e-mail differs from stored e-mail at first sign-in | no membership | `ProvisionedJwtConverterTest`, binding SQL | add for DOMAIN source |
| D10 | Throttle, caps and no revoke-and-replace | 429 on source throttle or full queue; throttle key shared by `ana+1@` and `ana+2@`; a repeat inside 72 h creates nothing and keeps the live link | none | RED first |
| D11 | Timing independent of eligibility | latency of eligible, unknown, existing within a tolerance with the identity-provider stub delayed 2 s | none | RED first (SC-001, statistical test) |
| D12 | Invalid bearer header, switch off | 401 / 401 anonymous, 403 authenticated | none | RED first |

### E. Deactivated sign-in (AC5) and session (AC6)

| # | Case | Expected | Existing | Gap |
| --- | --- | --- | --- | --- |
| E1 | Disabled Authentik user | password refused | `login.spec.ts` "a deactivated account cannot sign in" (seed user disabled in the identity provider: it does **not** prove AC5, which is about the application's own deactivated state) | Drive it through WW-86's deactivation, not a seed |
| E2 | Deactivated, sync PENDING, correct password | per W85-Q9: no session, `/login?error` | stack `AccountAdminApiIT.deactivationTakesAllAuthorityFromTheNextRequest...`, `aBrowserSessionOpenedBeforeTheDeactivationGetsNothing...`, `anAuthentikFailureLeavesTheAccountDeactivatedPending...` (authority only) | End-state test (gap, RED first) |
| E3 | Stale invitation or ADMIN claim of a deactivated subject | never re-provisioned | stack `AccountAdminApiIT.staleInvitationAndAdminClaimsNeverProvisionADeactivatedAccount` | None |
| E4 | Session ended | next call 401, SPA to sign-in | `session.spec.ts` "when the backend session ends the next call returns the user to sign in" (removes the cookie, so it does **not** prove that a session expires, AC6) | Idle value honoured: config test that `server.servlet.session.timeout` follows `WW_SESSION_TIMEOUT` (gap) |
| E5 | Absolute age | anonymous after limit | stack `AccountAdminApiIT.aBrowserSessionOlderThanItsMaximumAgeMustSignInAgain` | Not on main; W85-Q10 |
| E6 | Sign-out, back button, other tab | session ended | `session.spec.ts` (4) | None |

## Concurrency, isolation, restart risks

Binding is idempotent for the same subject (`ProvisioningIT.concurrentFirstRequestsOfTheSameIdentityBothGetTheMembership`, stack `AccountConcurrencyIT`). New: domain allocation race (PK), domain removal versus binding, domain removal versus the registration worker (removal commits between the worker's insert and its Authentik call or mail: no link is sent, the invitation ends REVOKED and the Authentik invitation is deleted; removal committing first: the worker inserts nothing; scenario to be designed and approved by QA), registration duplicates. The session store is in memory, so a backend restart signs browsers out (silently while Authentik lives); a test of this is not planned (known limitation in `authentication.md`).

## Planned for later sessions

Implementation of the designed scenarios (`test-design/`, 5 feature files, 115 scenarios, designed only); splitting WW-92 (Jira, by QA or the story author); import into Xray; execution with exact SHAs. None done.
