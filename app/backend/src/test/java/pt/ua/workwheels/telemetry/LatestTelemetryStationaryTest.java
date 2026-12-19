package pt.ua.workwheels.telemetry;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import pt.ua.workwheels.telemetry.api.GeoPosition;
import pt.ua.workwheels.telemetry.api.LatestTelemetry;

/**
 * WW-28, R-4 (WW-107): the recovery flow needs proof that a vehicle stayed at one GPS position for
 * at least one minute after its fault was reported. Proof comes from readings only.
 */
class LatestTelemetryStationaryTest {
    private static final Instant FAULT = Instant.parse("2026-12-16T10:00:00Z");
    private static final Duration ONE_MINUTE = Duration.ofMinutes(1);
    private static final GeoPosition HERE =
            new GeoPosition(new BigDecimal("40.6303"), new BigDecimal("-8.6575"));

    private static LatestTelemetry reading(
            GeoPosition position, Instant since, Instant observedAt) {
        return new LatestTelemetry(
                UUID.randomUUID(),
                50,
                false,
                "hub-001",
                true,
                List.of("E10"),
                observedAt,
                observedAt,
                position,
                since);
    }

    @Test
    void exactlyOneMinuteAfterTheReportCounts() {
        assertThat(
                        reading(HERE, FAULT.minusSeconds(300), FAULT.plusSeconds(60))
                                .stationaryFor(ONE_MINUTE, FAULT))
                .isTrue();
    }

    @Test
    void oneSecondShortDoesNot() {
        assertThat(
                        reading(HERE, FAULT.minusSeconds(300), FAULT.plusSeconds(59))
                                .stationaryFor(ONE_MINUTE, FAULT))
                .isFalse();
    }

    @Test
    void timeBeforeTheReportDoesNotCount() {
        // Parked for ten minutes, but the fault was reported only 30 s ago.
        assertThat(
                        reading(HERE, FAULT.minusSeconds(600), FAULT.plusSeconds(30))
                                .stationaryFor(ONE_MINUTE, FAULT))
                .isFalse();
    }

    @Test
    void aVehicleThatMovedAfterTheReportCountsFromItsArrival() {
        Instant arrived = FAULT.plusSeconds(40);
        assertThat(reading(HERE, arrived, arrived.plusSeconds(59)).stationaryFor(ONE_MINUTE, FAULT))
                .isFalse();
        assertThat(reading(HERE, arrived, arrived.plusSeconds(60)).stationaryFor(ONE_MINUTE, FAULT))
                .isTrue();
    }

    @Test
    void withoutAFixThereIsNoProof() {
        assertThat(reading(null, null, FAULT.plusSeconds(600)).stationaryFor(ONE_MINUTE, FAULT))
                .isFalse();
        assertThat(
                        new LatestTelemetry(
                                        UUID.randomUUID(),
                                        50,
                                        false,
                                        "hub-001",
                                        true,
                                        List.of(),
                                        FAULT,
                                        FAULT)
                                .stationaryFor(Duration.ZERO, FAULT))
                .isFalse();
    }

    @Test
    void theProofInstantIsTheLaterStartPlusOneMinuteNeverEarlier() {
        // Arrived before the report: the minute counts from the report (no backdating).
        Instant arrived = FAULT.minusSeconds(300);
        assertThat(
                        reading(HERE, arrived, FAULT.plusSeconds(90))
                                .stationaryProofAt(ONE_MINUTE, FAULT))
                .contains(FAULT.plusSeconds(60));
        // Arrived after the report: the minute counts from the arrival.
        Instant later = FAULT.plusSeconds(20);
        assertThat(reading(HERE, later, FAULT.plusSeconds(90)).stationaryProofAt(ONE_MINUTE, FAULT))
                .contains(later.plusSeconds(60));
    }

    @Test
    void noProofInstantUntilAReadingCoversTheWholeMinute() {
        assertThat(
                        reading(HERE, FAULT, FAULT.plusSeconds(59).plusMillis(999))
                                .stationaryProofAt(ONE_MINUTE, FAULT))
                .isEmpty();
        assertThat(reading(HERE, FAULT, FAULT.plusSeconds(60)).stationaryProofAt(ONE_MINUTE, FAULT))
                .contains(FAULT.plusSeconds(60));
        assertThat(reading(null, null, FAULT.plusSeconds(600)).stationaryProofAt(ONE_MINUTE, FAULT))
                .isEmpty();
    }
}
