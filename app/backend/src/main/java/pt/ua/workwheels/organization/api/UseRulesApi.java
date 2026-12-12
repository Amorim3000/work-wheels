package pt.ua.workwheels.organization.api;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * WW-23 published contract for booking and search (WW-29, WW-30, WW-31, WW-87;
 * contracts/organization-api-rules-and-quota.md). Every method obeys the caller's tenant scope (ADR
 * 0016): another organization's ids behave as unknown. These methods answer questions; they never
 * refuse a booking (refusal codes stay with WW-30).
 */
public interface UseRulesApi {
    /**
     * Current rules of a client organization. Empty for an unknown organization, a non-client one,
     * one outside the caller's scope, or no scope at all. A rule change that commits after this
     * read does not change the returned object.
     */
    Optional<UseRules> rulesFor(UUID organizationId);

    /**
     * Vehicle-type eligibility (XD-10), fully resolved: the fleet catalogue minus the department's
     * restrictions (deny-list). Fail-closed: a department that does not exist, is outside the
     * caller's scope, or is read without any scope throws {@link DepartmentNotFoundException}; it
     * never yields "every type" because its restriction rows were hidden.
     */
    Set<String> eligibleTypes(UUID departmentId);

    /**
     * Locks the department for a quota decision and returns configured quota, F and the effective
     * quota. Must run inside the caller's transaction ({@code Propagation.MANDATORY}). Locks, in
     * the global order of XD-17: the organization row {@code FOR SHARE}, then the department row
     * {@code FOR UPDATE} (a concurrent booking or quota change in the department waits, ADR 0003).
     * F stays fixed until the caller ends only for writers that take the organization row {@code
     * FOR UPDATE}: today {@code HubCapacity.admitAllocation}. Allocation (WW-13) and deallocation
     * (WW-91) must change F under that lock; neither has a product caller yet, so this is an
     * obligation on those stories, not something WW-23 enforces.
     *
     * <p>Caller rules: do not take the organization row {@code FOR UPDATE} afterwards in the same
     * transaction (no {@code admitAllocation}, hub registration, capacity or rule-capacity change
     * after this: upgrading a shared lock deadlocks against another booking); do not call this
     * while holding a booking, trip, vehicle or hub lock; when locking several departments, lock
     * them in ascending id order. The caller's transaction must not be read-only ({@code FOR SHARE}
     * is refused there). An exception thrown here marks the caller's transaction rollback-only.
     *
     * @throws DepartmentNotFoundException outside the caller's scope or for an unknown id
     */
    DepartmentQuota lockQuota(UUID departmentId);
}
