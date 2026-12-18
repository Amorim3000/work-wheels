package pt.ua.workwheels.telemetry.adapter.persistence;

import java.math.BigDecimal;
import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import pt.ua.workwheels.telemetry.api.GeoPosition;
import pt.ua.workwheels.telemetry.domain.LatestTelemetryStore;
import pt.ua.workwheels.telemetry.domain.StoredTelemetry;
import pt.ua.workwheels.telemetry.domain.VehicleObservation;

public class JdbcLatestTelemetryStore implements LatestTelemetryStore {
    // One conditional upsert: idempotent and order-safe under concurrent or redelivered messages.
    // position_since survives only while the position is unchanged (R-4) and the readings are no
    // further apart than the BR5 staleness limit: across a longer gap nobody saw the vehicle, so it
    // may have moved and come back, and the proof restarts. NULL position, NULL since.
    private static final String UPSERT =
            """
            INSERT INTO vehicle_telemetry_state AS s
                (vehicle_id, battery_percent, hub_id, locked, fault_codes, observed_at, received_at,
                 latitude, longitude, position_since)
            VALUES (:vehicleId, :battery, :hubId, :locked, :faults, :observedAt, :receivedAt,
                    :latitude, :longitude, CASE WHEN CAST(:latitude AS numeric) IS NULL THEN NULL ELSE CAST(:observedAt AS timestamptz) END)
            ON CONFLICT (vehicle_id) DO UPDATE SET
                battery_percent = EXCLUDED.battery_percent, hub_id = EXCLUDED.hub_id, locked = EXCLUDED.locked,
                fault_codes = EXCLUDED.fault_codes, observed_at = EXCLUDED.observed_at, received_at = EXCLUDED.received_at,
                latitude = EXCLUDED.latitude, longitude = EXCLUDED.longitude,
                position_since = CASE
                    WHEN EXCLUDED.latitude IS NOT NULL AND s.latitude = EXCLUDED.latitude AND s.longitude = EXCLUDED.longitude
                         AND EXCLUDED.observed_at - s.observed_at <= CAST(:maxGap AS interval)
                    THEN s.position_since
                    ELSE EXCLUDED.position_since END
            WHERE s.observed_at < EXCLUDED.observed_at
            """;

    // The join to vehicle is deliberate: vehicle is the tenant-owned row, so its RLS policy
    // decides whether the caller may see the telemetry at all (ADR 0016).
    private static final String SELECT =
            """
            SELECT s.vehicle_id, v.identifier, s.battery_percent, s.hub_id, s.locked, s.fault_codes, s.observed_at, s.received_at,
                   s.latitude, s.longitude, s.position_since
            FROM vehicle_telemetry_state s JOIN vehicle v ON v.id = s.vehicle_id
            """;

    private static final RowMapper<StoredTelemetry> MAPPER =
            (rs, rowNum) ->
                    new StoredTelemetry(
                            rs.getObject("vehicle_id", UUID.class),
                            observation(rs),
                            rs.getObject("received_at", OffsetDateTime.class).toInstant(),
                            instant(rs.getObject("position_since", OffsetDateTime.class)));

    private final JdbcClient jdbc;
    private final Duration maxPositionGap;

    /**
     * @param maxPositionGap the longest gap between two readings that keeps the stationary proof
     *     (the BR5 staleness limit, {@code work-wheels.telemetry.stale-after}); a longer gap
     *     restarts {@code position_since} at the new reading.
     */
    public JdbcLatestTelemetryStore(JdbcClient jdbc, Duration maxPositionGap) {
        if (maxPositionGap == null || maxPositionGap.isZero() || maxPositionGap.isNegative()) {
            throw new IllegalArgumentException("The maximum position gap must be positive");
        }
        this.jdbc = jdbc;
        this.maxPositionGap = maxPositionGap;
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
                        .param(
                                "latitude",
                                o.gpsPosition().map(GeoPosition::latitude).orElse(null),
                                Types.NUMERIC)
                        .param(
                                "longitude",
                                o.gpsPosition().map(GeoPosition::longitude).orElse(null),
                                Types.NUMERIC)
                        .param("maxGap", maxPositionGap.toMillis() + " milliseconds")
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
                codes(rs.getArray("fault_codes")),
                position(rs));
    }

    private static OffsetDateTime utc(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private static GeoPosition position(ResultSet rs) throws SQLException {
        BigDecimal latitude = rs.getBigDecimal("latitude");
        return latitude == null ? null : new GeoPosition(latitude, rs.getBigDecimal("longitude"));
    }

    private static Instant instant(OffsetDateTime value) {
        return value == null ? null : value.toInstant();
    }

    private static List<String> codes(Array array) throws SQLException {
        return List.of((String[]) array.getArray());
    }
}
