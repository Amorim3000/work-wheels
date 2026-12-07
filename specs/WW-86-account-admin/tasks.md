> Status: Draft — review consolidated 2026-12-07; not approved. Pending: see `spec.md` status line.

# Tasks: WW-86 — Account administration

**Input:** [spec.md](spec.md), [plan.md](plan.md), [data-model.md](data-model.md), [contracts/admin-accounts.md](contracts/admin-accounts.md), [test-strategy.md](test-strategy.md).
**Format:** `[ID] [P?] [Story] Description`. `[P]` = can run in parallel. Selective TDD (QA Manual): tests first for the critical rules (role gate, deactivation guard, cancellation once, concurrency, reconciliation); keep RED/GREEN evidence.

No implementation task starts before the spec is approved. Extra blockers are named per task.

## Phase 0 — Approvals and agreements (not code)

- [ ] T001 PO: approve or reject WW86-D03, WW86-D04 and D-WW22-02 (consolidated PO document, XD-15/XD-10); confirm AC6 at refinement; AC4 wording (Q10). Record outcomes in `review-questions.md`.
- [ ] T002 Team: approve the ADR 0014 amendment for WW86-D01 (text in `research.md` R2) and decide Q12 (ADMIN revocation).
- [ ] T003 Developer contracts with the WW-30/31/87/88 owner (Afonso, WW-30 developer role): port, account `FOR SHARE`, free idempotent cancellation, active trip, trip ended, P-4 (Q17, XD-17).
- [ ] T004 Developer contracts with WW-22 (shared membership policy, endpoint) and WW-85 (account creation at provisioning, profile data, Q16).
- [ ] T005 After PR #96 is merged or closed: verify the Authentik disable call and the minimal permission on the target version (Q13).

## Phase 1 — Foundation

- [ ] T010 Migration "account status" (next free Flyway number at rebase): `account` table + backfill, in `app/backend/src/main/resources/db/migration/`.
- [ ] T011 [P] Tests first: `findBySubject`, `bindInvitation`, `provisionAdmin` give nothing for a deactivated account (`JdbcMembershipService` IT, real PostgreSQL).
- [ ] T012 Implement account adapter and the membership filter; provisioning creates the account row (after T004).
- [ ] T013 Routes `/api/v1/admin/**` → ADMIN in `iam/SecurityConfiguration.java`.

## Phase 2 — Role gate (blocked by T002)

- [ ] T020 [P] Tests first: next request after add and after remove, cookie (`BrowserSessionTest`) and bearer (`SecurityApiTest`); deactivated account with an old session and an old bearer token gets nothing; stale `ww_invite` and admin claims provision nothing for a deactivated account; ADMIN needs claim and membership.
- [ ] T021 Change `ProvisionedJwtConverter` per WW86-D01 and Q12; update `ProvisionedJwtConverterTest` A27 wording only as the amendment states.
- [ ] T022 Update `doc/content/architecture/authentication.md` (lines 3, 14, 21, acceptance rows) after the amendment is approved.

## Phase 3 — US1 list (P1)

- [ ] T030 [P] [US1] Cucumber `account-list.feature` (`@REQ_WW-86`): invite → Pending; expiry boundary → Expired; deactivated with Authentik down → synchronization pending.
- [ ] T031 [US1] `GET /api/v1/admin/accounts` (one query per page; no Authentik call per row).
- [ ] T032 [US1] Admin list in `app/frontend/src/pages/Areas.tsx` (search, status filter, status as text); Playwright + axe.

## Phase 4 — US2 deactivation (P1)

- [ ] T040 [P] [US2] Tests first with a fake port: active trip → 409, nothing changes; bookings cancelled count; retry cancels nothing; target ADMIN/self → 403; rollback on a failure in any step.
- [ ] T041 [P] [US2] Last Client Manager tests, incl. two Client Managers deactivated concurrently (blocked by D-WW22-02 approval for merge, not for writing).
- [ ] T042 [US2] `AccountAdministration.deactivate` (scope before tx, lock order, port).
- [ ] T043 [US2] `AuthentikClient.disableUser` after commit; reconciliation job with backoff; `AuthentikClientTest`; blueprint permission (after T005).
- [ ] T044 [P] [US2] Reconciliation tests: Authentik error, timeout, recovery, restart (state persisted), repeated admin request.
- [ ] T045 [US2] Integration with the real booking/trip modules (blocked by WW-30/31/87 merged): open-window booking (WW86-D03), pending deposit (P-4 call observed), BR19 department unchanged, two-tenant, concurrency vs booking creation and vs trip start.
- [ ] T046 [US2] E2E: deactivate a synthetic user → sign-in refused; IdP-down case shows "synchronization pending".
- [ ] T047 [US2] UI: confirmation dialog explaining the cancellation; result with count; messages for `ACTIVE_TRIP`, `LAST_CLIENT_MANAGER`; axe.

## Phase 5 — US4 authorization (P1)

- [ ] T050 [US4] Matrix test: each admin route × {no credential, EMPLOYEE, TECHNICIAN, CLIENT_MANAGER, FLEET_MANAGER, ADMIN}; admin-only identity gets 403 on fleet and business routes; manager invitation flows unchanged.

## Phase 6 — US3 role change (P2) (shared with WW-22; blocked by T002, T004)

- [ ] T060 [P] [US3] Tests first: full actor × role matrix (WW86-D02), self, ADMIN in body, tenant unchanged, deactivated target, roles outside authority untouched.
- [ ] T061 [P] [US3] WW86-D04 tests: EMPLOYEE removed with future bookings → cancelled; during active trip → 409; CLIENT_MANAGER added to an employee → nothing cancelled (merge blocked by PO approval).
- [ ] T062 [US3] Admin and Fleet Manager rows in the shared role-change operation; UI rows; axe.

## Phase 7 — US5 duplicate invite (P2)

- [ ] T070 [US5] Tests pinning `IDENTITY_EXISTS` / `INVITATION_PENDING` with no Authentik invitation or e-mail created (extend `ProvisioningIT`).

## Phase 8 — US6 platform health (P3) (blocked by WW-117 panel)

- [ ] T080 [US6] Admin health page with health status and the WW-117 component; Playwright + axe; "unavailable" never shown as healthy.

## Phase 9 — Polish

- [ ] T090 Handoff per `qa/handoff-contract.md`; one independent review; human merge.

**Dependencies:** T001–T005 → T010 → T011/T012 → T013 → phases 2–8. Phase 2 needs T002. T045 needs WW-30, WW-31, WW-87 merged. Phase 8 needs WW-117.
