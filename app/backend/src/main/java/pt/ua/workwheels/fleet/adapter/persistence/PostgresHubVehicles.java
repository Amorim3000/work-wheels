package pt.ua.workwheels.fleet.adapter.persistence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import pt.ua.workwheels.fleet.api.CandidateVehicle;
import pt.ua.workwheels.fleet.api.HubVehicles;

@Repository
class PostgresHubVehicles implements HubVehicles {
    private static final String SELECT_COLUMNS =
            """
            SELECT id, identifier, type, state, active, organization_id, current_hub_id,
                   false AS relocating, version
            FROM vehicle
            """;

    private static final RowMapper<CandidateVehicle> MAPPER =
            (rs, rowNum) ->
                    new CandidateVehicle(
                            rs.getObject("id", UUID.class),
                            rs.getString("identifier"),
                            rs.getString("type"),
                            rs.getString("state"),
                            rs.getBoolean("active"),
                            rs.getObject("organization_id", UUID.class),
                            rs.getObject("current_hub_id", UUID.class),
                            rs.getBoolean("relocating"),
                            rs.getLong("version"));

    private final JdbcClient jdbc;

    PostgresHubVehicles(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY, readOnly = true)
    public List<CandidateVehicle> candidates(UUID hubId, String type) {
        return jdbc.sql(SELECT_COLUMNS + " WHERE current_hub_id = ? AND type = ? ORDER BY id")
                .params(hubId, type)
                .query(MAPPER)
                .list();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public List<CandidateVehicle> lockByIds(UUID hubId, String type) {
        return jdbc.sql(
                        SELECT_COLUMNS
                                + " WHERE current_hub_id = ? AND type = ? ORDER BY id FOR NO KEY UPDATE")
                .params(hubId, type)
                .query(MAPPER)
                .list();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<CandidateVehicle> lockById(UUID vehicleId) {
        return jdbc.sql(SELECT_COLUMNS + " WHERE id = ? FOR NO KEY UPDATE")
                .param(vehicleId)
                .query(MAPPER)
                .optional();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY, readOnly = true)
    public Optional<CandidateVehicle> candidate(UUID vehicleId) {
        return jdbc.sql(SELECT_COLUMNS + " WHERE id = ?").param(vehicleId).query(MAPPER).optional();
    }
}
