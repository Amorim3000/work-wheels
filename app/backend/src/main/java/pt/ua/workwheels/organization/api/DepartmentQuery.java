package pt.ua.workwheels.organization.api;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * WW-22 read contract for other modules (WW-23, WW-24, WW-30, billing). Runs in the caller's tenant
 * scope: under a client scope another organization's departments do not exist.
 */
public interface DepartmentQuery {
    /** Departments of one organization, ordered by name. */
    List<DepartmentRef> departmentsOf(UUID organizationId);

    Optional<DepartmentRef> find(UUID departmentId);
}
