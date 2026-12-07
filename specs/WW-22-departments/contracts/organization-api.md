> Status: Draft for review, not approved. Prepared 2026-12-07.

# Contract (owned by WW-22): `organization.api` departments, placement and BR19

Proposed, pending review. In-process Java contract in `pt.ua.workwheels.organization.api` (ADR 0001: other modules use only this package; enforced by `ArchitectureTest`). Consumers: WW-23, WW-24, WW-30, billing. Consumers cite this file; they do not redefine it.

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
/** The department a booking made now by this subject is attributed to (BR19). Empty when the subject may not book. */
Optional<UUID> bookingDepartmentOf(String subject);
```

Which membership answers `bookingDepartmentOf` depends on Q4 (proposal: the `EMPLOYEE` membership; every row of a subject carries the same department, so the answer is unambiguous).

WW-23 owns the quota and its lockable row. If WW-23 stores the quota on the `department` row, the department row is the lock target of ADR 0003; this contract does not decide that.

## 2. BR19 snapshot rule (contract note for WW-30; booking design stays with WW-30)

What booking must store, nothing more:

1. Each booking stores `department_id` (NOT NULL, foreign key to `department`) **at the moment it is accepted**, taken from `bookingDepartmentOf(subject)` inside the booking transaction.
2. Quota counting (BR2) groups by the booking's stored `department_id`, never by joining the booker's current membership.
3. Charges (deposit, overtime; ADR 0007/0009) are attributed to the booking's stored department, not the booker's department at charge time. ADR 0007 says "the user's department"; BR19 and Spec §3.1 make it the booking's original department. Inconsistency reported in review-questions.md.
4. Nothing re-attributes a booking when a membership changes. WW-22 never updates or deletes booking rows and offers no department deletion, so the foreign key stays valid.
5. Usage reports (WW-24) read the stored department.

### Ordering between a move and a concurrent booking

Proposed, to agree with the WW-30 owner: `bookingDepartmentOf` reads the subject's membership rows with `FOR SHARE` inside the booking transaction; the placement `PUT` locks the same rows `FOR UPDATE`. A booking then commits wholly before the move (old department) or wholly after it (new department), never with a department read before a move that commits first. Alternative: accept the race (a booking racing a move may land on the old department); this is cheaper but makes "new bookings use the new department" true only after the move commits. See Q5.

## 3. Tenant scope

All queries run in the caller's scope (`TenantContext`). Identity lookups made before a scope exists (authentication, `ProvisionedJwtConverter`, `TenantContextFilter`) must state an explicit system scope if department or membership gains row-level security (Q10).
