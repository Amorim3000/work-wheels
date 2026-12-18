# WW-22: concurrency and tenant-isolation test design

Independent test design, 2026-12-11. Derived from `spec.md` (DEC-06..DEC-23, edge cases), `contracts/departments-api.md`, `contracts/organization-api.md`, `data-model.md` and the register (XD-14, XD-16, XD-17). Not derived from any implementation, and nothing here has run. Everything is planned.

## Common technique

All cases run as integration tests against real PostgreSQL (Testcontainers), with the real Flyway migrations, and connect as the application role (`workwheels_app`: `NOSUPERUSER NOBYPASSRLS`, ADR 0016). Every test first checks its precondition: `SELECT rolbypassrls, rolsuper FROM pg_roles WHERE rolname = current_user` returns `false, false`. If it returns anything else, the test fails; it is not skipped.

Two ways to interleave, both used:

1. **Deterministic interleaving (the primary proof).** A test-controlled JDBC connection takes the contended lock first and holds it, for example `BEGIN; SELECT 1 FROM account WHERE subject = :s FOR UPDATE`. The operation under test is then started on its own thread through the real service or HTTP endpoint. The test waits until that operation is blocked: `pg_stat_activity.wait_event_type = 'Lock'` for its backend, polled with a 5 s ceiling, never a sleep. After that the test releases or commits the holder and asserts the outcome. This proves *which* lock serializes the operation, and in which order (XD-17).
2. **Racing at volume (the regression net).** N threads (N = 2 unless stated otherwise) on independent connections and transactions wait on a `CyclicBarrier`, then fire together. **50 repetitions** per case, each starting from a freshly seeded state. Each repetition checks the invariant on persisted rows with SQL, not with service reads. A PostgreSQL deadlock (`40P01`) or serialization failure that escapes as a 5xx fails the test. A `lock_timeout` of 10 s keeps a hang from blocking CI.

The invariants are written as SQL over the persisted rows. They are checked after every repetition, and also after a deliberately failed operation (rollback leaves no partial row).

## Concurrency cases

