# Handoff: WW-86 — Account administration

Author handoff following [qa/handoff-contract.md](../../qa/handoff-contract.md). Facts only. The independent review and QA verification stay **pending**; nothing here is an approval.

## Process deviation (recorded, not resolved)

The spec, plan and tasks are still **not approved** (QA Manual §2.3). On 2026-12-12 the person responsible for the implementation authorized the agent to implement WW-86 on this branch before that approval. PR #112 carries spec, plan, code, tests and evidence together and stays a draft. That authorization is **not** an independent approval and does **not** waive the QA Manual, which was not edited. Still pending:

- independent approval of the spec and plan (§2.3), by someone other than the author;
- QA's per-criterion Xray Tests (every scenario keeps `@TEST_pending`);
- the decisions listed under "Open decisions", in particular the ADR 0014 amendment. The code isolates that behaviour; it does not present the amendment as approved.

## 1. Input and scope

- **Jira key / branch / PR:** WW-86 / `WW-86-account-admin` / #112 (draft). Head SHA: see the PR.
- **Stack** (merge commits, no cherry-picks): `main ← WW-105-hubs (#109) ← WW-23-rules-of-use (#111) ← WW-86-account-foundation (#120) ← WW-22-departments (#110) ← WW-86-account-admin (#112)`. The base of #112 is now `WW-22-departments`, so the PR shows only WW-86's own diff.
- **Input read:**
  - `specs/WW-86-account-admin/`: spec, plan, research, contract, data model, foundation, test strategy, and the independent test design of 2026-12-11.
  - The WW-22 and WW-23 handoffs.
  - The I4 cross-story decisions (XD-14 … XD-20).
  - ADR 0014, 0016 and 0018.
  - `authentication.md`.
- **Author / agent:** Claude Code (Opus 5.5), under the implementation owner's direction.
- **What WW-86 adds:**
  - **List:** `GET /api/v1/admin/accounts`. One query per page returns accounts plus pending and expired invitations, with search and status filters. Authentik is never called.
  - **Deactivation:** `POST /api/v1/admin/accounts/{subject}/deactivation`.
    - One local transaction, in the target organization's scope: account lock, last-Client-Manager guard, `PersonBookingsPort` when a booking module exists, then the status change.
    - After the commit, the user is disabled in Authentik. The sync state is persistent, and a scheduled retry with bounded backoff runs when the call fails (`AccountIdentitySync`).
  - **Role change:** `PUT /api/v1/admin/accounts/{subject}/roles`, through WW-22's shared `MembershipAdministration`, for ADMIN and FLEET_MANAGER.
  - **Role gate:**
    - A deactivated account gets no authority from its next request, on the bearer and session paths. Neither invitation binding nor ADMIN provisioning brings it back.
    - WW86-D01 (local memberships as the authority) and Q12 (ADMIN only at first provisioning) are reachable only with `work-wheels.security.business-role-authority=MEMBERSHIPS`. The default keeps the approved rule.
  - **Migration V18:** fills in account e-mails from accepted invitations (Q16 proposal A) and adds a partial index for pending syncs. No table or column was added.
  - **Profile at browser sign-in:** stores the name, and the e-mail only when Authentik marks it verified.
  - **Admin area:** search, status filter, statuses shown as text, deactivation with confirmation, the caller's own rows of the role policy, specific messages, and a `/me` refresh after every change.
  - **Synthetic persona:** `ops.admin` (FLEET_MANAGER + ADMIN) in the demo blueprint and DevSeeder, for #108.
  - **Blueprint:** the backend service account gets `authentik_core.change_user`.
- **Deliberately left out:**
  - Every real booking or trip effect (WW-30/31/87/88). There is no production no-op of `PersonBookingsPort`, and `ArchitectureTest` fails once booking classes exist without an implementation.
  - The platform-health page (US6/AC6). Its integration and E2E are with WW-117 (see `I4-HANDOFF/WW-117.md`).
  - Axe accessibility checks.
  - `SectionedArea`, which is not on this base.

## 2. Verification

- **Final run at `a1a72fa`** (2026-12-12, after every review fix):

  | Command | Result |
  |---|---|
  | `make verify` (with `MAVEN_ARGS=-Dmaven.repo.local=…`) | **PASS**: 352 backend unit, 601 integration and Cucumber, 0 failures, 0 skipped; frontend 40/40; lint, simulator, scripts and strict docs pass |
  | `PORT_OFFSET=60 make e2e` (isolated stack `ww86-e2e`, removed afterwards) | **PASS**: 60/60 |

  An earlier `make verify` at `e0f558e`, before the review fixes, also passed: 349 unit and 573 integration tests.
- **Targeted runs after the review fixes:**
  - `AccountAdminApiIT` 17, `AccountConcurrencyIT` 12, `LocalRoleAuthorityIT` 3, `ProvisioningIT` 25, `FlywayUpgradeIT` 12.
  - `AuthentikClientTest` 9, `ProvisionedJwtConverterTest` 15, `BrowserSessionTest` 11, `SecurityApiTest` 11.
  - `AcceptanceIT` 302 (WW-86 contributes 55 scenario runs).
  - All pass.
