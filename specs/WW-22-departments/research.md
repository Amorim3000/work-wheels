> Status: Draft — review consolidated 2026-12-07; not approved. Pending: XD-15, XD-08, Q14.

# Research: WW-22

Engineering findings and choices after the review consolidation of 2026-12-07. Product decisions live in [spec.md](spec.md#decisions) (DEC-nn) and their history in [review-questions.md](review-questions.md). Cross-cutting items reference the register (XD-08, XD-10, XD-14, XD-15, XD-16, XD-17, XD-20). Each item: decision, provenance, rationale, alternatives.

## R1. Where the code goes

- **Decision (Engineering recommendation):** stay in the existing `organization` module with its current flat style: a `Departments` JDBC service beside `Organizations`, placement and the shared role-change method beside `JdbcMembershipService`, a new controller in `organization/web`, and one framework-free class `organization/domain/MembershipPolicy` for "which actor may manage which role" (XD-15 matrix, shared with WW-86 and invitations).
- **Rationale:** the module already uses `JdbcClient` services without domain/application/adapter layers (`Organizations.java`, `JdbcMembershipService.java`); the only real rule worth isolating is the grant policy, which today sits inside `InvitationService.authorize` (`InvitationService.java:194-229`). One policy then serves invitations, WW-22 placements and WW-86 role administration (XD-15).
- **Alternatives:** full hexagonal layout as in `fleet` (more files, no rule that needs it yet); extend `ProvisioningController` (mixes provisioning, owned by WW-85/WW-86, with management).

## R2. One department per person

- **Decision (Engineering recommendation, DEC-11):** keep one row per `(subject, role)`; the placement writes the same `department_id` to every row of the subject in the organization. The department for a new booking is the affiliation of a subject holding `EMPLOYEE` (booking is an `EMPLOYEE` permission, ADR 0014).
- **Rationale:** no schema change, no change to WW-85 code paths; the invariant is local to one method and testable.
- **Alternatives:** split `member` / `member_role` tables (structural invariant, but rewrites provisioning code while WW-85 is In Progress); department only on the `EMPLOYEE` row (matches Spec §3.1 "other roles need not belong to an employee department", but `MeController.primary` shows the department of whichever role comes first, so a manager would see a stale department).

## R3. Duplicate membership guard (AC4)

- **Decision (Engineering recommendation, DEC-12):** database constraint as the guard (existing PK, kept also after WW-86 adds the `account` entity), plus a declarative `PUT` so a repeated submission is a no-op and returns `200`.
- **Rationale:** a service-side "check then insert" is racy under concurrency; the PK makes the duplicate impossible, `ON CONFLICT DO NOTHING` turns the race into a no-op. A declarative full-state request has no "add twice" operation at all.
- **Alternatives:** service check only (racy); `POST /roles` per role with `409 MEMBERSHIP_EXISTS` (more endpoints, and a retry after a lost response becomes an error).

## R4. Concurrency (ADR 0003)

Provenance: Engineering recommendation; Developer contract with WW-30 and WW-86 (XD-17 global order `account → membership → organization → department → ticket → booking → trip → vehicle → hub`).

- Placement and role change: one transaction; lock the person's `account` row `FOR UPDATE` first (WW-86 entity), then the membership rows. Locking only membership rows is not enough, because a role change adds or removes those rows. Last writer wins on department; role rows are diffed under the lock.
- Department creation: lock the organization row `FOR SHARE`, read F through WW-23's initial-quota rule, insert with quota = F (DEC-20); the share lock serializes against WW-13 allocation changes, which update the organization row first. The unique constraint decides duplicates; the loser gets `409 DEPARTMENT_EXISTS` (catch `DuplicateKeyException`, as `Organizations.createClient` does, `Organizations.java:26-32`).
- Move versus booking: WW-30 takes the `account` row `FOR SHARE` before reading the affiliation; placement holds it `FOR UPDATE`. The booking is attributed wholly to the old or the new department. No distributed lock.
- Last client manager (DEC-08, Pending PO approval): after the account lock, lock the organization row `FOR UPDATE` (`account → organization`) and count the active client managers in the same transaction. The organization row serializes two concurrent removals of the last two managers; locking the managers' membership rows would not, because each operation locks a different row.

## R5. Tenant isolation and 404 versus 403

- Today: the vehicle API answers `404 VEHICLE_NOT_FOUND` for another organization's id, with the same body as a missing id (`VehicleService.java:45`, `VehicleApiIT.java:649-653`, `vehicle-contract.md` H14). WW-30's description says "another organization's resources return 404 with no data". WW-85 AC: "refused without revealing that they exist". ADR 0016 itself does not fix a status; it only records the no-existence-leak test in its addendum.
- The provisioning path answers `403` for another organization's department (`InvitationService.java:221-224` via `AccessDeniedException`).
- **Decision (Engineering recommendation, XD-14):** `404` with a not-found code for another organization's department or member id (same as missing), `403` only for a missing role, `409` for state-dependent refusals, `422 VALIDATION_FAILED` only for invalid input.

## R6. Row-level security on `organization`, `department`, `membership`, `invitation`

- Finding: adding RLS to `department` alone breaks callers that run without a scope or with no scope for `ADMIN`:
  - `JdbcMembershipService.findBySubject` joins `department` and runs from authentication (`ProvisionedJwtConverter`) before any scope exists, outside a transaction; `departmentName` would read `null` in `/api/v1/me`.
  - `ADMIN` has no scope (`TenantContextFilter.java:61-93`); `Organizations.find` reads the default department via a subquery on `department`, so `InvitationService.operatorTarget` and `clientTarget` for an admin would see no default department and fail (`InvitationService.java:231-257`).
- **Decision (Engineering recommendation, XD-16):** enable RLS (ENABLE + FORCE + policy shaped as V7) on all four tables in one migration named by purpose (number taken at rebase). Membership rows of `ADMIN` (no organization) are visible only in cross-organization scope. The identity lookups that must run before the tenant is known (authentication membership lookup, `TenantContextFilter`, admin provisioning reads) use a bounded, transactional `TenantContext.system(...)` call, each listed and justified; it is never used inside a running transaction or as a substitute for authorization. WW-22 coordinates this for WW-23 and WW-24. Touches WW-85/WW-86 code: Developer contract with their owners.
- **Bounded system-scope reads (XD-16; coordinator decision 2026-12-07; the same list is in WW-22 research R6 and WW-86 research R4).** `ADMIN` has no tenant scope, so once `organization`, `department`, `membership` and `invitation` have RLS these reads would see nothing. Each is a bounded, read-only `TenantContext.system(...)` read, opened after the route and role check and before any transaction; never inside a running transaction and never instead of authorization. Exactly these four:
  1. WW-86 platform-wide account and invitation list (`GET /api/v1/admin/accounts`, ADMIN).
  2. Target lookup for an ADMIN or FLEET_MANAGER role change (`PUT /api/v1/admin/accounts/{subject}/roles`): the target's account status, memberships and client organization. The write transaction then runs under the target's organization scope.
  3. ADMIN `GET /api/v1/organizations` (`iam/SecurityConfiguration.java:136`).
  4. Target lookup for account deactivation (WW-86, ADMIN): the target's account status, memberships and client organization, read before the scoped transaction (added by the coordinator, 2026-12-07).
  
  Separately, the identity lookups that run before any role or tenant is known (authentication membership lookup in `ProvisionedJwtConverter`, `TenantContextFilter` scope resolution, invitation binding and ADMIN provisioning reads) use the same bounded system scope. WW-22's regression IT (WW-22 T006) covers all of them.
- A person holding an operator role and `CLIENT_MANAGER` gets cross-organization scope from `TenantContextFilter`; RLS then does not limit him, so the client-manager operations must keep the explicit organization filter.

## R7. BR19 test before booking exists

Decision (Reviewer decision, Q6 outcome): unit-level rule test now, plus an integration test against the real WW-30 implementation once it is merged. No test-only booking table. Until then the AC3 Xray Test stays blocked by WW-30 and AC3 is not declared verified.

## R8. Frontend

`app/frontend/src/pages/Areas.tsx` `ClientArea` (lines 209-217) holds the client manager page; add a Departments panel and a Members panel there. Playwright specs live in `app/e2e/tests/`; no axe check exists in the repository yet (no match for "axe" in `app/e2e`), so the axe step depends on whoever adds the axe dependency first.

## R9. Role authority on every request (DEC-09, XD-15)

- Finding: `ProvisionedJwtConverter.authorities` keeps only the roles that are both in the Authentik claims and in local memberships; `ProvisionedSessionFilter` reruns it per request with the session's original ID-token claims. Removing a role locally takes effect on the next request; adding one does not, until the claims change.
- Decision (Reviewer decision, = WW86-D01): local memberships become the authority for business roles, on every request, for sessions and bearer tokens; Authentik keeps identity, credentials and tokens; `ADMIN` keeps its explicit Authentik-group assignment and the local account state; a deactivated account is checked before any provisioning or authority mapping.
- Needs an ADR 0014/0018 amendment or a new ADR (team decision) and coordination with WW-85 and WW-86 before code changes.

## R10. BR19 attribution (XD-08)

- Each booking stores `department_id` at acceptance (WW-30). A transfer never deletes, cancels or re-attributes bookings, never moves their quota usage, never changes charge attribution. New bookings use the current affiliation. WW-24 reads current and historical usage by the stored department; billing attributes charges the same way.
- Responsibilities: WW-22 current affiliation; WW-23 quotas and rules; WW-30 stores the booking's department; WW-24 usage per department; WW-31 cancellation releases the original department's quota; billing attributes charges to the original department.
- No transfer-history table.
- Contradiction recorded: Appendix B historical item 7 and the old US02/WW-37 text describe recalculating or transferring quota; the BR19 catalogue and §3.1 prevail. Wording fix proposed to the PO (Pending PO approval).
