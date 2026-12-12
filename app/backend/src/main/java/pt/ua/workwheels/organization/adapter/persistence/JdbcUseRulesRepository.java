package pt.ua.workwheels.organization.adapter.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import pt.ua.workwheels.organization.domain.RuleChange;
import pt.ua.workwheels.organization.domain.UseRulesRepository;

/** JDBC adapter of WW-23; runs in the caller's transaction and tenant scope. */
@Repository
class JdbcUseRulesRepository implements UseRulesRepository {
    private static final String RULES =
            "SELECT organization_id, max_duration_minutes, min_battery_percent, turnaround_minutes,"
                    + " no_show_minutes, version, updated_at, updated_by FROM use_rules WHERE organization_id = ?";
    private static final String DEPARTMENT =
            "SELECT id, organization_id, quota FROM department"
                    + " WHERE id = :id AND (CAST(:only AS uuid) IS NULL OR organization_id = CAST(:only AS uuid))";
    private final JdbcClient jdbc;

    JdbcUseRulesRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<StoredRules> findRules(UUID organizationId) {
        return jdbc.sql(RULES)
                .param(organizationId)
                .query(JdbcUseRulesRepository::rules)
                .optional();
    }

    @Override
    public Optional<StoredRules> lockRules(UUID organizationId) {
        return jdbc.sql(RULES + " FOR UPDATE")
                .param(organizationId)
                .query(JdbcUseRulesRepository::rules)
                .optional();
    }

    @Override
    public void insertRulesIfAbsent(UUID organizationId, RuleChange.Values v, Instant at) {
        jdbc.sql(
                        "INSERT INTO use_rules (organization_id, max_duration_minutes, min_battery_percent,"
                                + " turnaround_minutes, no_show_minutes, version, updated_at, updated_by)"
                                + " VALUES (?, ?, ?, ?, ?, 0, ?, NULL) ON CONFLICT (organization_id) DO NOTHING")
                .params(
                        organizationId,
                        v.maxDurationMinutes(),
                        v.minBatteryPercent(),
                        v.turnaroundMinutes(),
                        v.noShowMinutes(),
                        Timestamp.from(at))
                .update();
    }

    @Override
    public void updateRules(
            UUID organizationId, RuleChange.Values v, long newVersion, Instant at, String by) {
        jdbc.sql(
                        "UPDATE use_rules SET max_duration_minutes = ?, min_battery_percent = ?,"
                                + " turnaround_minutes = ?, no_show_minutes = ?, version = ?, updated_at = ?,"
                                + " updated_by = ? WHERE organization_id = ?")
                .params(
                        v.maxDurationMinutes(),
                        v.minBatteryPercent(),
                        v.turnaroundMinutes(),
                        v.noShowMinutes(),
                        newVersion,
                        Timestamp.from(at),
                        by,
                        organizationId)
                .update();
    }

    @Override
    public java.util.List<NamedDepartment> departmentsOf(UUID organizationId) {
        return jdbc.sql(
                        "SELECT id, name, is_default, quota FROM department WHERE organization_id = ?"
                                + " ORDER BY lower(name), id")
                .param(organizationId)
                .query((rs, n) ->
                        new NamedDepartment(
                                rs.getObject("id", UUID.class),
                                rs.getString("name"),
                                rs.getBoolean("is_default"),
                                rs.getInt("quota")))
                .list();
    }

    @Override
    public Optional<DepartmentRow> findDepartment(UUID departmentId, UUID onlyOrganization) {
        return department(DEPARTMENT, departmentId, onlyOrganization);
    }

    @Override
    public Optional<DepartmentRow> lockDepartment(UUID departmentId, UUID onlyOrganization) {
        return department(DEPARTMENT + " FOR UPDATE", departmentId, onlyOrganization);
    }

    private Optional<DepartmentRow> department(String sql, UUID id, UUID only) {
        return jdbc.sql(sql)
                .param("id", id)
                .param("only", only, Types.OTHER)
                .query((rs, n) ->
                        new DepartmentRow(
                                rs.getObject("id", UUID.class),
                                rs.getObject("organization_id", UUID.class),
                                rs.getInt("quota")))
                .optional();
    }

    @Override
    public boolean lockOrganizationShared(UUID organizationId, UUID onlyOrganization) {
        return jdbc.sql(
                        "SELECT id FROM organization WHERE id = :id"
                                + " AND (CAST(:only AS uuid) IS NULL OR id = CAST(:only AS uuid)) FOR SHARE")
                .param("id", organizationId)
                .param("only", onlyOrganization, Types.OTHER)
                .query(UUID.class)
                .optional()
                .isPresent();
    }

    @Override
    public void updateQuota(UUID departmentId, int quota) {
        jdbc.sql("UPDATE department SET quota = ? WHERE id = ?")
                .params(quota, departmentId)
                .update();
    }

    @Override
    public Set<String> restrictions(UUID departmentId) {
        return new HashSet<>(
                jdbc.sql(
                                "SELECT vehicle_type FROM department_vehicle_type_restriction WHERE department_id = ?")
                        .param(departmentId)
                        .query(String.class)
                        .list());
    }

    @Override
    public void replaceRestrictions(
            UUID departmentId, UUID organizationId, Set<String> restricted) {
        jdbc.sql("DELETE FROM department_vehicle_type_restriction WHERE department_id = ?")
                .param(departmentId)
                .update();
        for (String type : restricted) {
            jdbc.sql(
                            "INSERT INTO department_vehicle_type_restriction (department_id, organization_id, vehicle_type)"
                                    + " VALUES (?, ?, ?)")
                    .params(departmentId, organizationId, type)
                    .update();
        }
    }

    private static StoredRules rules(ResultSet rs, int row) throws SQLException {
        return new StoredRules(
                rs.getObject("organization_id", UUID.class),
                new RuleChange.Values(
                        rs.getInt("max_duration_minutes"),
                        rs.getInt("min_battery_percent"),
                        rs.getInt("turnaround_minutes"),
                        rs.getInt("no_show_minutes")),
                rs.getLong("version"),
                rs.getTimestamp("updated_at").toInstant(),
                rs.getString("updated_by"));
    }
}
