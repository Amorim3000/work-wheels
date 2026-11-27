package pt.ua.workwheels.telemetry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import pt.ua.workwheels.telemetry.domain.InvalidObservationException;
import pt.ua.workwheels.telemetry.domain.VehicleObservation;

class VehicleObservationTest {
    private static final Instant T = Instant.parse("2026-11-19T10:00:00Z");

    @ParameterizedTest
    @ValueSource(ints = {0, 19, 20, 100})
    void acceptsBatteryRange(int battery) {
        assertThat(
                        new VehicleObservation("bike-001", T, battery, "hub-001", true, List.of())
                                .batteryPercent())
                .isEqualTo(battery);
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, 101, Integer.MAX_VALUE})
    void rejectsBatteryOutOfRange(int battery) {
        assertThatThrownBy(() ->
                        new VehicleObservation("bike-001", T, battery, "hub-001", true, List.of()))
                .isInstanceOf(InvalidObservationException.class);
    }

    @Test
    void rejectsBlankIdentifiersAndTooManyFaultCodes() {
        assertThatThrownBy(() -> new VehicleObservation(" ", T, 50, "hub-001", true, List.of()))
                .isInstanceOf(InvalidObservationException.class);
        assertThatThrownBy(() -> new VehicleObservation("bike-001", T, 50, "", true, List.of()))
                .isInstanceOf(InvalidObservationException.class);
        assertThatThrownBy(() ->
                        new VehicleObservation(
                                "bike-001", T, 50, "hub-001", true, Collections.nCopies(17, "E1")))
                .isInstanceOf(InvalidObservationException.class);
        assertThatThrownBy(() ->
                        new VehicleObservation(
                                "bike-001", T, 50, "hub-001", true, List.of("x".repeat(65))))
                .isInstanceOf(InvalidObservationException.class);
        assertThat(
                        new VehicleObservation(
                                        "bike-001",
                                        T,
                                        50,
                                        "hub-001",
                                        true,
                                        IntStream.range(0, 16).mapToObj(i -> "E" + i).toList())
                                .faultCodes())
                .hasSize(16);
    }

    @Test
    void truncatesObservedAtToMicrosecondsSoDuplicatesSurviveTheDatabase() {
        Instant nanos = Instant.parse("2026-11-19T10:00:00.123456789Z");
        assertThat(
                        new VehicleObservation("bike-001", nanos, 50, "hub-001", true, List.of())
                                .observedAt())
                .isEqualTo(Instant.parse("2026-11-19T10:00:00.123456Z"));
    }
}