- **Real Authentik:** checked on the isolated stack `ww86-e2e`, Authentik 2026.8.7, with synthetic users only.
  - The `?uuid=` filter and `PATCH is_active` work with the blueprint's permission. The account reached `idp_sync DONE` on the first attempt.
  - The open session gets 403, and a new sign-in shows Authentik's error.
  - `accounts.spec.ts` covers this, and passes along with `login.spec.ts` and `invitations.spec.ts` (25/25).
- **Negative controls** (each protection removed, then restored):
  - Without the account-status filter in the membership lookup, 4 `AccountAdminApiIT` tests fail: old token, old session, sync pending, repeat.
  - With binding that ignores deactivation, `staleInvitationAndAdminClaimsNeverProvisionADeactivatedAccount` fails.
  - Without the organization re-check in the deactivation, the new race test fails on its first round: the only client manager was deactivated.
- **RED before GREEN, recorded:**
  - Three new converter tests failed against the previous converter.
  - The scope race above.
  - WW-22: 5 of 6 `MembershipInvariantsIT` tests failed before V17.
  - **Not recorded:** the failing runs of `AccountAdminApiIT` itself (written together with the code), the V18 upgrade test, and the Codex first-sign-in fix.
- **Intermittent:** in one full E2E run, `session.spec.ts` ("signing in with a different account…") timed out on a `fill` and passed when run alone. This is the same timeout already recorded in the WW-22 handoff. Not fixed.

## 3. Evidence, risks and decisions

### Decisions taken during implementation (for the reviewer to confirm or reject)

- **Default role authority.** `CLAIMS_AND_MEMBERSHIPS`, the rule in force, stays the default. WW86-D01 and Q12 option A sit behind `MEMBERSHIPS` until the ADR 0014 amendment is approved.
  - Commit `f2312ba` wrongly called Q12 a "coordinator decision" and made it unconditional. `f931ff9` corrected the code. The wrong message stays in history, because rewriting pushed history was not allowed.
- **ADMIN provisioning under the rule in force** adds ADMIN to an existing account only if the account is active and outside any client organization. The account row is locked first, so a concurrent deactivation and an ADMIN provisioning never both win.
- **Deactivation scope.**
  - The deactivation runs again when the account gained an organization between the lookup and the lock (concurrency review).
  - A `LAST_CLIENT_MANAGER` refusal follows D-WW22-02, which is Pending PO approval.
- **Q16 proposal A is implemented without a switch,** although Q16 is still open.
  - The name and e-mail come only from verified sources: the invitation e-mail, Authentik's verified e-mail, and the name at sign-in.
  - V18's backfill cannot be undone by a later migration, but it only fills empty e-mails.
- **List entries follow the contract:** an account has `subject`, an invitation has `id`, and absent fields are left out. `size` was added to the contract.

### Independent reviews (AI, 2026-12-12; human review pending)

Three subagents reviewed security, concurrency, and architecture plus test quality. Codex ran once (`codex review --base origin/WW-22-departments`). Each finding, and what happened to it:

| Finding | Source | Outcome |
| --- | --- | --- |
| A deactivation with no scope skipped the last-CM guard when the account joined an organization meanwhile | concurrency | fixed, RED recorded |
| The retry batch could starve newer pending rows | concurrency | fixed (due rows selected in SQL) |
| The profile e-mail was stored without `email_verified` | security | fixed |
| `disableUser` could report "no such user" if Authentik ignored the filter | security | fixed (fails closed), unit tests |
| A first browser sign-in stored no profile | Codex | fixed, E2E checks it |
| Acceptance scenarios dropped with a wrong reason or none | tests | fixed: copied, or listed with the true reason |
| `IDENTITY_EXISTS` path not checked for "nothing sent"; a weak repeat assertion; a weak E2E refusal | tests | fixed |
| A race test cannot tell its two orders apart; the client-account variant tests the wrong rule | tests | documented in the tests; the guard is pinned deterministically elsewhere |
| Race tests never show that both orderings happened | tests | open (would need latches per round) |
| `change_user` is global on the backend token | security | narrowed on 2026-12-12, see the follow-up |
| Role checkboxes ignore the target's organization kind (the backend refuses) | security | fixed on 2026-12-12 |
| Lease and backoff use each instance's clock | concurrency | open, harmless (idempotent call) |

### Risks and known limits

- **Booking is not integrated.**
  - `AccountConcurrencyIT` proves WW-86's side of the proposed contract against a test-only fake: account `FOR SHARE` at trip start and at booking creation, and cancellation exactly once.
  - The real scenarios stay pending (T045). The contract was posted to the booking owner on #102.
- **Authentik permission.** A leaked backend token could now change any Authentik user, including their groups. Under the rule in force, adding a user to `work-wheels-admin` provisions ADMIN for an active operator account. Mitigations are to scope the permission (if Authentik allows it) and to protect and rotate the token.
- **Editable profile.** Authentik's user-settings flow lets users edit their name. Only the e-mail is protected (verified only); the name shown is what the user typed.
- **Fleet managers** choose accounts through the role-target search (follow-up).
- **Test-design disagreements.** Three are left for the test designer:
  - `ACCOUNT_NOT_FOUND` versus the contract's `MEMBER_NOT_FOUND`.
  - The official-rule oracle for removing a person's only role versus the provisional `LAST_ROLE`.
  - AC5 rows where the admin invites an EMPLOYEE, which the invitation matrix refuses.