| Id | Race | Locks expected (XD-17, DEC-17) | Invariant on persisted rows | Technique | Depends on |
| --- | --- | --- | --- | --- | --- |
| C-22-01 | Two identical `PUT /memberships/{paula}` granting `EMPLOYEE` (AC4) | `account(paula) FOR UPDATE → membership` | `SELECT count(*) FROM membership WHERE subject=:paula AND role='EMPLOYEE'` = 1; both answers 200 with the same body; no 5xx (a PK violation must not leak as 500) | Racing ×50; deterministic: holder locks `account(paula)`, both requests block, release, both 200 | WW-86 `account` |
| C-22-02 | Two placements of the same person into Cardiology and Radiology by two client managers of Org A | same | `SELECT count(DISTINCT department_id) FROM membership WHERE subject=:paula AND organization_id=:A` = 1, and the value is one of the two requested; role rows unchanged (`CLIENT_MANAGER`, `EMPLOYEE`, one each) | Racing ×50; deterministic: holder on `account(paula)`, start the Cardiology request, then the Radiology request, release, final department = Radiology (commit order) | WW-86 `account` |
| C-22-03 | Two concurrent `POST /departments` "Cardiology" and "cardiology " in Org A | `organization(A) FOR SHARE` (DEC-20), unique index `(organization_id, lower(name))` | exactly one row with `lower(trim(name))='cardiology'` in Org A; answers are exactly one 201 and one 409 `DEPARTMENT_EXISTS`; never 500 | Racing ×50 | WW-23 migration |
| C-22-04 | Department creation vs a change of F (WW-13 allocation or deallocation) | creation `organization FOR SHARE`, allocation `organization FOR UPDATE` | the new department's quota equals F either before or after the allocation, in commit order; never a value read without the lock | Deterministic: holder takes `organization(A) FOR UPDATE` and changes F; creation blocks; commit; quota = new F | WW-23, WW-13 |
| C-22-05 | **Two managers removing the last two client managers at once.** Org A has Rui and Paula as its only active client managers (both also `EMPLOYEE`). Admin 1 removes `CLIENT_MANAGER` from Rui while Admin 2 removes it from Paula, both through WW-86's `PUT /admin/accounts/{s}/roles` | each request `account(s) → organization(A) FOR UPDATE`; the guard counts active client managers under the organization lock | **Under the DEC-08 proposal (Pending PO approval):** `SELECT count(*) FROM membership m JOIN account a USING (subject) WHERE m.organization_id=:A AND m.role='CLIENT_MANAGER' AND a.status='ACTIVE'` ≥ 1 after every repetition; exactly one 200 and one 409 `LAST_CLIENT_MANAGER`. **Under the official rule (silent):** both may succeed; the test then asserts only atomicity (each account holds either its old or its new role set) | Racing ×100 (the critical case); deterministic: holder on `organization(A) FOR UPDATE`, both requests block after their account lock, release, the second sees count = 1 | DEC-08 approval; WW-86 `account` and endpoint |
| C-22-06 | Same as C-22-05, but one side is a **deactivation** of Rui and the other a role removal from Paula | deactivation `account(rui) → organization(A)`; role change `account(paula) → organization(A)` | same as C-22-05 | Racing ×100 | as C-22-05 |
| C-22-07 | Role removal of `CLIENT_MANAGER` from Paula racing the **grant** of `CLIENT_MANAGER` to Teresa (Org A, by an admin) when Paula is the only one | as above | never a committed state with 0 active client managers once one existed; both may succeed in either order, or the removal gets 409 if it runs first | Racing ×50 | as C-22-05 |
| C-22-08 | **Move vs booking creation** (BR19, AC3). Rui moves João Cardiology → Radiology while João books | placement `account(joao) FOR UPDATE`; booking `account(joao) FOR SHARE → department → vehicle` (DEC-17, contract with WW-30) | for every booking created in the race: `booking.department_id` ∈ {Cardiology, Radiology} and equals the department the membership had at the booking's commit; never NULL; never two bookings for one request; the pre-existing booking keeps Cardiology | Deterministic both ways: (a) holder `FOR SHARE` on the account as the booking would, the move blocks, booking commits first → booking = Cardiology; (b) move holds `FOR UPDATE`, booking blocks, move commits → booking = Radiology. Racing ×50 | WW-30 (and its acceptance of the XD-17 order) |
| C-22-09 | **Deactivation vs booking** for an employee placed by WW-22 (shared account lock) | deactivation `account FOR UPDATE`, booking `account FOR SHARE` | no booking with `created_at` after the deactivation commit for that subject; bookings created before it are cancelled exactly once (`cancelledBookings` total over retries = count of bookings) | Racing ×50 | WW-86, WW-30, WW-31 |
| C-22-10 | `EMPLOYEE` removal (DEC-10) vs trip start | role change `account FOR UPDATE`; trip start `account FOR SHARE → booking → trip` | never "EMPLOYEE removed and trip active on a booking cancelled by that removal"; outcomes allowed: (trip started, removal refused `409 ACTIVE_TRIP`) or (removal done, bookings cancelled, trip refused) | Deterministic both ways; racing ×50 | DEC-10 approval; WW-87 |
| C-22-11 | **Role change vs open session.** Rui removes `EMPLOYEE` from Paula while Paula's browser session sends a stream of `GET /api/v1/demo/employee` | the per-request role resolution reads memberships committed before the request started | every request that *starts* after the role-change commit (by the test's timestamp) gets 403; no request gets 500. Requests in flight at the commit may get either answer | 20 sequential requests on Paula's session, the change committed after request 10 (deterministic barrier) | removal today; addition after DEC-09 |
| C-22-12 | Placement vs WW-86 deactivation of the same member | both `account(marta) FOR UPDATE` | exactly one of: (placement applied, then account deactivated with memberships kept) or (deactivated, then placement `409 ACCOUNT_DEACTIVATED`, memberships unchanged) | Deterministic both ways | WW-86 |
| C-22-13 | Deadlock smoke across the mixed workload | full XD-17 order | 200 mixed operations (placements, role changes, deactivations, bookings) over 3 accounts and 2 departments in random order, 8 threads: no `40P01`, every response is 2xx or a documented 4xx | Racing, 5 runs with fixed random seeds (seed logged) | all of the above |

