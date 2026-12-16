package pt.ua.workwheels.telemetry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import pt.ua.workwheels.telemetry.adapter.mqtt.TelemetryMessageParser;
import pt.ua.workwheels.telemetry.api.GeoPosition;
import pt.ua.workwheels.telemetry.domain.InvalidObservationException;
import pt.ua.workwheels.telemetry.domain.VehicleObservation;

class TelemetryMessageParserTest {
    private static final String TOPIC = "fleet/bike-001/telemetry";
    private final TelemetryMessageParser parser = new TelemetryMessageParser(4096);

    private static String json(
            String battery,
            String locked,
            String faults,
            String observedAt,
            String version,
            String vehicle) {
        return """
        {"schema_version": %s, "vehicle_id": "%s", "observed_at": "%s", "battery_percent": %s, "hub_id": "hub-001", "locked": %s, "fault_codes": %s}\
        """
                .formatted(version, vehicle, observedAt, battery, locked, faults);
    }

    private static String valid() {
        return json("87", "true", "[]", "2026-11-19T10:00:00+00:00", "1", "bike-001");
    }

    private VehicleObservation parse(String topic, String payload) {
        return parser.parse(topic, payload.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void parsesTheSimulatorPayloadIncludingPythonIsoFormat() {
        VehicleObservation o =
                parse(
                        TOPIC,
                        json(
                                "87",
                                "true",
                                "[\"E42\"]",
                                "2026-11-19T10:00:00.123456+00:00",
                                "1",
                                "bike-001"));
        assertThat(o.vehicleIdentifier()).isEqualTo("bike-001");
        assertThat(o.observedAt()).isEqualTo(Instant.parse("2026-11-19T10:00:00.123456Z"));
        assertThat(o.batteryPercent()).isEqualTo(87);
        assertThat(o.hubId()).isEqualTo("hub-001");
        assertThat(o.locked()).isTrue();
        assertThat(o.faultCodes()).containsExactly("E42");
    }

    @Test
    void normalisesOtherOffsetsToUtcAndIgnoresUnknownFields() {
        String payload =
                valid().replace("+00:00", "+02:00")
                        .replace("\"locked\"", "\"future_field\": {\"a\": 1}, \"locked\"");
        assertThat(parse(TOPIC, payload).observedAt())
                .isEqualTo(Instant.parse("2026-11-19T08:00:00Z"));
    }

    private VehicleObservation withPosition(String position) {
        return parse(
                TOPIC, valid().replace("\"locked\"", "\"position\": " + position + ", \"locked\""));
    }

    @Test
    void ww28ReadsTheOptionalGpsPosition() {
        VehicleObservation o = withPosition("{\"latitude\": 40.6303, \"longitude\": -8.6575}");
        assertThat(o.position())
                .isEqualTo(new GeoPosition(new BigDecimal("40.6303"), new BigDecimal("-8.6575")));
    }

    @Test
    void ww28AMessageWithoutPositionHasNoFixNeverZeroZero() {
        assertThat(parse(TOPIC, valid()).gpsPosition()).isEmpty();
        assertThat(withPosition("null").gpsPosition()).isEmpty();
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(
            delimiter = '|',
            value = {
                "not an object | \"40.6,-8.6\"",
                "latitude missing | {\"longitude\": -8.6575}",
                "latitude as string | {\"latitude\": \"40.6303\", \"longitude\": -8.6575}",
                "latitude out of range | {\"latitude\": 90.5, \"longitude\": -8.6575}",
                "longitude out of range | {\"latitude\": 40.6303, \"longitude\": -181}"
            })
    void ww28AMalformedPositionIsDroppedButTheReadingIsKept(String name, String position) {
        VehicleObservation o = withPosition(position);
        assertThat(o.gpsPosition()).isEmpty();
        assertThat(o.batteryPercent()).isEqualTo(87);
        assertThat(o.vehicleIdentifier()).isEqualTo("bike-001");
    }

    static Stream<Arguments> invalid() {
        String t = TOPIC;
        return Stream.of(
                Arguments.of("malformed json", t, "{not json"),
                Arguments.of("empty payload", t, ""),
                Arguments.of("json array", t, "[1,2]"),
                Arguments.of("missing battery", t, valid().replace("\"battery_percent\": 87,", "")),
                Arguments.of("missing hub", t, valid().replace("\"hub_id\": \"hub-001\",", "")),
                Arguments.of(
                        "missing observed_at",
                        t,
                        valid().replaceAll("\"observed_at\": \"[^\"]*\",", "")),
                Arguments.of(
                        "battery above 100",
                        t,
                        json("101", "true", "[]", "2026-11-19T10:00:00Z", "1", "bike-001")),
                Arguments.of(
                        "battery negative",
                        t,
                        json("-1", "true", "[]", "2026-11-19T10:00:00Z", "1", "bike-001")),
                Arguments.of(
                        "battery fractional",
                        t,
                        json("50.5", "true", "[]", "2026-11-19T10:00:00Z", "1", "bike-001")),
                Arguments.of(
                        "battery string",
                        t,
                        json("\"50\"", "true", "[]", "2026-11-19T10:00:00Z", "1", "bike-001")),
                Arguments.of(
                        "locked string",
                        t,
                        json("50", "\"yes\"", "[]", "2026-11-19T10:00:00Z", "1", "bike-001")),
                Arguments.of(
                        "fault_codes not array",
                        t,
                        json("50", "true", "\"E1\"", "2026-11-19T10:00:00Z", "1", "bike-001")),
                Arguments.of(
                        "fault code not string",
                        t,
                        json("50", "true", "[1]", "2026-11-19T10:00:00Z", "1", "bike-001")),
                Arguments.of(
                        "observed_at without offset",
                        t,
                        json("50", "true", "[]", "2026-11-19T10:00:00", "1", "bike-001")),
                Arguments.of(
                        "observed_at garbage",
                        t,
                        json("50", "true", "[]", "yesterday", "1", "bike-001")),
                Arguments.of(
                        "unknown schema version",
                        t,
                        json("50", "true", "[]", "2026-11-19T10:00:00Z", "2", "bike-001")),
                Arguments.of(
                        "schema version wraps to 1 when narrowed to int",
                        t,
                        json("50", "true", "[]", "2026-11-19T10:00:00Z", "4294967297", "bike-001")),
                Arguments.of(
                        "schema version missing", t, valid().replace("\"schema_version\": 1,", "")),
                Arguments.of(
                        "topic and payload vehicle differ", "fleet/bike-002/telemetry", valid()),
                Arguments.of("wrong topic shape", "fleet/bike-001/events", valid()),
                Arguments.of("topic too deep", "fleet/bike-001/telemetry/x", valid()),
                Arguments.of(
                        "too many faults",
                        t,
                        json(
                                "50",
                                "true",
                                "[" + "\"E\",".repeat(16) + "\"E\"]",
                                "2026-11-19T10:00:00Z",
                                "1",
                                "bike-001")));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalid")
    void rejectsInvalidMessagesWithoutEchoingPayload(String name, String topic, String payload) {
        assertThatThrownBy(() -> parse(topic, payload))
                .isInstanceOf(InvalidObservationException.class)
                .satisfies(e -> assertThat(e.getMessage()).doesNotContain("hub-001"));
    }

    @Test
    void rejectsOversizedPayload() {
        byte[] huge = (valid() + " ".repeat(5000)).getBytes(StandardCharsets.UTF_8);
        assertThatThrownBy(() -> parser.parse(TOPIC, huge))
                .isInstanceOf(InvalidObservationException.class)
                .hasMessageContaining("larger");
    }
}
