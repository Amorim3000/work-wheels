package pt.ua.workwheels.maintenance.adapter.persistence;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import pt.ua.workwheels.maintenance.api.RepairTimes;

/** {@code ix_ticket_event_type_time} (V10) serves the event filter. */
@Repository
class JdbcRepairTimes implements RepairTimes {
    private final JdbcClient jdbc;

    JdbcRepairTimes(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<Repair> resolvedBetween(Instant from, Instant to) {
        return jdbc.sql(
                        """
                        SELECT t.id, t.created_at, e.occurred_at
                        FROM ticket_event e JOIN maintenance_ticket t ON t.id = e.ticket_id
                        WHERE e.event_type = 'RESOLVED' AND e.occurred_at >= :from AND e.occurred_at < :to
                          AND t.kind = 'REPAIR'
                        ORDER BY e.occurred_at, t.id
                        """)
                .param("from", OffsetDateTime.ofInstant(from, java.time.ZoneOffset.UTC))
                .param("to", OffsetDateTime.ofInstant(to, java.time.ZoneOffset.UTC))
                .query((rs, n) ->
                        new Repair(
                                rs.getObject(1, UUID.class),
                                rs.getObject(2, OffsetDateTime.class).toInstant(),
                                rs.getObject(3, OffsetDateTime.class).toInstant()))
                .list();
    }
}