Not covered here: the quota-slot race (WW-30 / WW-112) and the cancellation rules themselves (WW-31).

## Tenant-isolation cases

Fixture: Org A (Rui `CLIENT_MANAGER`, Marta `EMPLOYEE` in Cardiology, Paula `CLIENT_MANAGER+EMPLOYEE`), Org B (Sofia `CLIENT_MANAGER`, Bruno `EMPLOYEE`, department Oncology), the operator organization (Inês `FLEET_MANAGER`, Carlos `TECHNICIAN`), the platform admin (`ADMIN` only). Every id the tests use for "foreign" also has an "unknown" twin: a fresh random UUID for departments, a fresh random string of the same shape for subjects.

### HTTP matrix (XD-14: 404 for foreign and unknown ids alike, 403 for role)

Each row runs as each caller. "Same as unknown" means the same status and code, and a body equal to the unknown-id answer except for `instance` (ADR 0016).

| Request | Rui (A) | Sofia (B) on A's id | Bruno (B, employee) | Inês (FM) | Carlos (TECH) | Admin | No credentials |
| --- | --- | --- | --- | --- | --- | --- | --- |
| `GET /departments` | 200, A only | 200, B only, no A id | 403 | 403 | 403 | 403 | 401 |
| `POST /departments` `{name, organizationId: A}` | 201 in A | 201 in **B**, A unchanged | 403 | 403 | 403 | 403 | 401 |
| `GET /memberships` | 200, A only | 200, B only | 403 | 403 | 403 | 403 | 401 |
| `GET /memberships/{marta}` | 200 | 404 `MEMBER_NOT_FOUND`, same as unknown | 403, same as unknown | 403 | 403 | 403 | 401 |
| `PUT /memberships/{marta}` with B's department | 404 `DEPARTMENT_NOT_FOUND` | same as unknown subject; Marta unchanged | 403, same as unknown | 403 | 403 | 403 | 401 |
| `PUT /memberships/{bruno}` with A's Cardiology | n/a | 404 `DEPARTMENT_NOT_FOUND`, same as random department id | — | — | — | — | — |
| `PUT /memberships/{marta}` with roles `["CLIENT_MANAGER"]` | 403 `TARGET_NOT_ALLOWED` | **same as unknown subject** (no 403 that would reveal Marta exists) | 403 | 403 | 403 | 403 | 401 |

Mutation checks: after every refused row, a SQL snapshot of `department` and `membership` for Org A (with `app.cross_organization = 'on'` on a separate verification connection) is byte-equal to the snapshot taken before.

Bearer and browser session: the matrix runs once with bearer tokens and once with the browser session, where mutations carry `X-XSRF-TOKEN`. The session run guards against a filter difference between the two paths (ADR 0014/0018).

### Row-level security (FR-014, XD-16), repository level

Run on a connection as `workwheels_app` without BYPASSRLS:

| Scope set before the transaction | Statement | Expected |
| --- | --- | --- |
| `app.organization_id = B` | `SELECT * FROM department`, `membership`, `invitation`, `organization` (no `WHERE`) | no row of Org A; `organization` returns only B |
| `app.organization_id = B` | `UPDATE department SET name = 'x' WHERE id = :cardiologyA` | 0 rows |
| `app.organization_id = B` | `DELETE FROM membership WHERE subject = :marta` | 0 rows |
| `app.organization_id = B` | `INSERT INTO department (id, organization_id, name) VALUES (…, :A, 'Evil')` | SQLSTATE `42501` (policy check) |
| no scope at all | `SELECT count(*)` on each of the four tables | 0 |
| `app.cross_organization = 'on'` (system scope) | same select | all rows (control) |
| scope B set, then changed to A **inside** the same transaction | select | the test records the behaviour; the spec requires the scope to be set before the transaction (XD-16), so a later change must not widen access. Assert: still no Org A rows |

