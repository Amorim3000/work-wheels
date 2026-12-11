package pt.ua.workwheels.organization.adapter.persistence;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import pt.ua.workwheels.organization.domain.Hub;
import pt.ua.workwheels.organization.domain.HubNameTakenException;
import pt.ua.workwheels.organization.domain.HubRepository;

/**
 * JDBC adapter, like the rest of the organization module. Runs inside the caller's transaction, so
 * the tenant scope bound at its begin applies to every statement (row-level security on hub).
 */
@Repository
class JdbcHubRepository implements HubRepository {
    private static final String COLUMNS =
            "id, organization_id, name, location, latitude, longitude, physical_capacity, rule_capacity, version";
    private final JdbcClient jdbc;

    JdbcHubRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<Hub> find(UUID id) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM hub WHERE id = ?")
                .param(id)
                .query(JdbcHubRepository::hub)
                .optional();
    }

    @Override
    public Optional<Hub> lock(UUID id) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM hub WHERE id = ? FOR UPDATE")
                .param(id)
                .query(JdbcHubRepository::hub)
                .optional();
    }

    @Override
    public List<Hub> list(UUID organizationIdOrNull) {
        return jdbc.sql(
                        "SELECT "
                                + COLUMNS
                                + " FROM hub WHERE (CAST(:org AS uuid) IS NULL OR organization_id = CAST(:org AS uuid))"
                                + " ORDER BY name, id")
                .param("org", organizationIdOrNull, Types.OTHER)
                .query(JdbcHubRepository::hub)
                .list();
    }

    @Override
    public long sumEffectiveCapacity(UUID organizationId) {
        return jdbc.sql(
                        "SELECT coalesce(sum(coalesce(rule_capacity, physical_capacity)), 0) FROM hub WHERE organization_id = ?")
                .param(organizationId)
                .query(Long.class)
                .single();
    }

    @Override
    public Optional<BigDecimal> lockOrganizationMargin(UUID organizationId) {
        return jdbc.sql("SELECT hub_margin FROM organization WHERE id = ? FOR UPDATE")
                .param(organizationId)
                .query(BigDecimal.class)
                .optional();
    }

    @Override
    public Optional<String> organizationKind(UUID organizationId) {
        return jdbc.sql("SELECT kind FROM organization WHERE id = ?")
                .param(organizationId)
                .query(String.class)
                .optional();
    }

    @Override
    public boolean nameTaken(UUID organizationId, String name) {
        return jdbc.sql(
                                "SELECT count(*) FROM hub WHERE organization_id = ? AND lower(name) = lower(?)")
                        .params(organizationId, name)
                        .query(Long.class)
                        .single()
                > 0;
    }

    @Override
    public void insert(Hub hub) {
        try {
            jdbc.sql(
                            "INSERT INTO hub ("
                                    + COLUMNS
                                    + ") VALUES (:id, :org, :name, :location, :lat, :lon, :physical, :rule, :version)")
                    .param("id", hub.id())
                    .param("org", hub.organizationId())
                    .param("name", hub.name())
                    .param("location", hub.location())
                    .param("lat", hub.latitude())
                    .param("lon", hub.longitude())
                    .param("physical", hub.physicalCapacity())
                    .param("rule", hub.ruleCapacity(), Types.INTEGER)
                    .param("version", hub.version())
                    .update();
        } catch (DuplicateKeyException e) {
            // Backstop for the name check done under the organization lock.
            throw new HubNameTakenException();
        }
    }

    @Override
    public void updateCapacities(UUID hubId, int physicalCapacity, Integer ruleCapacity) {
        jdbc.sql(
                        "UPDATE hub SET physical_capacity = :physical, rule_capacity = :rule, version = version + 1 WHERE id = :id")
                .param("physical", physicalCapacity)
                .param("rule", ruleCapacity, Types.INTEGER)
                .param("id", hubId)
                .update();
    }

    private static Hub hub(ResultSet rs, int row) throws SQLException {
        return new Hub(
                rs.getObject("id", UUID.class),
                rs.getObject("organization_id", UUID.class),
                rs.getString("name"),
                rs.getString("location"),
                rs.getBigDecimal("latitude").stripTrailingZeros(),
                rs.getBigDecimal("longitude").stripTrailingZeros(),
                rs.getInt("physical_capacity"),
                rs.getObject("rule_capacity", Integer.class),
                rs.getLong("version"));
    }
}
