package pt.ua.workwheels.fleet.application;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import pt.ua.workwheels.fleet.api.CandidateVehicle;
import pt.ua.workwheels.fleet.api.HubVehicles;

/** JDBC locking adapter for fleet's caller-scoped vehicle port. */
@Service
public class ScopedHubVehicles implements HubVehicles {
    private static final String CANDIDATE_COLUMNS =
            "SELECT v.id, v.identifier, v.type, v.state, v.active, v.organization_id, "
                    + "v.current_hub_id, (v.relocating_to_hub_id IS NOT NULL) AS relocating, v.version ";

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

    public ScopedHubVehicles(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional(readOnly = true)
    public List<CandidateVehicle> candidates(UUID hubId, String type) {
        return jdbc.sql(
                        CANDIDATE_COLUMNS
                                + "FROM vehicle v JOIN hub h ON h.id = ? "
                                + "WHERE v.organization_id = h.organization_id AND v.type = ? "
                                + "ORDER BY v.id")
                .params(hubId, type)
                .query(MAPPER)
                .list();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public List<CandidateVehicle> lockByIds(UUID hubId, String type) {
        return jdbc.sql(
                        CANDIDATE_COLUMNS
                                + "FROM vehicle v JOIN hub h ON h.id = ? "
                                + "WHERE v.organization_id = h.organization_id AND v.type = ? "
                                + "ORDER BY v.id FOR NO KEY UPDATE OF v")
                .params(hubId, type)
                .query(MAPPER)
                .list();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public List<CandidateVehicle> lockByIds(
            UUID hubId, String type, Collection<UUID> additionalIds) {
        return jdbc.sql(
                        CANDIDATE_COLUMNS
                                + "FROM vehicle v JOIN hub h ON h.id = ? "
                                + "WHERE v.organization_id = h.organization_id "
                                + "AND (v.type = ? OR v.id = ANY(?)) "
                                + "ORDER BY v.id FOR NO KEY UPDATE OF v")
                .params(hubId, type, additionalIds.toArray(UUID[]::new))
                .query(MAPPER)
                .list();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<CandidateVehicle> candidate(UUID vehicleId) {
        return jdbc.sql(CANDIDATE_COLUMNS + "FROM vehicle v WHERE v.id = ?")
                .param(vehicleId)
                .query(MAPPER)
                .optional();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<CandidateVehicle> lockById(UUID vehicleId) {
        return jdbc.sql(CANDIDATE_COLUMNS + "FROM vehicle v WHERE v.id = ? FOR NO KEY UPDATE OF v")
                .param(vehicleId)
                .query(MAPPER)
                .optional();
    }
}
