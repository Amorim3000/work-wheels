> Status: Draft for review, not approved. Prepared 2026-12-07.

# Research: WW-22

Engineering findings and proposed choices. Product decisions are not resolved here; they stay in [review-questions.md](review-questions.md). Each item: decision (proposed, pending review), rationale, alternatives.

## R1. Where the code goes

- **Decision (proposed):** stay in the existing `organization` module with its current flat style: a `Departments` JDBC service beside `Organizations`, placement methods beside `JdbcMembershipService`, a new controller in `organization/web`, and one framework-free class `organization/domain/RoleGrantPolicy` for "who may grant which role" (pure function of caller roles and requested roles).
- **Rationale:** the module already uses `JdbcClient` services without domain/application/adapter layers (`Organizations.java`, `JdbcMembershipService.java`); the only real rule worth isolating is the grant policy, which today sits inside `InvitationService.authorize` (`InvitationService.java:194-229`). One policy then serves invitations and placements.
- **Alternatives:** full hexagonal layout as in `fleet` (more files, no rule that needs it yet); extend `ProvisioningController` (mixes provisioning, owned by WW-85/WW-86, with management).

## R2. One department per person

- **Decision (proposed):** keep one row per `(subject, role)`; the placement writes the same `department_id` to every row of the subject in the organization.
- **Rationale:** no schema change, no change to WW-85 code paths; the invariant is local to one method and testable.
- **Alternatives:** split `member` / `member_role` tables (structural invariant, but rewrites provisioning code while WW-85 is In Progress); department only on the `EMPLOYEE` row (matches Spec §3.1 "other roles need not belong to an employee department", but `MeController.primary` shows the department of whichever role comes first, so a manager would see a stale department).

## R3. Duplicate membership guard (AC4)

- **Decision (proposed):** database constraint as the guard (existing PK), plus a declarative `PUT` so a repeated submission is a no-op and returns `200`.
- **Rationale:** a service-side "check then insert" is racy under concurrency; the PK makes the duplicate impossible, `ON CONFLICT DO NOTHING` turns the race into a no-op. A declarative full-state request has no "add twice" operation at all.
- **Alternatives:** service check only (racy); `POST /roles` per role with `409 MEMBERSHIP_EXISTS` (more endpoints, and a retry after a lost response becomes an error).

## R4. Concurrency (ADR 0003)

- Placement: one transaction; `SELECT ... FROM membership WHERE subject = ? AND organization_id = ? FOR UPDATE` first, so two managers placing the same person serialize; last writer wins on department, role rows are diffed under the lock.
- Department creation: the unique constraint decides; the loser gets `409 DEPARTMENT_EXISTS` (catch `DuplicateKeyException`, as `Organizations.createClient` does, `Organizations.java:26-32`).
- Move versus booking: `FOR SHARE` read in booking against `FOR UPDATE` in placement (contract note, to agree with WW-30; Q5). No distributed lock.
- Last client manager (if Q7 says it must be kept): count the organization's client managers under `FOR UPDATE` of their rows in the same transaction.

## R5. Tenant isolation and 404 versus 403

- Today: the vehicle API answers `404 VEHICLE_NOT_FOUND` for another organization's id, with the same body as a missing id (`VehicleService.java:45`, `VehicleApiIT.java:649-653`, `vehicle-contract.md` H14). WW-30's description says "another organization's resources return 404 with no data". WW-85 AC: "refused without revealing that they exist". ADR 0016 itself does not fix a status; it only records the no-existence-leak test in its addendum.
- The provisioning path answers `403` for another organization's department (`InvitationService.java:221-224` via `AccessDeniedException`).
- **Decision (proposed):** `404` with a not-found code for another organization's department or member id (same as missing), `403` only for a missing role. Q9 asks the team to confirm.

## R6. Row-level security on `department` and `membership`

- Finding: adding RLS to `department` alone breaks callers that run without a scope or with no scope for `ADMIN`:
  - `JdbcMembershipService.findBySubject` joins `department` and runs from authentication (`ProvisionedJwtConverter`) before any scope exists, outside a transaction; `departmentName` would read `null` in `/api/v1/me`.
  - `ADMIN` has no scope (`TenantContextFilter.java:61-93`); `Organizations.find` reads the default department via a subquery on `department`, so `InvitationService.operatorTarget` and `clientTarget` for an admin would see no default department and fail (`InvitationService.java:231-257`).
- **Decision (proposed):** wrap identity lookups and the admin provisioning reads in `TenantContext.system(...)` (the pattern of `SystemFleetApi`), then enable RLS on `department`; decide membership RLS together (Q10). This touches code of WW-85/WW-86 areas: coordinate before implementing.

## R7. BR19 test before booking exists

See Q6. Precedent: `vehicle-registration.feature` puts `RESERVED` in place "by writing the row through the repository (test fixture), because booking (US10) ... do[es] not exist yet". Proposed: unit-level rule test plus an integration test against the real WW-30 `booking` table once it is merged; until then the AC3 Xray Test stays blocked by WW-30.

## R8. Frontend

`app/frontend/src/pages/Areas.tsx` `ClientArea` (lines 209-217) holds the client manager page; add a Departments panel and a Members panel there. Playwright specs live in `app/e2e/tests/`; no axe check exists in the repository yet (no match for "axe" in `app/e2e`), so the axe step depends on whoever adds the axe dependency first.
