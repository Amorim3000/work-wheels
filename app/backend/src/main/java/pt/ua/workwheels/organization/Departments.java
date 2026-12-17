package pt.ua.workwheels.organization;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pt.ua.workwheels.organization.api.DepartmentQuery;
import pt.ua.workwheels.organization.api.DepartmentQuotaRule;
import pt.ua.workwheels.organization.api.DepartmentRef;
import pt.ua.workwheels.organization.api.HubOccupancy;
import pt.ua.workwheels.organization.domain.DepartmentName;
import pt.ua.workwheels.organization.domain.MembershipRefusal;
import pt.ua.workwheels.organization.domain.MembershipRefusal.Code;

/**
 * WW-22 departments (FR-001..FR-003, FR-022). Every query carries the organization explicitly on
 * top of row-level security (DEC-06: role gate, explicit filter, RLS).
 */
@Service
public class Departments implements DepartmentQuery {
    private static final String COLUMNS = "id, organization_id, name, is_default";
    private final JdbcClient jdbc;
    private final HubOccupancy occupancy;

    Departments(JdbcClient jdbc, HubOccupancy occupancy) {
        this.jdbc = jdbc;
        this.occupancy = occupancy;
    }

    /**
     * DEC-20 (Developer contract with WW-23): lock the organization row FOR SHARE, read F under it
     * (WW-13's allocation takes the row FOR UPDATE), insert with WW-23's initial quota = F. The
     * unique index on (organization_id, lower(name)) decides concurrent duplicates.
     */
    @Transactional
    public DepartmentRef create(UUID organizationId, String rawName) {
        String name =
                DepartmentName.normalize(rawName)
                        .orElseThrow(() ->
                                new MembershipRefusal(
                                        Code.VALIDATION_FAILED,
                                        "name must hold 1 to 120 characters",
                                        "name"));
        boolean locked =
                jdbc.sql("SELECT id FROM organization WHERE id = ? FOR SHARE")
                        .param(organizationId)
                        .query(UUID.class)
                        .optional()
                        .isPresent();
        if (!locked) {
            throw new IllegalStateException(
                    "The caller's organization is not visible in its scope");
        }
        int quota = DepartmentQuotaRule.initialQuota(occupancy.vehiclesAllocatedTo(organizationId));
        UUID id = UUID.randomUUID();
        try {
            jdbc.sql(
                            "INSERT INTO department (id, organization_id, name, is_default, quota) VALUES (?, ?, ?, false, ?)")
                    .params(id, organizationId, name, quota)
                    .update();
        } catch (DuplicateKeyException e) {
            throw new MembershipRefusal(
                    Code.DEPARTMENT_EXISTS, "A department with this name already exists");
        }
        return new DepartmentRef(id, organizationId, name, false);
    }

    @Override
    @Transactional(readOnly = true)
    public List<DepartmentRef> departmentsOf(UUID organizationId) {
        return jdbc.sql(
                        "SELECT "
                                + COLUMNS
                                + " FROM department WHERE organization_id = ? ORDER BY lower(name), id")
                .param(organizationId)
                .query(DepartmentRef.class)
                .list();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<DepartmentRef> find(UUID departmentId) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM department WHERE id = ?")
                .param(departmentId)
                .query(DepartmentRef.class)
                .optional();
    }

    /** The department, only when it belongs to the organization (explicit filter). */
    Optional<DepartmentRef> findIn(UUID organizationId, UUID departmentId) {
        return find(departmentId).filter(d -> d.organizationId().equals(organizationId));
    }
}
