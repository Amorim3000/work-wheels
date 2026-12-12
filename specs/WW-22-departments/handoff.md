# Handoff: WW-22 — Departments and employees

Author handoff following [qa/handoff-contract.md](../../qa/handoff-contract.md). Facts only. The independent review and QA verification stay **pending**; nothing here is an approval.

## Process deviation (recorded, not resolved)

The spec, plan and tasks are still **not approved** (QA Manual §2.3). On 2026-12-11 the person responsible for the implementation authorized the agent to implement WW-22 on this branch before that approval, with PR #110 carrying spec, plan, code, tests and evidence together and staying a draft. That authorization is **not** an independent approval and does **not** waive the QA Manual. The QA Manual was not edited. Pending:

- independent approval of the spec and plan (§2.3), by someone other than the author;
- QA's per-criterion Xray Tests (every scenario keeps `@TEST_pending`);
- the PO decisions listed under "Open decisions".

## 1. Input and scope

- **Jira key / branch / PR:** WW-22 / `WW-22-departments` / #110 (draft). Head SHA: see the PR; the commits are listed there.
- **Stack** (merge commits, no cherry-picks): `main ← WW-105-hubs (#109) ← WW-23-rules-of-use (#111) ← WW-86-account-foundation (#120) ← WW-22-departments (#110)`. #110 shows only WW-22's own diff against #120.
- **Input read:** `specs/WW-22-departments/` (spec, plan, research, contracts, data model, test strategy, independent test design of 2026-12-11), the I4 cross-story decisions (XD-08, XD-14 … XD-20), ADR 0014 and 0016.
- **Author / agent:** Claude Code (Opus 5.5), under the implementation owner's direction.
- **Changed scope:**
  - Migration **V16** (was V15 until the WW-23 renumbering of 2026-12-12; row-level security on `organization`, `department`, `membership`, `invitation`, and department names unique ignoring case).
  - Bounded system scope where no tenant is known yet: identity lookup by subject, invitation binding, admin provisioning, the admin's client list, admin invitations, the dev seed, and the revocation of an expired invitation for one address.
  - `organization.api`: `DepartmentRef`, `DepartmentQuery`, `PersonBookingsPort`, `MembershipService.bookingDepartmentOf`.
  - `MembershipPolicy` (shared with WW-86), `Departments`, and `MembershipAdministration`, the role-change service shared with WW-86, including the last-client-manager guard.
  - REST `/api/v1/departments` and `/api/v1/memberships`, Problem Details and OpenAPI.
  - Departments and Members panels in the client area.
  - Cucumber feature, integration tests and a Playwright journey.
- **Deliberately left out:**
  - WW-23's quota endpoint and rules; WW-86's account administration, deactivation and profile.
  - Every booking effect (WW-30, WW-31, WW-87). No booking is faked, and there is no production no-op that pretends to cancel bookings or check trips.
  - Local memberships as the role authority (DEC-09, ADR amendment pending).
  - Axe accessibility checks.
  - `SectionedArea`, which is not on this base.

## 2. Verification (run locally on 2026-12-11)

- `make verify` (lint, backend unit and integration with the JaCoCo gate, frontend, simulator, scripts, strict docs): see "Final run" below. An earlier run at `a57b512` passed (687 backend tests, 0 failures, 11 skipped `@wip` scenarios) **but missed a regression** that `make e2e` then caught (below).
- `make e2e` on the isolated stack (project `ww22-e2e`, port offset 30) at `4bb1571`: **53 passed, 3 failed**. All three were `GET /api/v1/organizations` returning nothing to fleet and client managers under the new RLS. Fixed in `194c422` with tests that failed first.
- **Negative controls:**
  - With the RLS block removed from V16 (then V15), 11 of the first 12 `OrganizationTenantIsolationIT` tests fail. The 12th is the identity lookup, which must work without a scope.
  - With the system scope removed from `listClients`, its test fails.
  - V16's case-duplicate guard refuses explicitly, and the tables stay without RLS (`FlywayUpgradeIT`).
