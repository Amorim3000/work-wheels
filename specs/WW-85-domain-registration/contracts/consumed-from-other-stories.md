> Status: **In implementation** (2026-12-16). PO decisions of 2026-12-14 and 2026-12-16 are applied: [decisions.md](../decisions.md). Go-ahead: the PO's statement recorded there, not a formal review. Independent human review and QA verification: pending.

# Contracts needed from, and given to, other stories

The rows about the domain path (DOMAIN invitations, `email-domains`, the registration worker, WW-85's own migration) are out of scope since 2026-12-14. WW-85 adds no migration.

| Story / owner | What WW-85 needs or gives | Interface (real, with ref) | State |
| --- | --- | --- | --- |
| WW-86 account administration (Francisco, PR #112, #120) | Needs: account row exists for every provisioned subject; `account.status` read at sign-in | `account` V15 (`status`, `email`), `JdbcMembershipService.ensureAccount` stack `:291-296`; new `isDeactivated` ([port](organization-registration-port.md)) | Not agreed |
| WW-86 (account table, V15) | `account` (holds e-mail and status) has no RLS on the stack, unlike `organization`, `department`, `membership`, `invitation` (V16). The registration worker reads `account.email` in system scope; every reader today is system scope or lock-by-subject, so nothing leaks now. Ask WW-86: same policy shape, or a note on why not | V15, V16 | Pending WW-86 owner (Francisco) |
| WW-86 | Gives: the domain path creates the account through the same binding (account first, then membership, V15 FK) | `bind` stack `:170-230` | Same code |
| WW-86 Q16 (owner: WW-85 with WW-86) | Account e-mail shown in the admin list comes from the verified invitation e-mail, refreshed by `recordProfile`; a DOMAIN invitation stores the same verified e-mail | V18, `recordProfile` stack `:312-327` | Proposal A implemented in #112 and approved by the PO (W85-Q14) |
| WW-86 XD-15d / WW86-D01 | Both modes must work: domain registration sets the Authentik attribute `ww_role=EMPLOYEE` in the invitation, so it works under `CLAIMS_AND_MEMBERSHIPS` and `MEMBERSHIPS` | `BusinessRoleAuthority` stack `iam/BusinessRoleAuthority.java` | Pending ADR amendment |
| WW-86 session limit | 8 h absolute age lives in #112 (`browser-session-max-age`); AC6 test belongs to WW-85 | `ProvisionedSessionFilter.tooOld` stack `:69-71` | Confirmed by the PO (W85-Q10) |
| WW-13 client organizations (Francisco) | Allocated domains hang off the organization record; creation endpoint `POST /api/v1/organizations` stays WW-13's. WW-85 adds the `email-domains` sub-resource and the table | `ProvisioningController`, `Organizations.java` | Not agreed |
| WW-22 departments (Francisco, #110) | Default department per client organization (V8); RLS on `organization`, `invitation` (V16); one organization per account and role/kind trigger (V17) | V8, V16, V17 | Existing on stack |
| WW-30/31/87/88 | Inherit the matrix: each new route adds rows (anonymous 401, wrong role 403, cookie without CSRF 403, other organization 404, RLS two-organization test). WW-85 provides the route-coverage test and the matrix template | [test-strategy.md](../test-strategy.md) | Informational |
| WW-30 and WW-87 | Take the `account` row `FOR SHARE` and refuse an inactive account with 409 `ACCOUNT_DEACTIVATED` (that code is 409 today, `DepartmentsExceptionHandler`; XD-17); WW-85 does not implement it | WW-30 `required-api-additions.md` A5 (`AccountGuard.requireActiveShared`) | Owned there |
| Team | ADR 0014 amendment, ADR 0018 status text in `authentication.md`, `po-divergences` row 8 | | W85-Q12 |

Migration order (XD-20): WW-85's migration comes after WW-86 (V15, V18) and WW-22 (V16, V17); its number is the first free one at rebase, V22 on today's composed tree.
