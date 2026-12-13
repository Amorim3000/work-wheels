> Status: Draft / Pending independent approval; approver: none. No task is done. Every task from T013 on is blocked until spec and plan are approved; Phase 4 is also blocked by W85-Q1 to Q5, Q12 and the security review; Phase 3 by W85-Q9. Paths: backend `app/backend/src/main/java/pt/ua/workwheels/` (`main/`), tests `app/backend/src/test/java/pt/ua/workwheels/` (`test/`), features `app/backend/src/test/resources/features/iam/`.

# Tasks: WW-85

Format: `[ID] [P] [AC] description (file)`. `[P]` = can run in parallel (different files). RED must fail for the intended reason before its GREEN.

## Phase 1: Setup

- [ ] T001 Confirm approvals and PO answers listed in handoff.md; QA splits WW-92 into atomic Tests, ten tags recommended (keys replace `TBD-new` in traceability.md)
- [ ] T002 Rebase on the composed stack when #110/#112/#120 are merged; take the next free migration number (V22 today)
- [ ] T003 Agree with Francisco the `isDeactivated` contract and the order of edits in the shared files (W85-Q13)

## Phase 2: Matrix and gaps, no production code (AC3, AC4, AC6)

- [ ] T004 [P] [AC3] Parameterized 401 test over the whole route table, both chains (`test/iam/RouteMatrixTest.java`)
- [ ] T005 [P] [AC3] Role x route x method (incl. HEAD) 403 matrix, bearer and session (`test/iam/RouteMatrixTest.java`)
- [ ] T006 [P] [AC3] Route-coverage test: every `RequestMappingHandlerMapping` handler has an explicit rule or is public by design (`test/iam/RouteCoverageTest.java`)
- [ ] T007 [P] [AC3] CSRF refusal on every mutating route for a cookie session (`test/iam/CsrfMatrixTest.java`); request with cookie and bearer together (B8)
- [ ] T008 [P] [AC4] Existence-hiding check per id-bearing route: body equal for foreign and missing id (`test/iam/TenantExistenceTest.java`)
- [ ] T009 [P] [AC4] Invitation outside the inviter's organization asserts the status chosen in W85-Q11 (`test/organization/ProvisioningIT.java`, additive)
- [ ] T010 [P] [AC6] Config test: session idle timeout follows `WW_SESSION_TIMEOUT` (`test/iam/SessionTimeoutConfigTest.java`)
- [ ] T011 [AC1..AC6] Cucumber features tagged `@REQ_WW-85` / `@TEST_<key>` / `@AC1..@AC6` written from `test-design/` (`features/iam/sign-in-and-access.feature`, steps `test/acceptance/AccessSteps.java`)
- [ ] T012 Map the six Playwright specs to the new Test keys in the test titles or tags (`app/e2e/tests/*.spec.ts`)
- **Checkpoint**: matrix rows A, B, C, E4 have a named test or a recorded gap owner.

## Phase 3: User Story 5 — deactivated account cannot sign in (AC5), after W85-Q9

- [ ] T013 RED [AC5] End-state test: deactivated account, sync PENDING, correct password: no session cookie with authority, redirect `/login?error`, no re-provisioning by stale invitation or ADMIN claim (`test/iam/DeactivatedSignInIT.java`; Playwright `accounts` journey)
- [ ] T014 RED contract tests for `MembershipService.isDeactivated`: active false, deactivated true, unknown false (`test/organization/DeactivatedStatusIT.java`)
- [ ] T015 GREEN `MembershipService.isDeactivated` default method and `JdbcMembershipService` implementation (`main/organization/api/MembershipService.java`, `main/organization/JdbcMembershipService.java`)
- [ ] T016 GREEN success handler on the browser chain invalidates the session when deactivated (`main/iam/BrowserSecurityConfiguration.java`); error page does not restart authorization (no loop)
- **Checkpoint**: T013, T014 green; `AccountAdminApiIT` still green.

## Phase 4: User Story 1 — registration by e-mail domain (AC1), after approvals

