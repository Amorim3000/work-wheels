package pt.ua.workwheels.maintenance.adapter.persistence;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import pt.ua.workwheels.maintenance.application.RecoveryTicketStore;

@Repository
class JdbcRecoveryTicketStore implements RecoveryTicketStore {
    private final JdbcClient jdbc;

    JdbcRecoveryTicketStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean existsForTrip(UUID tripId) {
        return Boolean.TRUE.equals(
                jdbc.sql(
                                "SELECT EXISTS (SELECT 1 FROM maintenance_ticket WHERE trip_id=? AND kind='RECOVERY')")
                        .param(tripId)
                        .query(Boolean.class)
                        .single());
    }

    @Override
    public boolean blockedOtherThanRecoveryOf(UUID vehicleId, UUID tripId) {
        return Boolean.TRUE.equals(
                jdbc.sql(
                                "SELECT EXISTS (SELECT 1 FROM maintenance_ticket WHERE vehicle_id=? AND blocking AND status <> 'RESOLVED' AND NOT (kind='RECOVERY' AND trip_id IS NOT DISTINCT FROM ?))")
                        .params(vehicleId, tripId)
                        .query(Boolean.class)
                        .single());
    }

    @Override
    public Optional<UUID> unresolvedForTrip(UUID tripId) {
        return jdbc.sql(
                        "SELECT id FROM maintenance_ticket WHERE trip_id=? AND kind='RECOVERY' AND status <> 'RESOLVED'")
                .param(tripId)
                .query(UUID.class)
                .optional();
    }

    /** Read in the caller's scope; its own read-only transaction when the caller has none. */
    @Override
    @Transactional(readOnly = true)
    public java.util.Map<UUID, UUID> tripsOf(java.util.Collection<UUID> ticketIds) {
        java.util.Map<UUID, UUID> trips = new java.util.HashMap<>();
        if (ticketIds.isEmpty()) return trips;
        jdbc.sql(
                        "SELECT id, trip_id FROM maintenance_ticket WHERE id = ANY(?) AND trip_id IS NOT NULL")
                .param(ticketIds.toArray(new UUID[0]))
                .query((rs, n) ->
                        trips.put(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class)))
                .list();
        return trips;
    }

    @Override
    public void link(UUID ticketId, UUID tripId) {
        jdbc.sql("UPDATE maintenance_ticket SET trip_id=? WHERE id=? AND trip_id IS NULL")
                .params(tripId, ticketId)
                .update();
    }

    @Override
    public void recordReport(UUID ticketId, UUID vehicleId, String reporter, Instant at) {
        jdbc.sql(
                        "INSERT INTO ticket_report (id, ticket_id, vehicle_id, reporter, reported_at) VALUES (?, ?, ?, ?, ?)")
                .params(UUID.randomUUID(), ticketId, vehicleId, reporter, Timestamp.from(at))
                .update();
    }

    @Override
    public Optional<Instant> firstFaultReportedBy(UUID vehicleId, String reporter, Instant from) {
        Timestamp since = Timestamp.from(from);
        return jdbc.sql(
                        "SELECT min(t) FROM ("
                                + "SELECT created_at AS t FROM maintenance_ticket WHERE vehicle_id=? AND kind='REPAIR' AND created_by=? AND created_at>=?"
                                + " UNION ALL SELECT reported_at FROM ticket_report WHERE vehicle_id=? AND reporter=? AND reported_at>=?) r")
                .params(vehicleId, reporter, since, vehicleId, reporter, since)
                .query(Timestamp.class)
                .optional()
                .map(Timestamp::toInstant);
    }
}
