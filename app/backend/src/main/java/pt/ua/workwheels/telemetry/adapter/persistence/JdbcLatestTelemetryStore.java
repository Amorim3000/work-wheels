package pt.ua.workwheels.telemetry.adapter.persistence;

import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import pt.ua.workwheels.telemetry.domain.LatestTelemetryStore;
import pt.ua.workwheels.telemetry.domain.StoredTelemetry;
import pt.ua.workwheels.telemetry.domain.VehicleObservation;

public class JdbcLatestTelemetryStore implements LatestTelemetryStore {
    // One conditional upsert: idempotent and order-safe under concurrent or redelivered messages.
    private static final String UPSERT =
            """
            INSERT INTO vehicle_telemetry_state AS s
                (vehicle_id, battery_percent, hub_id, locked, fault_codes, observed_at, received_at)
            VALUES (:vehicleId, :battery, :hubId, :locked, :faults, :observedAt, :receivedAt)
            ON CONFLICT (vehicle_id) DO UPDATE SET
                battery_percent = EXCLUDED.battery_percent, hub_id = EXCLUDED.hub_id, locked = EXCLUDED.locked,
                fault_codes = EXCLUDED.fault_codes, observed_at = EXCLUDED.observed_at, received_at = EXCLUDED.received_at
            WHERE s.observed_at < EXCLUDED.observed_at
            """;

    // The join to vehicle is deliberate: vehicle is the tenant-owned row, so its RLS policy
    // decides whether the caller may see the telemetry at all (ADR 0016).
    private static final String SELECT =
            """
            SELECT s.vehicle_id, v.identifier, s.battery_percent, s.hub_id, s.locked, s.fault_codes, s.observed_at, s.received_at
            FROM vehicle_telemetry_state s JOIN vehicle v ON v.id = s.vehicle_id
            """;

    private static final RowMapper<StoredTelemetry> MAPPER =
            (rs, rowNum) ->
                    new StoredTelemetry(
                            rs.getObject("vehicle_id", UUID.class),
                            observation(rs),
                            rs.getObject("received_at", OffsetDateTime.class).toInstant());

    private final JdbcClient jdbc;

    public JdbcLatestTelemetryStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Write upsertIfNewer(UUID vehicleId, VehicleObservation o, Instant receivedAt) {
        int rows =
                jdbc.sql(UPSERT)
                        .param("vehicleId", vehicleId)
                        .param("battery", o.batteryPercent())
                        .param("hubId", o.hubId())
                        .param("locked", o.locked())
                        .param("faults", o.faultCodes().toArray(String[]::new))
                        .param("observedAt", utc(o.observedAt()))
                        .param("receivedAt", utc(receivedAt))
                        .update();
        if (rows == 1) return Write.APPLIED;
        // 0 rows: not newer. Equal observed_at is a redelivery, anything else is out of order.
        Instant stored =
                jdbc.sql("SELECT observed_at FROM vehicle_telemetry_state WHERE vehicle_id = :id")
                        .param("id", vehicleId)
                        .query((rs, n) ->
                                rs.getObject("observed_at", OffsetDateTime.class).toInstant())
                        .single();
        return stored.equals(o.observedAt()) ? Write.DUPLICATE : Write.STALE;
    }

    @Override
    public Optional<StoredTelemetry> find(UUID vehicleId) {
        return jdbc.sql(SELECT + " WHERE s.vehicle_id = :id")
                .param("id", vehicleId)
                .query(MAPPER)
                .optional();
    }

    @Override
    public List<StoredTelemetry> findByVehicleIds(Collection<UUID> vehicleIds) {
        if (vehicleIds.isEmpty()) {
            return List.of();
        }
        return jdbc.sql(SELECT + " WHERE s.vehicle_id IN (:ids) ORDER BY s.vehicle_id")
                .param("ids", vehicleIds)
                .query(MAPPER)
                .list();
    }

    private static VehicleObservation observation(ResultSet rs) throws SQLException {
        return new VehicleObservation(
                rs.getString("identifier"),
                rs.getObject("observed_at", OffsetDateTime.class).toInstant(),
                rs.getInt("battery_percent"),
                rs.getString("hub_id"),
                rs.getBoolean("locked"),
                codes(rs.getArray("fault_codes")));
    }

    private static OffsetDateTime utc(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private static List<String> codes(Array array) throws SQLException {
        return List.of((String[]) array.getArray());
    }
}
