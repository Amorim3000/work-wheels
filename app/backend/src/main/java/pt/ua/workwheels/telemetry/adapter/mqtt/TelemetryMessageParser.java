package pt.ua.workwheels.telemetry.adapter.mqtt;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import pt.ua.workwheels.telemetry.api.GeoPosition;
import pt.ua.workwheels.telemetry.domain.InvalidObservationException;
import pt.ua.workwheels.telemetry.domain.VehicleObservation;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Contract v1: {@code fleet/{vehicle_id}/telemetry}, JSON with schema_version 1. Checks types and
 * structure; value ranges are enforced by {@link VehicleObservation}. Unknown extra fields are
 * ignored (forward compatible). The optional {@code position} is described in {@link #position}.
 */
public class TelemetryMessageParser {
    public static final int SUPPORTED_SCHEMA_VERSION = 1;
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Logger log = LoggerFactory.getLogger(TelemetryMessageParser.class);

    private final int maxPayloadBytes;

    public TelemetryMessageParser(int maxPayloadBytes) {
        this.maxPayloadBytes = maxPayloadBytes;
    }

    /**
     * @throws InvalidObservationException with a reason that never contains payload content
     */
    public VehicleObservation parse(String topic, byte[] payload) {
        if (payload.length > maxPayloadBytes)
            throw new InvalidObservationException(
                    "payload larger than " + maxPayloadBytes + " bytes");
        String[] parts = topic.split("/", -1);
        if (parts.length != 3
                || !parts[0].equals("fleet")
                || !parts[2].equals("telemetry")
                || parts[1].isEmpty()) {
            throw new InvalidObservationException(
                    "topic does not match fleet/{vehicle_id}/telemetry");
        }
        JsonNode root;
        try {
            root = JSON.readTree(payload);
        } catch (RuntimeException e) {
            throw new InvalidObservationException("payload is not valid JSON");
        }
        if (!root.isObject()) throw new InvalidObservationException("payload is not a JSON object");

        JsonNode version = root.path("schema_version");
        if (!version.isIntegralNumber()
                || !version.canConvertToInt()
                || version.asInt() != SUPPORTED_SCHEMA_VERSION) {
            throw new InvalidObservationException("unsupported schema_version");
        }
        String vehicleId = string(root, "vehicle_id");
        if (!vehicleId.equals(parts[1]))
            throw new InvalidObservationException(
                    "topic vehicle id differs from payload vehicle_id");
        JsonNode battery = root.path("battery_percent");
        if (!battery.isIntegralNumber() || !battery.canConvertToInt())
            throw new InvalidObservationException("battery_percent must be an integer");
        JsonNode locked = root.path("locked");
        if (!locked.isBoolean()) throw new InvalidObservationException("locked must be a boolean");
        JsonNode faults = root.path("fault_codes");
        if (!faults.isArray())
            throw new InvalidObservationException("fault_codes must be an array");
        List<String> codes = new ArrayList<>();
        for (JsonNode code : faults) {
            if (!code.isString())
                throw new InvalidObservationException("fault_codes entries must be strings");
            codes.add(code.stringValue());
        }
        Instant observedAt = observedAt(string(root, "observed_at"));
        return new VehicleObservation(
                vehicleId,
                observedAt,
                battery.asInt(),
                string(root, "hub_id"),
                locked.booleanValue(),
                codes,
                position(root.path("position"), vehicleId));
    }

    /**
     * Optional since WW-28 (R-4): absent or {@code null} means no GPS fix. A malformed position is
     * logged and treated as no fix, so a bad GPS field never drops the battery or fault codes of
     * the same reading.
     */
    private static GeoPosition position(JsonNode node, String vehicleId) {
        if (node.isMissingNode() || node.isNull()) return null;
        JsonNode latitude = node.path("latitude");
        JsonNode longitude = node.path("longitude");
        if (!node.isObject() || !latitude.isNumber() || !longitude.isNumber()) {
            log.warn(
                    "Telemetry of {}: position ignored (latitude and longitude must be numbers)",
                    vehicleId);
            return null;
        }
        try {
            return new GeoPosition(latitude.decimalValue(), longitude.decimalValue());
        } catch (IllegalArgumentException e) {
            log.warn("Telemetry of {}: position ignored ({})", vehicleId, e.getMessage());
            return null;
        }
    }

    private static Instant observedAt(String text) {
        try {
            return OffsetDateTime.parse(text).toInstant(); // ISO-8601 with an explicit offset
        } catch (DateTimeParseException e) {
            throw new InvalidObservationException("observed_at must be ISO-8601 with offset");
        }
    }

    private static String string(JsonNode root, String field) {
        JsonNode node = root.path(field);
        if (!node.isString())
            throw new InvalidObservationException(field + " is required and must be a string");
        return node.stringValue();
    }
}