- [ ] T017 [P] RED unit + jqwik `EmailAddress` and `RegistrationPolicy`: normalization table, look-alikes, sub-domain, malformed, idempotence, never a role other than EMPLOYEE (`test/organization/domain/EmailAddressTest.java`, `RegistrationPolicyTest.java`)
- [ ] T018 [P] RED migration + RLS IT: `organization_domain` PK uniqueness under concurrent inserts, client scope sees own rows only, `invitation.source` check (`test/organization/EmailDomainIT.java`, Flyway upgrade IT)
- [ ] T019 RED registration IT: eligible creates one invitation and one mail; unknown, denied, existing, deactivated, pending (a repeat inside 72 h keeps the live link), cap reached, delivery failure all return the identical response and create nothing (`test/organization/RegistrationIT.java`, SC-001)
- [ ] T020 RED concurrency: two requests for one e-mail; domain removal versus binding (`test/organization/RegistrationConcurrencyIT.java`)
- [ ] T021 RED binding of a DOMAIN invitation with a token e-mail that differs: no membership (`test/iam/ProvisionedJwtConverterTest.java`, additive)
- [ ] T022 GREEN domain classes `EmailAddress`, `RegistrationPolicy` (`main/organization/domain/`)
- [ ] T023 GREEN migration "organization e-mail domains and invitation source" (`main/resources/db/migration/V<next>__...sql`)
- [ ] T024 GREEN extract the create-Authentik-invitation-with-compensation sequence from `InvitationService.invite` into one shared method; existing `ProvisioningIT` unchanged and green (`main/organization/InvitationService.java`)
- [ ] T025 GREEN `RegistrationService` and `RegistrationController`, route rule in `SecurityConfiguration.routes()`, CSRF exemption for that path only, rule registered only when the feature switch is on (`main/organization/application/`, `main/organization/adapter/web/`, `main/iam/SecurityConfiguration.java`)
- [ ] T026 GREEN `EmailDomainService` and `email-domains` routes with RLS, deny list, revoke-on-removal (`main/organization/application/`, `adapter/web/`) — coordinate with WW-13
- [ ] T027 GREEN bounded queue and worker (constant work on the request thread, no transaction across a remote call), throttle key without `+tag`, per-domain and per-organization caps, source key from the trusted proxy, no revoke-and-replace, metrics and alert; timing test of SC-001 (`main/organization/application/`)
- [ ] T028 [P] Playwright: registration page, neutral message, activation, landing as EMPLOYEE; axe on the page (`app/e2e/tests/registration.spec.ts`, frontend page)
- **Checkpoint**: SC-001 to SC-003 green; matrix rows D1 to D10 have tests; route-coverage test still green.

## Phase 5: Documentation and closure

- [ ] T029 Update `authentication.md` "Known limitations" and `po-divergences` row 8 only after the ADR 0014 amendment is accepted (team)
- [ ] T030 `make test`, `make integration`, `make frontend-build`, `make verify`, `make docs-build`; record results in handoff.md with the exact SHA
- [ ] T032 AI declaration in the PR (`qa/handoff-contract.md` §3, `qa/ai-log-template.md`): tool, model, what it produced
- [ ] T033 Independent AI review of the PR; each finding gets a human disposition (finding, severity, file/line, evidence, accepted/rejected/false positive, verification) recorded in the PR
- [ ] T034 QA creates the real Xray Tests of the WW-92 split and replaces every `@TEST_TBD-new-split-of-WW-92-<part>` tag (`xray-preflight.py` needs real keys before merge to `main`); import the execution result of the integrated revision
- [ ] T035 Product Owner and QA acceptance (separate from merge and from CI)
- [ ] T031 Optional ZAP baseline against the registration route in isolation (Jira: optional; needs authorization)

## Dependencies

T013 to T016 need T003. Phase 4 needs T017 to T021 RED before T022 to T027. T025 needs T024 and T023. T011 needs `test-design/`. Phases 2 and 3 can run in parallel.
