package pt.ua.workwheels.fleet.adapter.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import pt.ua.workwheels.fleet.api.VehicleLifecycleChange;
import pt.ua.workwheels.fleet.api.VehicleLifecycleChange.ActorKind;
import pt.ua.workwheels.fleet.api.VehicleLifecycleHistory;
import pt.ua.workwheels.fleet.domain.LifecycleTransition;
import pt.ua.workwheels.fleet.domain.VehicleLifecycleLog;

/**
 * The history table (V19): appended in the transaction of the change, never updated or deleted
 * (database trigger). Reads are tenant-scoped by row-level security.
 */
@Repository
class JdbcVehicleLifecycleLog implements VehicleLifecycleLog, VehicleLifecycleHistory {
    private static final String COLUMNS =
            "vehicle_id, organization_id, vehicle_version, changed_at, actor_kind, actor_subject, "
                    + "ticket_id, cause, from_state, to_state, from_active, to_active";

    /**
     * What a read returns: who acted and on which ticket exist only for the operator (the
     * cross-organization scope). A client's scope gets null, so no report can pass them on. A
     * compile-time constant, so the statements below are never assembled at run time.
     */
    private static final String READ_COLUMNS =
            "vehicle_id, organization_id, vehicle_version, changed_at, actor_kind,"
                    + " CASE WHEN current_setting('app.cross_organization', true) = 'on'"
                    + " THEN actor_subject END AS actor_subject,"
                    + " CASE WHEN current_setting('app.cross_organization', true) = 'on'"
                    + " THEN ticket_id END AS ticket_id,"
                    + " cause, from_state, to_state, from_active, to_active";

    private static final String CHANGES_BETWEEN =
            "SELECT "
                    + READ_COLUMNS
                    + " FROM vehicle_lifecycle_change WHERE changed_at >= :from AND changed_at < :to"
                    + " ORDER BY vehicle_id, vehicle_version";

    private static final String LATEST_BEFORE =
            "SELECT DISTINCT ON (vehicle_id) "
                    + READ_COLUMNS
                    + " FROM vehicle_lifecycle_change WHERE changed_at < :at"
                    + " ORDER BY vehicle_id, vehicle_version DESC";

    private final JdbcClient jdbc;

    JdbcVehicleLifecycleLog(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void append(LifecycleTransition t) {
        jdbc.sql(
                        "INSERT INTO vehicle_lifecycle_change ("
                                + COLUMNS
                                + ") VALUES (:vehicle, :organization, :version, :at, :kind, :subject,"
                                + " :ticket, :cause, :fromState, :toState, :fromActive, :toActive)")
                .param("vehicle", t.vehicleId())
                .param("organization", t.organizationId())
                .param("version", t.vehicleVersion())
                .param("at", Timestamp.from(t.changedAt()))
                .param("kind", t.actorSubject() == null ? "SYSTEM" : "USER")
                .param("subject", t.actorSubject())
                .param("ticket", t.ticketId())
                .param("cause", t.cause().name())
                .param("fromState", t.fromState() == null ? null : t.fromState().name())
                .param("toState", t.toState().name())
                .param("fromActive", t.fromActive())
                .param("toActive", t.toActive())
                .update();
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<Origin> originOf(UUID vehicleId) {
        return jdbc.sql(
                        "SELECT organization_id FROM vehicle_lifecycle_change WHERE vehicle_id = :vehicle"
                                + " ORDER BY vehicle_version LIMIT 1")
                .param("vehicle", vehicleId)
                .query((rs, n) -> new Origin(rs.getObject("organization_id", UUID.class)))
                .optional();
    }

    @Override
    @Transactional(readOnly = true)
    public List<VehicleLifecycleChange> changesBetween(Instant from, Instant to) {
        return jdbc.sql(CHANGES_BETWEEN)
                .param("from", Timestamp.from(from))
                .param("to", Timestamp.from(to))
                .query(JdbcVehicleLifecycleLog::change)
                .list();
    }

    @Override
    @Transactional(readOnly = true)
    public List<VehicleLifecycleChange> latestBefore(Instant at) {
        return jdbc.sql(LATEST_BEFORE)
                .param("at", Timestamp.from(at))
                .query(JdbcVehicleLifecycleLog::change)
                .list();
    }

    private static VehicleLifecycleChange change(ResultSet rs, int row) throws SQLException {
        return new VehicleLifecycleChange(
                rs.getObject("vehicle_id", UUID.class),
                rs.getObject("organization_id", UUID.class),
                rs.getLong("vehicle_version"),
                rs.getTimestamp("changed_at").toInstant(),
                ActorKind.valueOf(rs.getString("actor_kind")),
                rs.getString("actor_subject"),
                rs.getObject("ticket_id", UUID.class),
                rs.getString("cause"),
                rs.getString("from_state"),
                rs.getString("to_state"),
                rs.getObject("from_active", Boolean.class),
                rs.getBoolean("to_active"));
    }
}
