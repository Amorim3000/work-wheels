package pt.ua.workwheels.reporting.domain;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

/**
 * One department's vehicle-hours and completed trips in a period (WW-24 FR-008; the measure and the
 * counting convention are pending PO-24-2). Whole seconds, so adjacent periods add up.
 */
public record HistoricalDepartmentUsage(
        UUID departmentId, String departmentName, long vehicleSeconds, int completedTrips) {

    public static HistoricalDepartmentUsage of(
            UUID departmentId,
            String departmentName,
            List<CompletedTrip> trips,
            Instant from,
            Instant to) {
        long seconds = 0;
        int completed = 0;
        for (CompletedTrip trip : trips) {
            if (!trip.departmentId().equals(departmentId)) {
                continue;
            }
            Instant start = trip.actualStart().truncatedTo(ChronoUnit.SECONDS);
            Instant end = trip.actualEnd().truncatedTo(ChronoUnit.SECONDS);
            long clipped =
                    Duration.between(
                                    start.isAfter(from) ? start : from, end.isBefore(to) ? end : to)
                            .toSeconds();
            seconds += Math.max(0, clipped);
            if (!end.isBefore(from) && end.isBefore(to)) {
                completed++;
            }
        }
        return new HistoricalDepartmentUsage(departmentId, departmentName, seconds, completed);
    }
}
