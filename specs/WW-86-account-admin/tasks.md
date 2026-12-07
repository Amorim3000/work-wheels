> Status: Draft for review, not approved. Prepared 2026-12-07.

# Tasks: WW-86 — Account administration

**Input:** [spec.md](spec.md), [plan.md](plan.md), [data-model.md](data-model.md), [contracts/admin-accounts.md](contracts/admin-accounts.md), [test-strategy.md](test-strategy.md).
**Format:** `[ID] [P?] [Story] Description`. `[P]` = can run in parallel. Tests come first for the critical rules (quota release once, deactivation guard, concurrency), per the QA Manual's selective TDD; keep RED/GREEN evidence.

**All implementation tasks (T010 onward) are blocked until the spec is approved.** Extra blockers are named per task.

## Phase 0 — Decisions and agreements (not code)

- [ ] T001 Get decisions Q1–Q5, Q8–Q11 from PO/team (`review-questions.md`); record approved ones in `spec.md` Clarifications with their tier.
- [ ] T002 Agree the consumed contract with Afonso (WW-30/WW-31/WW-87): cancel future bookings of a person in the caller's transaction, active-trip check, shared lock with trip start and booking creation (Q7). Record the agreed shape by reference to the WW-30 plan.
- [ ] T003 Agree the WW-85 / WW-86 split for "deactivated can't sign in" and the 403 matrix (Q6); and the WW-22 / WW-86 split for role changes (Q8).
- [ ] T004 Check Authentik 2026.11 RBAC permission names for disabling a user and changing groups; wait for PR #96 outcome.

## Phase 1 — Foundational (blocked until spec approved)

- [ ] T010 Migration (next free Flyway version at merge; V9 is PR #84): `account` table + backfill, in `app/backend/src/main/resources/db/migration/`.
- [ ] T011 [P] Unit tests first: `DeactivationPolicy` (active trip → refused; already deactivated → idempotent; policy from Q2) in `app/backend/src/test/java/pt/ua/workwheels/organization/account/`.
- [ ] T012 [P] Integration test first: `findBySubject` returns nothing for a deactivated subject; existing session loses roles on the next request (extend `iam/BrowserSessionTest`, bearer case in `SecurityApiTest`).
- [ ] T013 Implement `organization/account/{domain,application,adapter}` and the membership filter.
- [ ] T014 Routes `/api/v1/admin/**` → ADMIN in `iam/SecurityConfiguration.java`; 403/401 matrix test for every new route and role (`SecurityApiTest`).

## Phase 2 — US1 status visibility (P1) (blocked by Q1, Q2)

- [ ] T020 [P] [US1] Cucumber `account-list.feature` (`@REQ_WW-86`): invite → listed as pending; expired invitation not pending.
- [ ] T021 [US1] `GET /api/v1/admin/accounts` in `organization/web/AccountAdminController.java`.
- [ ] T022 [US1] Admin list in `app/frontend/src/pages/Areas.tsx` (status as text); Playwright + axe.

## Phase 3 — US2 deactivation (P1) (blocked by Q2, Q4, Q7; bookings part blocked by WW-30/WW-31/WW-87)

- [ ] T030 [P] [US2] Tests first (RED): deactivation with fake port — active trip refused and nothing changes; future bookings cancelled count; retry cancels nothing more.
- [ ] T031 [P] [US2] Concurrency IT (RED): trip start vs deactivation for the same person, N iterations; never both (needs the real WW-87 operation).
- [ ] T032 [P] [US2] Two-tenant IT: deactivating a person in org A cancels only that person's bookings; org B bookings unchanged; admin never receives booking data.
- [ ] T033 [US2] `AccountAdministration.deactivate` with the lock and port (plan "Deactivation flow").
- [ ] T034 [US2] `AuthentikClient.disableUser` after commit + `idp_disabled_at`; `AuthentikClientTest` (WireMock or existing style); blueprint permission in `app/authentik/blueprints/work-wheels.yaml`.
- [ ] T035 [US2] E2E: deactivate a synthetic user → sign-in refused (`login.spec.ts` style); IdP-down case shows "identity provider pending".
- [ ] T036 [US2] UI: deactivate with confirmation and `ACTIVE_TRIP` message; axe.

## Phase 4 — US4 authorization (P1)

- [ ] T040 [US4] Matrix test: each new route × {no credential, EMPLOYEE, TECHNICIAN, CLIENT_MANAGER, FLEET_MANAGER, ADMIN}; admin-only identity gets 403 on fleet routes (extend existing). Blocked by Q10 for the invitation route.

## Phase 5 — US3 role change (P2) (blocked by Q3, Q8)

- [ ] T050 [P] [US3] Tests first: next request after change on cookie and bearer path (add and remove); ADMIN never granted by this route.
- [ ] T051 [US3] `PUT /api/v1/admin/accounts/{subject}/roles`; Authentik group sync after commit.
- [ ] T052 [US3] Only if Q3 option 1: change `ProvisionedJwtConverter` rule and `doc/content/architecture/authentication.md`; security review. Only if option 2: session registry and invalidation.
- [ ] T053 [US3] UI role change form; axe.

## Phase 6 — US5 duplicate invite (P2) (blocked by Q5)

- [ ] T060 [US5] Tests pinning `IDENTITY_EXISTS` / `INVITATION_PENDING` refusals with no Authentik invitation or mail created (extend `ProvisioningIT`); add `ACCOUNT_DEACTIVATED` only if Q5 approves.

## Phase 7 — US6 platform health (P3) (blocked by Q9 and WW-117)

- [ ] T070 [US6] Admin health page: health status + WW-117 panel; Playwright + axe; "unavailable" never shown as healthy.

## Phase 8 — Polish

- [ ] T080 Update `doc/content/architecture/authentication.md` acceptance table (new rows) and the WW-86 rows in traceability docs (by the owner of those files).
- [ ] T081 Handoff per `qa/handoff-contract.md`; one independent review; human merge.

**Dependencies:** T001–T004 → T010 → T011/T012 → T013 → T014 → phases 2–7. Phase 3 bookings part needs WW-30, WW-31, WW-87 merged. Phase 7 needs WW-117.
