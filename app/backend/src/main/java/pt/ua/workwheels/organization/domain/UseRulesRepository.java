package pt.ua.workwheels.organization.domain;

import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Persistence port of WW-23. Every method runs in the caller's transaction and tenant scope
 * (row-level security on {@code use_rules} and the restriction table). {@code onlyOrganization}
 * repeats the scope as an explicit filter on {@code organization} and {@code department}, whose
 * row-level security arrives later in the stack (WW-22); null means every organization (operator or
 * system scope).
 */
public interface UseRulesRepository {
    record StoredRules(
            UUID organizationId,
            RuleChange.Values values,
            long version,
            Instant updatedAt,
            String updatedBy) {}

    record DepartmentRow(UUID id, UUID organizationId, int quota) {}

    record NamedDepartment(UUID id, String name, boolean isDefault, int quota) {}

    Optional<StoredRules> findRules(UUID organizationId);

    /** The rules row {@code FOR UPDATE}. */
    Optional<StoredRules> lockRules(UUID organizationId);

    /** Inserts the row unless one exists; an existing row is never changed. */
    void insertRulesIfAbsent(UUID organizationId, RuleChange.Values values, Instant at);

    void updateRules(
            UUID organizationId, RuleChange.Values values, long newVersion, Instant at, String by);

    /** The organization's departments, ordered by name (explicit organization filter). */
    java.util.List<NamedDepartment> departmentsOf(UUID organizationId);

    Optional<DepartmentRow> findDepartment(UUID departmentId, UUID onlyOrganization);

    /** The department row {@code FOR UPDATE}. */
    Optional<DepartmentRow> lockDepartment(UUID departmentId, UUID onlyOrganization);

    /** The organization row {@code FOR SHARE}; false when it is unknown or outside the filter. */
    boolean lockOrganizationShared(UUID organizationId, UUID onlyOrganization);

    void updateQuota(UUID departmentId, int quota);

    Set<String> restrictions(UUID departmentId);

    void replaceRestrictions(UUID departmentId, UUID organizationId, Set<String> restricted);
}