- **RED before GREEN, recorded:** the organization list over HTTP (`[]`) and the expired foreign invitation (`INVITATION_PENDING`) both failed before `194c422`. `MembershipPolicyTest`, the OpenAPI test and the BR19 checks were written before the code, but their failing runs were **not** recorded.
- **Acceptance:** 70 WW-22 scenarios run (175 in the whole suite, 0 skipped).

### Final run

At `194c422` (2026-12-11, after the fixes):

| Command | Result |
|---|---|
| `make verify` (with `MAVEN_ARGS=-Dmaven.repo.local=…`, because `~/.m2` has root-owned folders on this machine) | **PASS**: 691 backend tests, 0 failures, 11 skipped (the `@wip` scenarios, since removed: see below); lint, frontend, simulator, scripts and strict docs pass |
| `make e2e PORT_OFFSET=30 BASE_PROJECT=ww22` | **PASS**: 56/56, including both WW-22 tests and the three that failed before the fix; stack removed afterwards |
| CI on PR #110 | **green at `6021e99`** (backend, Cucumber, JaCoCo, SonarQube/SonarCloud gates, Playwright on the real stack). Before that it failed twice, and both causes were fixed without touching the gate: (1) the 11 skipped `@wip` items (they now stay in the test design); (2) SonarCloud rated reliability on new code C for a second `@BeforeEach` added to `ProvisioningIT` (merged into the existing one; the concurrency test pools were also moved to try-with-resources). One PR run also had `session.spec.ts` (not touched by WW-22) time out on a `fill`; the push run of the same commit and the following runs passed it, so it is recorded as an unexplained intermittent failure, not fixed |

## 3. Evidence, risks and decisions

### Engineering decisions taken during implementation (for the reviewer to confirm or reject)

- **One migration (V16, was V15)** for RLS and the case-insensitive name index, instead of two. It refuses with a clear message when names differ only by case, rather than failing on an index error.
- **`LAST_CLIENT_MANAGER` takes precedence over `LAST_ROLE`** when both apply (gap F-22-05 of the test design).
- **Q14 is implemented as the plan's provisional rule (409 `LAST_ROLE`).** The test design's oracle asserts the official rule (200, no role left), so that scenario stays in the test design, not executed, until the PO answers. This is a real disagreement between plan and test design, not a passing test.
- **Removing `EMPLOYEE` calls `PersonBookingsPort` only when an implementation exists.** Today none can, because no booking exists. `ArchitectureTest` fails as soon as classes under `pt.ua.workwheels.booking` appear without an implementation. Alternative not taken: fail closed, which would make removing `EMPLOYEE` impossible before WW-30.
- **Dependent scenarios are not in the executable feature.** The CI gate refuses skipped tests ("a disabled test is not a passing test"), so the 11 scenarios or rows that cannot run yet stay only in the test design, and the feature header lists them. A first attempt tagged them `@wip` and restored the `@wip` filter; CI failed on the 11 skipped items, so that was reverted. The gate was not changed. Note for the team: the QA Manual's acceptance row still says `@wip` scenarios are "reported skipped", which this gate does not accept.
- **Acceptance subjects with the `db-` prefix** are resolved by the real JDBC membership service (test configuration). Authentik and the mail sender are doubles at that boundary.
- **The member list falls back to the subject** when an account has no profile name. Nothing fills the account profile yet; WW-86 or provisioning has to.

### Independent reviews (AI, 2026-12-11; human review pending)

| Reviewer | Finding | Disposition |
|---|---|---|
| Review subagent (read-only) | `GET /organizations` empty for FM/CM under RLS (blocking) | **true**; confirmed by `make e2e`; fixed in `194c422` with a failing-first test |
| Review subagent | An expired invitation of another organization blocks the address | **true**; fixed in `194c422` with a failing-first test |
| Review subagent | Foreign account locked before the organization check | **true**; fixed (no lock before the membership check) |
| Review subagent | Last-CM guard runs unlocked if the organization row is invisible | **true**; now fails closed |
| Review subagent | A client manager in two organizations gets 500 on create | **accepted residual**: one organization per account (DEC-11); not reachable through invitations |
| Review subagent | ADMIN who also holds CLIENT_MANAGER: an FM invitation fails | **accepted residual**: no such account can be provisioned today; for WW-86 to confirm |
| Review subagent | `ON CONFLICT DO NOTHING` silent if the role is held in another organization | **accepted residual**: same reason (one organization per account) |
| Review subagent | The guard only looks at the `booking` package prefix | **accepted residual**; recorded for WW-30 |
| Codex CLI (`codex review --base origin/WW-86-account-foundation`) | `EnumSet.copyOf` on an empty role list throws | **false positive**: `requested` is always an `EnumSet` (`noneOf` when empty); the empty-roles path is covered and passes. Codex missed both RLS regressions (**false negative**) |

