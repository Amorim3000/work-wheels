> Status: Draft — review consolidated 2026-12-07; not approved. Pending: see `spec.md` status line.

# Tasks: WW-86 — Account administration

**Input:** [spec.md](spec.md), [plan.md](plan.md), [data-model.md](data-model.md), [contracts/admin-accounts.md](contracts/admin-accounts.md), [test-strategy.md](test-strategy.md).
**Format:** `[ID] [P?] [Story] Description`. `[P]` = can run in parallel. Selective TDD (QA Manual): tests first for the critical rules (role gate, deactivation guard, cancellation once, concurrency, reconciliation); keep RED/GREEN evidence.

No implementation task starts before the spec is approved. Extra blockers are named per task.

*(2026-12-12: implemented on the developer's authorization with the §2.3 approval still pending — process deviation recorded in the handoff. A ticked task is implemented and tested on this branch; it is not approved. Phase 0, T022, T045 and T080 stay open.)*

## Phase 0 — Approvals and agreements (not code)

- [ ] T001 PO: approve or reject WW86-D03 and D-WW22-02 (consolidated PO document, XD-15/XD-10); confirm AC6 at refinement; AC4 wording (Q10). Record outcomes in `review-questions.md`.
- [ ] T002 Team: approve the ADR 0014 amendment for WW86-D01 (text in `research.md` R2) and decide Q12 (ADMIN revocation).
- [ ] T003 Developer contracts with the WW-30/31/87/88 owner (Afonso, WW-30 developer role): port, account `FOR SHARE`, free idempotent cancellation, active trip, trip ended, P-4 (Q17, XD-17).
- [ ] T004 Developer contracts with WW-22 (ownership per `spec.md` → Dependencies: WW-22 builds the policy, shared service, guard; WW-86 the `account` table, role gate, deactivation, its endpoint), WW-117 (`platformHealth` field, WW86-D06) and WW-85 (account creation at provisioning, profile data, Q16).
- [ ] T005 After PR #96 is merged or closed: verify the Authentik disable call and the minimal permission on the target version (Q13).

## Phase 1 — Foundation

- [x] T010 Migration "account status" (next free Flyway number at rebase): `account` table + backfill under `SET LOCAL app.cross_organization = 'on'`, in `app/backend/src/main/resources/db/migration/`; its FlywayUpgradeIT asserts a non-zero number of backfilled rows. First step of the integration order (plan.md). — *2026-12-12: done in the WW-86 foundation (V15), merged via WW-22; V17 (WW-22) and V18 (this story) after it.*
- [x] T011 [P] Tests first: `findBySubject`, `bindInvitation`, `provisionAdmin` give nothing for a deactivated account, while the management reads (member list, role-change target lookup, admin list) still return the person with status `DEACTIVATED` (`JdbcMembershipService` IT, real PostgreSQL). — *2026-12-12: JdbcMembershipService paths covered by AccountAdminApiIT (deactivated: no authority, no binding, no ADMIN) and AccountConcurrencyIT.*
- [x] T012 Implement account adapter and the membership filter; provisioning creates the account row (after T004). — *2026-12-12: foundation + V18 profile backfill; provisioning creates the account (WW-85 code).*
- [x] T013 Routes in `iam/SecurityConfiguration.java`: `PUT /api/v1/admin/accounts/*/roles` → ADMIN, FLEET_MANAGER (own rule, declared first); then `/api/v1/admin/**` → ADMIN.

## Phase 2 — Role gate (blocked by T002)

- [x] T020 [P] Tests first: next request after add and after remove, cookie (`BrowserSessionTest`) and bearer (`SecurityApiTest`); deactivated account with an old session and an old bearer token gets nothing; stale `ww_invite` and admin claims provision nothing for a deactivated account; ADMIN needs claim and membership. — *2026-12-12: AccountAdminApiIT, LocalRoleAuthorityIT, ProvisionedJwtConverterTest (RED captured for the new converter tests).*
- [x] T021 Change `ProvisionedJwtConverter` per WW86-D01 and Q12; update `ProvisionedJwtConverterTest` A27 wording only as the amendment states. — *2026-12-12: behind `work-wheels.security.business-role-authority=MEMBERSHIPS` (default keeps the approved rule) until T002.*
- [ ] T022 Update `doc/content/architecture/authentication.md` (lines 3, 14, 21, acceptance rows) after the amendment is approved.

## Phase 3 — US1 list (P1)

- [x] T030 [P] [US1] Cucumber `account-list.feature` (`@REQ_WW-86`): invite → Pending; expiry boundary → Expired; deactivated with Authentik down → synchronization pending. — *2026-12-12: `features/organization/account-administration.feature`: the AC1/AC2/AC4 scenarios that can run now; the rest listed in its header.*
- [x] T031 [US1] `GET /api/v1/admin/accounts` (one query per page; no Authentik call per row; bounded read-only system-scope read after the role check, research R4).
- [x] T032 [US1] Admin list in `app/frontend/src/pages/Areas.tsx` as a `SectionedArea` section (search, status filter, status as text); Playwright + axe (WW86-D10). — *2026-12-12: in `AdminArea` (pages/Accounts.tsx); SectionedArea does not exist in this stack. axe not run (no axe tooling in app/e2e).*
- [x] T032a Seed identity with `FLEET_MANAGER` and `ADMIN` for the #108 multi-role navigation test (WW86-D09); tell the #108 developer when it exists. — *2026-12-12: `ops.admin` in the demo blueprint and DevSeeder; #108 still to be told.*

## Phase 4 — US2 deactivation (P1)

- [x] T040 [P] [US2] Tests first with a fake port: active trip → 409, nothing changes; bookings cancelled count; retry cancels nothing; target ADMIN/self → 403; rollback on a failure in any step. — *2026-12-12: AccountConcurrencyIT with a test-only fake port (no production adapter).*
- [x] T041 [P] [US2] Last Client Manager tests, incl. two Client Managers deactivated concurrently (blocked by D-WW22-02 approval for merge, not for writing). — *2026-12-12: AccountAdminApiIT + AccountConcurrencyIT (two concurrent, CM vs role change); merge still waits for D-WW22-02.*
- [x] T042 [US2] `AccountAdministration.deactivate` (scope before tx, lock order, port).
- [x] T043 [US2] `AuthentikClient.disableUser` after commit; reconciliation job with backoff; `AuthentikClientTest`; blueprint permission (after T005). — *2026-12-12: retry job AccountIdentitySync; AuthentikClient.disableUser verified against Authentik 2026.8.7 in the E2E stack; blueprint `authentik_core.change_user`.*
- [x] T044 [P] [US2] Reconciliation tests: Authentik error, timeout, recovery, restart (state persisted), repeated admin request. — *2026-12-12: AccountAdminApiIT (error, retry, fresh component over persisted state), AccountConcurrencyIT (claim inside the lease), AccountIdentitySyncTest (backoff).*
- [ ] T045 [US2] Integration with the real booking/trip modules (blocked by WW-30/31/87 merged): open-window booking (WW86-D03), pending deposit (P-4 call observed), BR19 department unchanged, two-tenant, concurrency vs booking creation and vs trip start.
- [x] T046 [US2] E2E: deactivate a synthetic user → sign-in refused; IdP-down case shows "synchronization pending". — *2026-12-12: `app/e2e/tests/accounts.spec.ts` (deactivate → open session 403 → Authentik user inactive → new sign-in refused). IdP-down shown in the page: covered by AccountAdminApiIT, not by E2E.*
- [x] T047 [US2] UI: confirmation dialog explaining the cancellation; result with count; messages for `ACTIVE_TRIP`, `LAST_CLIENT_MANAGER`; axe. — *2026-12-12: dialog, result with count, specific messages; axe not run.*

## Phase 5 — US4 authorization (P1)

- [x] T050 [US4] Matrix test: each admin route × {no credential, EMPLOYEE, TECHNICIAN, CLIENT_MANAGER, FLEET_MANAGER, ADMIN}; on `PUT /api/v1/admin/accounts/{subject}/roles` FLEET_MANAGER is admitted by the route and gets 200 for its rows (CLIENT_MANAGER, TECHNICIAN) and `403 TARGET_NOT_ALLOWED` for any other role in the body, while EMPLOYEE, TECHNICIAN and CLIENT_MANAGER get 403 at the route; every other admin route is 403 for FLEET_MANAGER; admin-only identity gets 403 on fleet and business routes; manager invitation flows unchanged. — *2026-12-12: AccountAdminApiIT matrix + Cucumber AC4 outlines.*

## Phase 6 — US3 role change (P2) (shared with WW-22; blocked by T002, T004 and WW-22's shared service)

- [x] T060 [P] [US3] Tests first, for the WW-86 endpoint only: route rule (ADMIN and FLEET_MANAGER admitted, others 403), body `{ "roles": [...] }` validation (422), response shape, and the shared service's codes passed through unchanged (`403 TARGET_NOT_ALLOWED`, `404 MEMBER_NOT_FOUND`, `409 ACCOUNT_DEACTIVATED`, `409 LAST_ROLE`, `409 LAST_CLIENT_MANAGER`). The full policy matrix test is WW-22's (`MembershipPolicyTest`). — *2026-12-12: AccountAdminApiIT.*
- [ ] T061 *(n/a, 2026-12-07: WW-22 owns the booking effects of removing `EMPLOYEE`, DEC-10; ADMIN and FLEET_MANAGER never remove it.)* Original: WW86-D04 tests: EMPLOYEE removed with future bookings → cancelled; during active trip → 409; CLIENT_MANAGER added to an employee → nothing cancelled.
- [x] T062 [US3] Build `PUT /api/v1/admin/accounts/{subject}/roles` in `organization/web/AccountAdminController.java`: body `{ "roles": [...] }`, response `{ subject, roles }` per `contracts/admin-accounts.md`, bounded system-scope target lookup before the transaction (research R4), write transaction under the target's organization scope calling WW-22's shared service; admin and fleet-manager UI rows; axe. — *2026-12-12: controller in `organization/adapter/web/AccountAdminController.java`; admin/fleet UI rows in the admin area only (a fleet manager has no list to act from yet).*

## Phase 7 — US5 duplicate invite (P2)

- [x] T070 [US5] Tests pinning `IDENTITY_EXISTS` / `INVITATION_PENDING` with no Authentik invitation or e-mail created (extend `ProvisioningIT`). — *2026-12-12: ProvisioningIT `aDuplicateAddressIsRefusedWithoutAnAuthentikInvitationOrAnEmail`.*

## Phase 8 — US6 platform health (P3) (later, separate phase: needs WW-117 panel and `platformHealth`)

- [ ] T080 [US6] Admin health page in `AdminArea`: health status from WW-117's `platformHealth` field (`UP` / `DOWN` / `UNKNOWN`; `DOWN` and `UNKNOWN` never shown as healthy) and the WW-117 component, placed here by WW-86, which owns this E2E check; Playwright + axe; "unavailable" never shown as healthy. The page never calls `/actuator/health` (not reachable from the browser, research R7).

## Phase 9 — Polish

- [ ] T090 Handoff per `qa/handoff-contract.md`; one independent review; human merge.

**Dependencies:** T001–T005 → T010 → T011/T012 → T013 → phases 2–8. Integration order (plan.md): T010 lands before WW-22; WW-22's policy, service and guard land before phases 4 and 6. Phase 2 needs T002. T045 (needs WW-30, WW-31, WW-87 merged) and Phase 8 (needs WW-117) are separate, later phases.
