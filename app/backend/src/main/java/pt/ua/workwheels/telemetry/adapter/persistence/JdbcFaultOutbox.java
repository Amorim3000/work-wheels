package pt.ua.workwheels.telemetry.adapter.persistence;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import pt.ua.workwheels.telemetry.api.PendingFault;
import pt.ua.workwheels.telemetry.api.PendingFaults;
import pt.ua.workwheels.telemetry.domain.FaultCatalog;
import pt.ua.workwheels.telemetry.domain.FaultOutbox;

/** The {@code telemetry_fault_outbox} table (V11): written by ingestion, drained by maintenance. */
public class JdbcFaultOutbox implements FaultOutbox, PendingFaults {
    // A newer reading replaces the waiting fault and starts its attempts again; an older or equal
    // one changes nothing, so redelivery and out-of-order messages are harmless.
    private static final String RECORD =
            """
            INSERT INTO telemetry_fault_outbox AS o
                (vehicle_id, fault_category, fault_code, blocking, hub_id, observed_at, enqueued_at)
            VALUES (:vehicleId, :category, :code, :blocking, :hubId, :observedAt, :enqueuedAt)
            ON CONFLICT (vehicle_id, fault_category) DO UPDATE SET
                fault_code = EXCLUDED.fault_code, blocking = EXCLUDED.blocking, hub_id = EXCLUDED.hub_id,
                observed_at = EXCLUDED.observed_at, enqueued_at = EXCLUDED.enqueued_at,
                attempts = 0, last_error = NULL
            WHERE o.observed_at < EXCLUDED.observed_at
            """;

    private static final int MAX_REASON = 500;

    private final JdbcClient jdbc;

    public JdbcFaultOutbox(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void record(
            UUID vehicleId,
            String hubId,
            Instant observedAt,
            List<FaultCatalog.Entry> faults,
            Instant receivedAt) {
        for (FaultCatalog.Entry fault : faults) {
            jdbc.sql(RECORD)
                    .param("vehicleId", vehicleId)
                    .param("category", fault.category())
                    .param("code", fault.code())
                    .param("blocking", fault.blocking())
                    .param("hubId", hubId)
                    .param("observedAt", utc(observedAt))
                    .param("enqueuedAt", utc(receivedAt))
                    .update();
        }
    }

    @Override
    public List<PendingFault> oldest(int limit) {
        return jdbc.sql(
                        """
                        SELECT vehicle_id, fault_category, fault_code, blocking, hub_id, observed_at, attempts
                        FROM telemetry_fault_outbox ORDER BY attempts, enqueued_at LIMIT :limit\
                        """)
                .param("limit", limit)
                .query((rs, n) ->
                        new PendingFault(
                                rs.getObject("vehicle_id", UUID.class),
                                rs.getString("fault_category"),
                                rs.getString("fault_code"),
                                rs.getBoolean("blocking"),
                                rs.getString("hub_id"),
                                rs.getObject("observed_at", OffsetDateTime.class).toInstant(),
                                rs.getInt("attempts")))
                .list();
    }

    @Override
    public void done(PendingFault fault) {
        jdbc.sql(
                        """
                        DELETE FROM telemetry_fault_outbox
                        WHERE vehicle_id = :vehicleId AND fault_category = :category AND observed_at = :observedAt\
                        """)
                .param("vehicleId", fault.vehicleId())
                .param("category", fault.faultCategory())
                .param("observedAt", utc(fault.observedAt()))
                .update();
    }

    @Override
    public void failed(PendingFault fault, String reason) {
        String text = reason == null ? "unknown error" : reason;
        jdbc.sql(
                        """
                        UPDATE telemetry_fault_outbox SET attempts = attempts + 1, last_error = :reason
                        WHERE vehicle_id = :vehicleId AND fault_category = :category AND observed_at = :observedAt\
                        """)
                .param("reason", text.length() > MAX_REASON ? text.substring(0, MAX_REASON) : text)
                .param("vehicleId", fault.vehicleId())
                .param("category", fault.faultCategory())
                .param("observedAt", utc(fault.observedAt()))
                .update();
    }

    private static OffsetDateTime utc(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }
}