### Known limits and open items

- **AC3 (BR19) is not verified.** Bookings don't exist, so only "a move writes membership rows only" (whole-database comparison) and `bookingDepartmentOf` are tested. The booking scenarios stay in the test design until WW-30.
- **DEC-10 effects of removing `EMPLOYEE`** (cancel bookings, refuse during a trip) are untested and blocked by WW-30, WW-31 and WW-87.
- **The Cucumber "browser session" steps send a bearer token**, because that suite cannot sign in to Authentik. The real session chain is tested in `DepartmentsApiIT`.
- **The concurrent create-versus-allocation race (T013a) is not tested**, because WW-13's allocation does not exist.
- **No axe check:** `@axe-core/playwright` is not a dependency, and that is the team's decision.
- **T002/T003 were not agreed with a person.** The lock order, the shared codes and the account fields used are as implemented here, to be confirmed by the WW-86 and WW-30 developers.

### Open decisions (owner)

- **PO:**
  - XD-15a / DEC-08 (last client manager);
  - XD-15c / DEC-10 (booking effects of removing `EMPLOYEE`);
  - Q14 (removing the only role).
- **Team:** the DEC-09 ADR amendment (local memberships as role authority); axe; this process deviation.

### AI assistance

Claude Code (Opus 5.5) wrote the code, tests and this handoff, under the implementation owner's direction. Independent checks so far are AI-only:

- one review subagent with no write access, whose findings are all listed above;
- Codex CLI, one review.

A human review is still required before merge.

## 5. Follow-up fixes from the WW-86 session (2026-12-12)

Requested by the implementation owner when WW-86 started; each with a regression test that failed first (evidence kept with the WW-86 handoff).

- **An account holding ADMIN could be changed by the shared service.** `MembershipPolicy.mayChange` sees the actor's roles, not the target's; an ADMIN or FLEET_MANAGER could change the rows of a FLEET_MANAGER + ADMIN account. The service now refuses any target holding ADMIN with `403 TARGET_NOT_ALLOWED` (contract: "a target outside the actor's authority"). Because the ADMIN row has no organization and a client scope cannot see it, the account carries `holds_admin` (kept by a trigger, V17).
- **One organization per account was not enforced, and `ON CONFLICT DO NOTHING` could hide it.** V17 adds `account.organization_id` (set by the first membership, never changed) and a composite foreign key `membership (subject, organization_id) → account (subject, organization_id)`: a membership in another organization is refused by the database, whatever the writer. The service no longer uses `ON CONFLICT DO NOTHING`; it inserts only the roles the person does not hold, so a conflict fails the change instead of reporting success.
- **Roles in the wrong kind of organization.** An ADMIN could have set FLEET_MANAGER on a client employee (the row would have landed in the client organization). The service refuses roles that do not fit the organization kind (`403 TARGET_NOT_ALLOWED`); V17's trigger refuses operator roles outside the operator organization, client roles outside a client one, an organization on ADMIN, and ADMIN on a client account.
- **Multi-role actors** (FLEET_MANAGER + ADMIN): tested; the actor gets the union of its rows and nothing more.
- **DEC-20** ("a new department starts with quota = F") now runs in `departments.feature` through WW-23's quota endpoint.
- V17 refuses to run, with an explicit message and no change, if existing data already breaks one of these rules (`FlywayUpgradeIT`).
- Merge fix: the WW-23 seed regression test uses the application connection here, not the verification connection (which is outside the transaction).

## 4. Sign-off

- **Author handoff:** completed on 2026-12-11 (head SHA in PR #110).
- **Independent review / QA verification:** pending.
