> Status: **In implementation** (2026-12-16). PO decisions of 2026-12-14 and 2026-12-16 are applied: [decisions.md](../decisions.md). Go-ahead: the PO's statement recorded there, not a formal review. Independent human review and QA verification: pending.

# Contract: inter-module Java ports (Proposed and existing)

## 1. `MembershipService.isDeactivated(String subject)` (built in WW-85, owner module `organization`, consumer `iam`)

| Item | Value |
| --- | --- |
| Interface | `organization.api.MembershipService` (existing; stack `MembershipService.java:7-80`) |
| New method | `boolean isDeactivated(String subject);` (abstract — **never** `default boolean ... { return false; }`, which fails open on unimplemented stubs/mocks; if a stacked transition forces a default, throw `UnsupportedOperationException`) |
| Semantics | true only when an `account` row exists for the subject with status DEACTIVATED. False for an unknown subject (an invited person not yet bound is not deactivated) |
| Implementation | `JdbcMembershipService` in system scope, one read of `account.status` (same `inSystemScope` helper as `findBySubject`, stack `:75-93`) |
| Transaction | its own (system scope never joins a running transaction, `:87-93`) |
| Locks | none (read) |
| Failure | exception propagates: sign-in fails closed (no session) |
| Approval | W85-Q9 option B (PO, 2026-12-14). Developer contract with WW-86 (Francisco): covered by the PO's statement in [decisions.md](../decisions.md), to confirm in the PR review. WW-86's contract table already says "sign-in refusal for disabled identities stays WW-85's" |
| Contract tests | active account false; deactivated true; unknown false; deactivated with sync PENDING true |

Why a new method: `findBySubject` returns an empty list both for "never provisioned" and for "deactivated" (stack `:28`), and an invited person has no membership at the callback, so the handler cannot tell them apart.

## 2. `organization.api.RegistrationDomains` (**out of scope**, PO 2026-12-14: not built)

Not published in `api` unless another module needs it. Kept package-private in `organization.application` to avoid creating a contract nobody consumes. If WW-13 needs to read domains for the organization view, publish `List<String> domainsOf(UUID organizationId)` then.

## 3. Existing ports reused unchanged

| Port | Ref | Use |
| --- | --- | --- |
| `MembershipService.bindInvitation` | stack `JdbcMembershipService.java:164-230` | binds a DOMAIN invitation exactly like an INVITATION one (role and e-mail match, one UPDATE, idempotent for the same subject) |
| `MembershipService.recordProfile` | stack `:312-327` | stores name and e-mail of the verified sign-in (Q16) |
| `AuthentikClient.userExists / createInvitation / deleteInvitation(Named)` | main `AuthentikClient.java:116, 43, 75, 94` | existence check and Authentik side |
| `Organizations.find`, `.departmentBelongsTo` | `Organizations.java` | default department of the allocating organization |

## 4. Not duplicated

Account status, deactivation, role change: WW-86 (`AccountAdministration`). Memberships and departments: WW-22 (`MembershipAdministration`, `Departments`). Booking guards (`PersonBookingsPort`): WW-22/86/30/31/87.