### Open decisions (owner)

- §2.3 approval of spec and plan: a reviewer other than the author.
- ADR 0014 amendment for WW86-D01 and Q12: the team.
- D-WW22-02 (last Client Manager), WW86-D03, AC6 confirmation: the PO.
- Q16 (profile source): Afonso (WW-85) with Francisco.
- Booking contracts (XD-17, T003): Afonso.

### AI assistance

- Claude Code (Opus 5.5) wrote the code, the tests and this document, following the brief.
- Three independent subagents and one Codex review checked the work. Their findings and outcomes are in the table above.
- No human review has happened yet. Nothing here reports one.

<details><summary>Technical detail: files, commands and evidence</summary>

- Backend:
  - `organization/AccountAdministration.java`, `AccountIdentitySync.java`, `AuthentikClient.java` (`disableUser`), `JdbcMembershipService.java` (status filter, `provisionAdmin`/`provisionFirstAdmin`, `recordProfile`), `adapter/web/AccountAdminController.java`.
  - `iam/ProvisionedJwtConverter.java`, `BusinessRoleAuthority.java`, `SecurityConfiguration.java`, `BrowserSecurityConfiguration.java`.
  - `db/migration/V18__account_profile_and_sync_index.sql`.
- Frontend: `pages/Accounts.tsx`, `auth/session.tsx` (`refresh`), `pages/Areas.tsx`.
- Tests:
  - Backend: `AccountAdminApiIT`, `LocalRoleAuthorityIT`, `AccountConcurrencyIT`, `AccountIdentitySyncTest`, `AuthentikClientTest`, `ProvisionedJwtConverterTest`, `FlywayUpgradeIT` (V18), `ProvisioningIT` (T070).
  - Cucumber: `features/organization/account-administration.feature` + `AccountSteps`.
  - Frontend and E2E: `Accounts.test.ts`, `e2e/tests/accounts.spec.ts`.
- Commands:
  - `make verify` with `MAVEN_ARGS=-Dmaven.repo.local=…/backup/m2-repository`, because `~/.m2` has root-owned folders on this machine.
  - `PORT_OFFSET=60 make e2e`: the default e2e ports were taken by another project's stack.
  - Targeted: `./mvnw verify -Dit.test=… -Dtest=…`.
- Configuration:
  - `work-wheels.security.business-role-authority` (`BUSINESS_ROLE_AUTHORITY`, default `CLAIMS_AND_MEMBERSHIPS`).
  - `work-wheels.identity-sync.{scheduler-enabled,lease,backoff-base,backoff-max,interval}`: defaults true, PT60S, PT30S, PT30M, PT30S. The scheduler is off in tests.
- Lock order, verified by the concurrency review:
  - Deactivation: account `FOR UPDATE` → organization `FOR UPDATE` (guard) → booking port.
  - Role change: account → membership → organization → department (key share).
  - ADMIN provisioning: account `FOR UPDATE OF a` first.
  - All of these are compatible with `lockQuota` (organization `FOR SHARE` → department).
</details>

## Follow-up of 2026-12-12 (after the handoff above)

Implemented on the same branch, not reviewed by a person.

| Item | Result |
|---|---|
| Fleet managers had no way to pick an account for the role change | `GET /api/v1/role-targets` (search only, active non-admin accounts) and a "Change someone's roles" panel; the administrator's list stays ADMIN only |
| Role checkboxes offered combinations the organization cannot hold | filtered by `organizationKind`; the backend still decides |
| `change_user` was global on the backend token | replaced by a per-user grant at sign-in, enrollment and recovery; see the limits below |
| Race tests did not show both orders | four forced interleavings (lock held, second operation proven to wait) |
| Intermittent `session.spec.ts` | **not reproduced** (56 repeats of the file and 3 full suites with traces); nothing changed |

**Authentik permission, measured on 2026.8.7.** With the old global permission the service token could change anyone's e-mail, the superuser's included, and add users to `work-wheels-admin`. With per-user grants the superuser, administrators and people who never signed in answer 403, and deactivation still works on the real stack.

Limits that remain:

- On a granted user the token can still change the e-mail or add them to `work-wheels-admin`; Authentik has no field-level permission. Protect and rotate the token.
- A grant is revoked only at that person's next sign-in, so someone promoted to administrator stays reachable until then.
- Accounts that existed before this change get the grant at their next sign-in. Until then a deactivation stays `DEACTIVATED_SYNC_PENDING` (Work Wheels already refuses them, but Authentik does not). There is no backfill.
- The role-target search still lets a fleet manager find accounts by guessing name fragments; they may change those accounts anyway.

## 4. Sign-off

- **Author handoff:** completed on 2026-12-12 at `a1a72fa` (code); this file is committed after it.
- **Independent review / QA verification:** pending (a human reviewer decides; never filled in by the author or an agent).
