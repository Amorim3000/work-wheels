> Status: **In implementation** (2026-12-16). PO decisions of 2026-12-14 are applied: [decisions.md](decisions.md). Go-ahead: the PO's statement recorded there, not a formal review. Independent human review and QA verification: pending.

# Tasks: WW-85

Format: `[ID] [P] [AC] description (file)`. `[P]` = can run in parallel (different files). RED must fail for the intended reason before its GREEN.

## Phase 1: Setup

- [ ] T001 PO answers recorded and go-ahead stated by the PO ([decisions.md](decisions.md)). **Open:** formal review of the spec on the pull request; QA splits WW-92 into nine atomic Tests (keys replace `TBD-new` in traceability.md)
- [ ] T002 Base composed locally from #112 and the head of #110 (plan.md, "Base used"); no migration is needed. **Open:** update on `main` when the stack is merged
- [ ] T003 `isDeactivated` built as the contract says (abstract). **Open:** Francisco confirms it in the review, with the edits in the shared files (W85-Q13)

## Phase 2: Matrix and gaps, no production code (AC3, AC4, AC6)

- [X] T004 [P] [AC3] 401 for an anonymous browser and a garbage bearer on every protected route (`test/iam/AccessMatrixIT.java`, table in `test/iam/RouteRegistry.java`)
- [X] T005 [P] [AC3] Role x route x method (incl. HEAD), session and bearer, 403 changes nothing (`test/iam/AccessMatrixIT.java`)
- [X] T006 [P] [AC3] Route coverage both ways against the running application (`test/iam/RouteCoverageIT.java`)
- [X] T007 [P] [AC3] CSRF on every mutating route (`test/iam/AccessMatrixIT.java`); cookie and bearer together (`test/iam/SignInAndSessionIT.java`)
- [X] T008 [P] [AC4] Foreign and unknown id give the same answer on every route that takes one, plus the lists (`test/iam/ExistenceHidingIT.java`)
- [X] T009 [P] [AC4] Invitation into another organization: 403, equal for an unknown one (W85-Q11) (`test/iam/ExistenceHidingIT.java`)
- [X] T010 [P] [AC6] Configured idle limit (30 min) and age limit (8 h) decided by the running container (`test/iam/SignInAndSessionIT.java`); both follow `WW_SESSION_TIMEOUT` and `WW_SESSION_MAX_AGE` (`app/e2e/tests/session-expiry.spec.ts`)
- [X] T011 [AC1..AC6] Cucumber feature tagged `@REQ_WW-85`, `@TEST_pending`, `@AC1..@AC6` and the part (`features/iam/registration-sign-in-and-access.feature`, `test/acceptance/AccessSteps.java`)
- [ ] T012 Playwright specs mapped to the nine parts in traceability.md. **Open:** the real keys (QA)
- **Checkpoint**: matrix rows A, B, C, E4 have a named test or a recorded gap owner.

## Phase 3: User Story 5 — deactivated account cannot sign in (AC5), after W85-Q9

- [X] T013 RED [AC5] Refusal at the callback in every synchronization state, unreadable status, stale invitation, ADMIN claim, race (`test/iam/SignInAndSessionIT.java`; `app/e2e/tests/deactivated-sign-in.spec.ts`)
- [X] T014 RED contract tests of `MembershipService.isDeactivated` (`test/organization/AccountStatusIT.java`)
- [X] T015 GREEN `MembershipService.isDeactivated`, abstract (no default), and the `JdbcMembershipService` implementation (`main/organization/api/MembershipService.java`, `main/organization/JdbcMembershipService.java`)
- [X] T016 GREEN the callback ends the session and lands on `/login?error` (`main/iam/BrowserSecurityConfiguration.java`); the page shows the failure and does not restart by itself (`app/frontend/src/App.tsx`, `App.test.ts`)
- **Checkpoint**: T013, T014 green; `AccountAdminApiIT` still green.

## Phase 4: registration by e-mail domain — OUT OF SCOPE

The PO left domain registration out of the MVP (2026-12-14, [decisions.md](decisions.md)). T017 to T028 are **not done and not planned**; they have no checkbox so that nobody reads them as open or finished work.

- ~~out of scope~~ T017 [P] RED unit + jqwik `EmailAddress` and `RegistrationPolicy`: normalization table, look-alikes, sub-domain, malformed, idempotence, never a role other than EMPLOYEE (`test/organization/domain/EmailAddressTest.java`, `RegistrationPolicyTest.java`)
- ~~out of scope~~ T018 [P] RED migration + RLS IT: `organization_domain` PK uniqueness under concurrent inserts, client scope sees own rows only, `invitation.source` check (`test/organization/EmailDomainIT.java`, Flyway upgrade IT)
- ~~out of scope~~ T019 RED registration IT: eligible creates one invitation and one mail; unknown, denied, existing, deactivated, pending (a repeat inside 72 h keeps the live link), cap reached, delivery failure all return the identical response and create nothing (`test/organization/RegistrationIT.java`, SC-001)
- ~~out of scope~~ T020 RED concurrency: two requests for one e-mail; domain removal versus binding (`test/organization/RegistrationConcurrencyIT.java`)
- ~~out of scope~~ T021 RED binding of a DOMAIN invitation with a token e-mail that differs: no membership (`test/iam/ProvisionedJwtConverterTest.java`, additive)
- ~~out of scope~~ T022 GREEN domain classes `EmailAddress`, `RegistrationPolicy` (`main/organization/domain/`)
- ~~out of scope~~ T023 GREEN migration "organization e-mail domains and invitation source" (`main/resources/db/migration/V<next>__...sql`)
- ~~out of scope~~ T024 GREEN extract the create-Authentik-invitation-with-compensation sequence from `InvitationService.invite` into one shared method; existing `ProvisioningIT` unchanged and green (`main/organization/InvitationService.java`)
- ~~out of scope~~ T025 GREEN `RegistrationService` and `RegistrationController`, route rule in `SecurityConfiguration.routes()`, CSRF exemption for that path only, rule registered only when the feature switch is on (`main/organization/application/`, `main/organization/adapter/web/`, `main/iam/SecurityConfiguration.java`)
- ~~out of scope~~ T026 GREEN `EmailDomainService` and `email-domains` routes with RLS, deny list, revoke-on-removal (`main/organization/application/`, `adapter/web/`) — coordinate with WW-13
- ~~out of scope~~ T027 GREEN bounded queue and worker (constant work on the request thread, no transaction across a remote call), throttle key without `+tag`, per-domain and per-organization caps, source key from the trusted proxy, no revoke-and-replace, metrics and alert; timing test of SC-001 (`main/organization/application/`)
- ~~out of scope~~ T028 [P] Playwright: registration page, neutral message, activation, landing as EMPLOYEE; axe on the page (`app/e2e/tests/registration.spec.ts`, frontend page)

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
