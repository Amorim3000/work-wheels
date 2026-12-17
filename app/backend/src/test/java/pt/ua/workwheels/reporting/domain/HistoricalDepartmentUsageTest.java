package pt.ua.workwheels.reporting.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Spec FR-008 with the hand-calculated example E6 (November is UTC in Lisbon). */
class HistoricalDepartmentUsageTest {
    private static final UUID RADIOLOGY = UUID.randomUUID();
    private static final UUID PHARMACY = UUID.randomUUID();

    private static CompletedTrip trip(UUID department, String start, String end) {
        return new CompletedTrip(department, Instant.parse(start), Instant.parse(end));
    }

    private static final List<CompletedTrip> E6 =
            List.of(
                    trip(RADIOLOGY, "2026-11-05T09:00:00Z", "2026-11-05T11:00:00Z"),
                    trip(RADIOLOGY, "2026-11-10T14:00:00Z", "2026-11-10T15:30:00Z"),
                    trip(RADIOLOGY, "2026-11-15T10:00:00Z", "2026-11-15T10:30:00Z"),
                    trip(RADIOLOGY, "2026-11-30T23:30:00Z", "2026-12-01T00:30:00Z"));

    private static HistoricalDepartmentUsage of(UUID department, String from, String to) {
        return HistoricalDepartmentUsage.of(
                department, "Radiology", E6, Instant.parse(from), Instant.parse(to));
    }

    @Test
    void aTripIsClippedToThePeriodAndCountedWhereItEnded() {
        HistoricalDepartmentUsage november =
                of(RADIOLOGY, "2026-11-01T00:00:00Z", "2026-12-01T00:00:00Z");
        HistoricalDepartmentUsage december =
                of(RADIOLOGY, "2026-12-01T00:00:00Z", "2027-01-01T00:00:00Z");

        assertThat(november.vehicleSeconds()).isEqualTo(16_200); // 4.5 h
        assertThat(november.completedTrips()).isEqualTo(3);
        assertThat(december.vehicleSeconds()).isEqualTo(1_800);
        assertThat(december.completedTrips()).isEqualTo(1);
    }

    @Test
    void aTripEndingExactlyAtTheStartCountsThereAndNotInThePeriodBefore() {
        List<CompletedTrip> onTheEdge =
                List.of(trip(RADIOLOGY, "2026-11-30T23:00:00Z", "2026-12-01T00:00:00Z"));
        Instant edge = Instant.parse("2026-12-01T00:00:00Z");

        assertThat(
                        HistoricalDepartmentUsage.of(
                                        RADIOLOGY,
                                        "R",
                                        onTheEdge,
                                        Instant.parse("2026-11-01T00:00:00Z"),
                                        edge)
                                .completedTrips())
                .isZero();
        assertThat(
                        HistoricalDepartmentUsage.of(
                                        RADIOLOGY,
                                        "R",
                                        onTheEdge,
                                        edge,
                                        Instant.parse("2027-01-01T00:00:00Z"))
                                .completedTrips())
                .isEqualTo(1);
    }

    @Test
    void tripEndingJustBeforeExclusiveUpperBoundIsCountedByItsActualEnd() {
        Instant from = Instant.parse("2026-12-01T00:00:00Z");
        Instant to = Instant.parse("2027-01-01T00:00:00Z");
        List<CompletedTrip> trips =
                List.of(trip(RADIOLOGY, "2026-12-31T23:59:58Z", "2026-12-31T23:59:59.500Z"));

        HistoricalDepartmentUsage result =
                HistoricalDepartmentUsage.of(RADIOLOGY, "R", trips, from, to);

        assertThat(result.completedTrips()).isOne();
        assertThat(result.vehicleSeconds()).isOne();
    }

    @Test
    void aDepartmentWithoutTripsIsZeroAndNeverGetsAnotherDepartmentsTrips() {
        HistoricalDepartmentUsage pharmacy =
                of(PHARMACY, "2026-11-01T00:00:00Z", "2026-12-01T00:00:00Z");

        assertThat(pharmacy.vehicleSeconds()).isZero();
        assertThat(pharmacy.completedTrips()).isZero();
    }
}