- `membership` rows of `ADMIN` (`organization_id` NULL) are visible only in cross-organization scope. Assert that they are not visible under scope A or B.
- A migration-level check: `pg_class.relrowsecurity` and `relforcerowsecurity` are both true for the four tables (FR-014).
- Regression (FR-014): `ProvisioningIT`, `BrowserSessionTest`, `TenantContextFilterTest`, `TenantIsolationIT`, `/api/v1/me` and invitation acceptance stay green. This is the last Gherkin scenario of `@AC5`.

### Multi-role and operator identities

- **DEC-21 / ADR 0016:** one account belongs to one organization, so no test builds a person who is a client manager of two organizations. Multi-role tests use Paula (`CLIENT_MANAGER+EMPLOYEE`, Org A).
- The spec's edge case "operator role + `CLIENT_MANAGER`" (spec.md:122, test-strategy.md:39) conflicts with DEC-21 (see README finding F-22-01). If the team keeps it, the test is: an identity with `FLEET_MANAGER` and `CLIENT_MANAGER` of Org B gets exactly Sofia's results in the HTTP matrix above (the explicit filter, not the operator scope). Until it is decided, the test is not written.
- `FLEET_MANAGER + ADMIN` (the PR #108 fixture): every route of this story answers 403 `ACCESS_DENIED` (FR-017).

## Frontend / E2E (Playwright, `app/e2e`)

Pages: Departments and Members in the client area (`/app/client`), built on `SectionedArea`/`SectionLink` (DEC-23). Personas are seeded: Rui (Hospital da Ria) and Sofia (Universidade de Aveiro). These checks are planned for when the UI exists. The axe dependency (`@axe-core/playwright`) is not in `app/e2e/package.json` today (see README).

| Id | Check | Oracle |
| --- | --- | --- |
| E-22-01 | Rui creates "Cardiology" from the Departments section | Appears in the list without reload; a duplicate "cardiology " shows the `DEPARTMENT_EXISTS` message next to the field; focus stays on the field |
| E-22-02 | Rui places Marta in Cardiology with the Employee role | The members table shows name and e-mail (never the subject as the label), department and roles. `CLIENT_MANAGER` and other roles appear read-only; only Employee is a control |
| E-22-03 | Deactivated member | Row marked "Deactivated" in text (not colour alone); controls disabled or absent |
| E-22-04 | Sofia | Sees none of Hospital da Ria's departments or members. A direct URL with Marta's subject shows the same "not found" as a random subject |
| E-22-05 | Employee, technician, fleet manager, admin | The client-area sections are not in their navigation; a direct URL shows "Access denied" |
| E-22-06 | Keyboard (PR #108) | After choosing a section in the `SectionedArea` menu, focus moves to the section heading. Tab moves through the create form and table in visual order. Tab out of an open menu closes it |
| E-22-07 | axe (WCAG 2.2 AA) | 0 violations on Departments, on Members, on the placement form with a validation error shown, and with the section menu open |
| E-22-08 | Widths 320, 330, 360, 520 px | Seed a member with a 60-character name and a 64-character e-mail. No horizontal scroll (`document.documentElement.scrollWidth <= innerWidth`), no clipped text in the members table or the form, all controls reachable |
| E-22-09 | Profile refresh (DEC-22) | After Rui removes Paula's Employee role, Paula's open tab re-reads `/me` on window focus, and the employee area disappears from her navigation without a new sign-in |
| E-22-10 | Multi-role `FLEET_MANAGER+ADMIN` at desktop and 360 px | No client-area section is offered; direct URL shows "Access denied" |
