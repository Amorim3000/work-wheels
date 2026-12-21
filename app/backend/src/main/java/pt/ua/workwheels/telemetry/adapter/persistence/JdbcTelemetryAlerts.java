package pt.ua.workwheels.telemetry.adapter.persistence;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import pt.ua.workwheels.telemetry.domain.AlertKind;
import pt.ua.workwheels.telemetry.domain.AlertStore;

/** WW-28 AC6. The vehicle join applies row-level security; only operator scopes read alerts. */
public class JdbcTelemetryAlerts implements AlertStore {
    private final JdbcClient jdbc;

    public JdbcTelemetryAlerts(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void raise(
            UUID vehicleId, AlertKind kind, Instant observedAt, String detail, Instant raisedAt) {
        jdbc.sql(
                        """
                        INSERT INTO telemetry_alert (id, vehicle_id, kind, observed_at, detail, raised_at)
                        VALUES (:id, :vehicle, :kind, :observedAt, :detail, :raisedAt)
                        ON CONFLICT ON CONSTRAINT uq_telemetry_alert_reading DO NOTHING
                        """)
                .param("id", UUID.randomUUID())
                .param("vehicle", vehicleId)
                .param("kind", kind.name())
                .param("observedAt", utc(observedAt))
                .param("detail", detail.length() > 200 ? detail.substring(0, 200) : detail)
                .param("raisedAt", utc(raisedAt))
                .update();
    }

    @Override
    public List<StoredAlert> openSince(Instant since) {
        return jdbc.sql(
                        """
                        SELECT a.id, a.vehicle_id, v.identifier, a.kind, a.observed_at, a.detail, a.raised_at
                        FROM telemetry_alert a JOIN vehicle v ON v.id = a.vehicle_id
                        WHERE a.dismissed_at IS NULL AND a.raised_at >= :since
                        ORDER BY a.raised_at DESC, a.id
                        LIMIT 200
                        """)
                .param("since", utc(since))
                .query((rs, n) ->
                        new StoredAlert(
                                rs.getObject("id", UUID.class),
                                rs.getObject("vehicle_id", UUID.class),
                                rs.getString("identifier"),
                                AlertKind.valueOf(rs.getString("kind")),
                                rs.getObject("observed_at", OffsetDateTime.class).toInstant(),
                                rs.getString("detail"),
                                rs.getObject("raised_at", OffsetDateTime.class).toInstant()))
                .list();
    }

    @Override
    public List<LastReading> lastReadings() {
        return jdbc.sql(
                        """
                        SELECT v.id, v.identifier, s.observed_at, s.received_at
                        FROM vehicle_telemetry_state s JOIN vehicle v ON v.id = s.vehicle_id
                        WHERE v.active AND v.state <> 'RETIRED'
                        ORDER BY s.observed_at, v.id
                        """)
                .query((rs, n) ->
                        new LastReading(
                                rs.getObject("id", UUID.class),
                                rs.getString("identifier"),
                                rs.getObject("observed_at", OffsetDateTime.class).toInstant(),
                                rs.getObject("received_at", OffsetDateTime.class).toInstant()))
                .list();
    }

    @Override
    public boolean dismiss(UUID alertId, String subject, Instant at) {
        return jdbc.sql(
                                """
                                UPDATE telemetry_alert a SET dismissed_at = :at, dismissed_by = :subject
                                FROM vehicle v
                                WHERE a.id = :id AND v.id = a.vehicle_id AND a.dismissed_at IS NULL
                                """)
                        .param("at", utc(at))
                        .param("subject", subject)
                        .param("id", alertId)
                        .update()
                == 1;
    }

    private static OffsetDateTime utc(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }
}
