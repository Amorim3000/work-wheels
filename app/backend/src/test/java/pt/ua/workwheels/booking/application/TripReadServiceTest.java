package pt.ua.workwheels.booking.application;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import pt.ua.workwheels.booking.domain.Trip;
import pt.ua.workwheels.fleet.api.FleetApi;

class TripReadServiceTest {
    @Test
    void emitsFiveMinuteWarningAtBoundaryAndFreezesReturnByWithOneFullHubExtension() {
        Instant plannedEnd = Instant.parse("2026-10-01T10:00:00Z");
        Instant now = plannedEnd.minusSeconds(300);
        Trip trip = activeTrip(plannedEnd).extendAtFullHub(plannedEnd.minusSeconds(600));
        TripStore trips = mock(TripStore.class);
        FleetApi fleet = mock(FleetApi.class);
        when(trips.findByIdForOwner(trip.id(), trip.subject())).thenReturn(Optional.of(trip));
        when(trips.bookedDurations(List.of(trip.bookingId())))
                .thenReturn(Map.of(trip.bookingId(), Duration.ofMinutes(30)));
        when(fleet.findById(trip.vehicleId())).thenReturn(Optional.empty());
        TripReadService service =
                new TripReadService(trips, fleet, Clock.fixed(now, ZoneOffset.UTC));

        var view = service.findMine(trip.id(), trip.subject()).orElseThrow();

        assertEquals(plannedEnd.plusSeconds(1500), view.returnBy());
        assertEquals(1, view.warnings().size());
        assertEquals("END_APPROACHING", view.warnings().getFirst().code());
        assertEquals(plannedEnd.minusSeconds(300), view.warnings().getFirst().at());
    }

    @Test
    void reportsReturnByAndOvertimeOnlyAfterTheirStrictBoundaries() {
        Instant plannedEnd = Instant.parse("2026-10-01T10:00:00Z");
        Trip trip = activeTrip(plannedEnd);
        Instant returnBy = plannedEnd.plusSeconds(600);
        TripStore trips = mock(TripStore.class);
        FleetApi fleet = mock(FleetApi.class);
        when(trips.findByIdForOwner(trip.id(), trip.subject())).thenReturn(Optional.of(trip));
        when(trips.bookedDurations(List.of(trip.bookingId())))
                .thenReturn(Map.of(trip.bookingId(), Duration.ofMinutes(30)));
        when(fleet.findById(trip.vehicleId())).thenReturn(Optional.empty());
        TripReadService atBoundary =
                new TripReadService(trips, fleet, Clock.fixed(returnBy, ZoneOffset.UTC));
        TripReadService afterBoundary =
                new TripReadService(
                        trips, fleet, Clock.fixed(returnBy.plusNanos(1), ZoneOffset.UTC));

        assertEquals(
                "RETURN_BY",
                atBoundary
                        .findMine(trip.id(), trip.subject())
                        .orElseThrow()
                        .warnings()
                        .getFirst()
                        .code());
        assertTrue(
                afterBoundary.findMine(trip.id(), trip.subject()).orElseThrow().warnings().stream()
                        .anyMatch(warning -> warning.code().equals("OVERTIME_RUNNING")));
    }

    private static Trip activeTrip(Instant plannedEnd) {
        Instant start = plannedEnd.minusSeconds(1800);
        return Trip.starting(
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        "subject",
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        start.minusSeconds(1))
                .activate(start, plannedEnd, UUID.randomUUID(), true);
    }
}
