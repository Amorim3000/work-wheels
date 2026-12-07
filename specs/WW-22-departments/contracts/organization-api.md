> Status: Draft — review consolidated 2026-12-07; not approved. Pending: XD-17 agreement with WW-30 and WW-86.

# Contract (owned by WW-22): `organization.api` departments, placement and BR19

Owner: WW-22. In-process Java contract in `pt.ua.workwheels.organization.api` (ADR 0001: other modules use only this package; enforced by `ArchitectureTest`). Consumers: WW-23, WW-24, WW-30, billing. Consumers cite this file; they do not redefine it.

## 1. Types and queries

```java
// organization.api
public record DepartmentRef(UUID id, UUID organizationId, String name, boolean isDefault) {}

public interface DepartmentQuery {
    /** Departments of one organization, ordered by name. Runs in the caller's tenant scope. */
    List<DepartmentRef> departmentsOf(UUID organizationId);
    Optional<DepartmentRef> find(UUID departmentId);
}

// added to the existing MembershipService (organization/api/MembershipService.java)
/** The department a booking accepted now for this subject is attributed to (BR19). Empty when the subject has no EMPLOYEE role. */
Optional<UUID> bookingDepartmentOf(String subject);
```

`bookingDepartmentOf` answers from the subject's `EMPLOYEE` membership; every row of a subject in the organization carries the same department (DEC-11), so the answer is unambiguous.

Shared role-change service (Developer contract with WW-86, XD-15), built by WW-22: one method used by WW-22 placement, WW-86 role administration and invitations, applying `MembershipPolicy`, the last-manager guard (DEC-08), the deactivated-target refusal (DEC-19) and the `EMPLOYEE`-removal effects (DEC-10). WW-86 deactivation calls the same last-manager guard. Refusal codes: [departments-api.md](departments-api.md#shared-role-operation-refusal-codes-defined-once-here-ww-86-cites-this).

WW-23 owns the quota and its lockable row. If WW-23 stores the quota on the `department` row, the department row is the lock target of ADR 0003; this contract does not decide that.

## 2. BR19 rule (Official requirement, XD-08; Developer contract with WW-30, Afonso Amorim as WW-30 developer)

What booking must store, nothing more:

1. Each booking stores `department_id` (NOT NULL, foreign key to `department`) **at the moment it is accepted**, taken from `bookingDepartmentOf(subject)` inside the booking transaction. It is part of the accepted-conditions snapshot (XD-09).
2. Quota counting (BR2) groups by the booking's stored `department_id`, never by joining the booker's current membership.
3. Charges (deposit, overtime; ADR 0007/0009) are attributed to the booking's stored department, not the booker's department at charge time. ADR 0007 says "the user's department"; BR19 and Spec §3.1 make it the booking's original department. Inconsistency reported in review-questions.md.
4. Nothing re-attributes a booking when a membership changes. WW-22 never updates or deletes booking rows and offers no department deletion, so the foreign key stays valid.
5. Usage reports (WW-24), current and historical, read the stored department.
6. Cancellation (WW-31) releases the quota of the stored department.
7. No transfer-history table is needed for BR19.

### Ordering between a move and a concurrent booking

Global lock order XD-17 (Engineering recommendation, to agree with the WW-30 owner): booking creation takes the subject's `account` row `FOR SHARE` before calling `bookingDepartmentOf`, then `department`, then `vehicle`; placement and role changes hold the same `account` row `FOR UPDATE`. A booking then commits wholly before the move (old department) or wholly after it (new department). The `account` row is WW-86's entity; until it exists this ordering cannot be implemented. Deadlock freedom is not claimed; concurrency tests check it.

## 3. Tenant scope

All queries run in the caller's scope (`TenantContext`), set before the transaction starts. `organization`, `department`, `membership` and `invitation` get RLS (XD-16). Identity lookups made before a scope exists (authentication, `ProvisionedJwtConverter`, `TenantContextFilter`) and the three admin reads use a bounded system scope, listed one by one in research R6; never a substitute for authorization.
