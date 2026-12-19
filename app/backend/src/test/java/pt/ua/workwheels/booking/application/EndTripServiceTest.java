package pt.ua.workwheels.booking.application;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import pt.ua.workwheels.billing.api.ReleaseOutcome;
import pt.ua.workwheels.billing.api.Settlement;
import pt.ua.workwheels.booking.domain.Booking;
import pt.ua.workwheels.booking.domain.BookingStatus;
import pt.ua.workwheels.booking.domain.Trip;
import pt.ua.workwheels.booking.domain.TripStatus;
import pt.ua.workwheels.fleet.api.ReturnResult;
import pt.ua.workwheels.fleet.api.VehicleHubs;
import pt.ua.workwheels.maintenance.api.MaintenanceApi;
import pt.ua.workwheels.organization.api.HubView;
import pt.ua.workwheels.organization.api.Hubs;
import pt.ua.workwheels.telemetry.api.LatestTelemetryQuery;

class EndTripServiceTest {
    @Test
    void completedReturnIsIdempotentAtTheSameHubAndRefusesAnotherHub() {
        Instant now = Instant.parse("2026-10-01T10:00:00Z");
        UUID org = UUID.randomUUID(), bookingId = UUID.randomUUID();
        UUID vehicleId = UUID.randomUUID(),
                hubId = UUID.randomUUID(),
                otherHubId = UUID.randomUUID();
        UUID tripId = UUID.randomUUID();
        Trip completed =
                Trip.starting(
                                tripId,
                                org,
                                bookingId,
                                "subject-1",
                                UUID.randomUUID(),
                                vehicleId,
                                now.minusSeconds(3600))
                        .activate(now.minusSeconds(1800), now.plusSeconds(1800), hubId, true)
                        .endAt(now, hubId);
        BookingStore bookings = mock(BookingStore.class);
        TripStore trips = mock(TripStore.class);
        Hubs hubs = mock(Hubs.class);
        VehicleHubs fleet = mock(VehicleHubs.class);
        MaintenanceApi maintenance = mock(MaintenanceApi.class);
        LatestTelemetryQuery telemetry = mock(LatestTelemetryQuery.class);
        Settlement settlement = mock(Settlement.class);
        PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
        when(transactions.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        when(bookings.lockByIdForUpdate(bookingId)).thenReturn(Optional.of(mock(Booking.class)));
        when(trips.findByIdForOwner(tripId, "subject-1")).thenReturn(Optional.of(completed));
        when(trips.lockByIdForUpdate(tripId)).thenReturn(Optional.of(completed));
        when(hubs.find(hubId))
                .thenReturn(
                        Optional.of(
                                new HubView(
                                        hubId,
                                        org,
                                        "Return Hub",
                                        BigDecimal.ZERO,
                                        BigDecimal.ZERO,
                                        10,
                                        4)));
        when(hubs.find(otherHubId))
                .thenReturn(
                        Optional.of(
                                new HubView(
                                        otherHubId,
                                        org,
                                        "Other Hub",
                                        BigDecimal.ZERO,
                                        BigDecimal.ONE,
                                        10,
                                        4)));
        EndTripService service =
                new EndTripService(
                        bookings,
                        trips,
                        hubs,
                        fleet,
                        maintenance,
                        telemetry,
                        settlement,
                        new SimpleMeterRegistry(),
                        Clock.fixed(now, ZoneOffset.UTC),
                        transactions);

        EndTripService.Result repeated = service.end(tripId, hubId, "subject-1");
        TripStartException otherHub =
                assertThrows(
                        TripStartException.class,
                        () -> service.end(tripId, otherHubId, "subject-1"));

        assertSame(completed, repeated.trip());
        assertFalse(repeated.full());
        assertEquals("TRIP_COMPLETED_AT_OTHER_HUB", otherHub.code());
        verifyNoInteractions(fleet, settlement, maintenance, telemetry);
    }

    @Test
    void fullHubCommitsOneExtensionAndReturnsAlternativesOnEveryRetry() {
        Instant now = Instant.parse("2026-10-01T10:00:00Z");
        Clock clock = Clock.fixed(now, ZoneOffset.UTC);
        UUID org = UUID.randomUUID(), department = UUID.randomUUID(), bookingId = UUID.randomUUID();
        UUID vehicleId = UUID.randomUUID(),
                hubId = UUID.randomUUID(),
                alternativeId = UUID.randomUUID();
        UUID tripId = UUID.randomUUID();
        Booking booking =
                new Booking(
                        bookingId,
                        org,
                        department,
                        "subject-1",
                        hubId,
                        null,
                        vehicleId,
                        "WW-1",
                        "ELECTRIC_BIKE",
                        BookingStatus.STARTED,
                        null,
                        now.minusSeconds(1800),
                        now.plusSeconds(1800),
                        now.plusSeconds(1800),
                        now.plusSeconds(1860),
                        now.plusSeconds(1800),
                        1,
                        120,
                        20,
                        30,
                        2500,
                        "EUR",
                        null,
                        null,
                        now.minusSeconds(1800),
                        now.minusSeconds(1800),
                        2);
        Trip active =
                Trip.starting(
                                tripId,
                                org,
                                bookingId,
                                "subject-1",
                                department,
                                vehicleId,
                                now.minusSeconds(1801))
                        .activate(now.minusSeconds(1800), now.plusSeconds(1800), hubId, true);
        HubView full = new HubView(hubId, org, "Full Hub", BigDecimal.ZERO, BigDecimal.ZERO, 10, 0);
        HubView alternative =
                new HubView(
                        alternativeId, org, "Nearby Hub", BigDecimal.ZERO, BigDecimal.ONE, 10, 2);
        BookingStore bookings = mock(BookingStore.class);
        TripStore trips = mock(TripStore.class);
        Hubs hubs = mock(Hubs.class);
        VehicleHubs fleet = mock(VehicleHubs.class);
        MaintenanceApi maintenance = mock(MaintenanceApi.class);
        LatestTelemetryQuery telemetry = mock(LatestTelemetryQuery.class);
        Settlement settlement = mock(Settlement.class);
        PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
        when(transactions.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        when(bookings.lockByIdForUpdate(bookingId)).thenReturn(Optional.of(booking));
        when(trips.findByIdForOwner(tripId, "subject-1")).thenReturn(Optional.of(active));
        when(trips.lockByIdForUpdate(tripId)).thenReturn(Optional.of(active));
        when(hubs.find(hubId)).thenReturn(Optional.of(full));
        when(hubs.list(org)).thenReturn(java.util.List.of(full, alternative));
        when(fleet.parkAtReturn(eq(vehicleId), eq(hubId), any()))
                .thenReturn(ReturnResult.of(ReturnResult.Outcome.HUB_FULL));
        SimpleMeterRegistry meters = new SimpleMeterRegistry();
        EndTripService service =
                new EndTripService(
                        bookings,
                        trips,
                        hubs,
                        fleet,
                        maintenance,
                        telemetry,
                        settlement,
                        meters,
                        clock,
                        transactions);

        EndTripService.Result first = service.end(tripId, hubId, "subject-1");
        when(trips.findByIdForOwner(tripId, "subject-1")).thenReturn(Optional.of(first.trip()));
        when(trips.lockByIdForUpdate(tripId)).thenReturn(Optional.of(first.trip()));
        EndTripService.Result retry = service.end(tripId, hubId, "subject-1");

        assertTrue(first.full());
        assertTrue(first.extensionGrantedNow());
        assertEquals(now, first.trip().fullHubExtensionAt());
        assertEquals(alternativeId, first.alternatives().getFirst().hubId());
        assertFalse(retry.extensionGrantedNow());
        assertEquals(now, retry.trip().fullHubExtensionAt());
        verify(trips, times(1)).update(first.trip());
        verifyNoInteractions(settlement);
        assertEquals(2, meters.counter("workwheels.trip.end", "outcome", "HUB_FULL").count());
    }

    @Test
    void completesTripAfterLockingBookingTripAndVehicleAndQueuesRelease() {
        Instant now = Instant.parse("2026-10-01T10:00:00Z");
        Clock clock = Clock.fixed(now, ZoneOffset.UTC);
        UUID org = UUID.randomUUID(), department = UUID.randomUUID(), bookingId = UUID.randomUUID();
        UUID vehicleId = UUID.randomUUID(), hubId = UUID.randomUUID(), tripId = UUID.randomUUID();
        Booking booking =
                new Booking(
                        bookingId,
                        org,
                        department,
                        "subject-1",
                        hubId,
                        null,
                        vehicleId,
                        "WW-1",
                        "ELECTRIC_BIKE",
                        BookingStatus.STARTED,
                        null,
                        now.minusSeconds(1800),
                        now.plusSeconds(1800),
                        now.plusSeconds(1800),
                        now.plusSeconds(1860),
                        now.plusSeconds(1800),
                        1,
                        120,
                        20,
                        30,
                        2500,
                        "EUR",
                        null,
                        null,
                        now.minusSeconds(1800),
                        now.minusSeconds(1800),
                        2);
        Trip active =
                Trip.starting(
                                tripId,
                                org,
                                bookingId,
                                "subject-1",
                                department,
                                vehicleId,
                                now.minusSeconds(1801))
                        .activate(now.minusSeconds(1800), now.plusSeconds(1800), hubId, true);
        HubView hub = new HubView(hubId, org, "Central", BigDecimal.ZERO, BigDecimal.ZERO, 10, 4);
        BookingStore bookings = mock(BookingStore.class);
        TripStore trips = mock(TripStore.class);
        Hubs hubs = mock(Hubs.class);
        VehicleHubs fleet = mock(VehicleHubs.class);
        MaintenanceApi maintenance = mock(MaintenanceApi.class);
        LatestTelemetryQuery telemetry = mock(LatestTelemetryQuery.class);
        Settlement settlement = mock(Settlement.class);
        PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
        when(transactions.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        when(bookings.lockByIdForUpdate(bookingId)).thenReturn(Optional.of(booking));
        when(trips.findByIdForOwner(tripId, "subject-1")).thenReturn(Optional.of(active));
        when(trips.lockByIdForUpdate(tripId)).thenReturn(Optional.of(active));
        when(hubs.find(hubId)).thenReturn(Optional.of(hub));
        when(maintenance.hasUnresolvedBlockingTicket(vehicleId)).thenReturn(false);
        when(telemetry.findByVehicleId(vehicleId)).thenReturn(Optional.empty());
        when(fleet.parkAtReturn(eq(vehicleId), eq(hubId), any()))
                .thenAnswer(call -> {
                    boolean blocked =
                            call.getArgument(2, java.util.function.BooleanSupplier.class)
                                    .getAsBoolean();
                    assertFalse(blocked);
                    return new ReturnResult(ReturnResult.Outcome.PARKED, "AVAILABLE");
                });
        when(settlement.onTripEnded(any())).thenReturn(ReleaseOutcome.QUEUED);

        SimpleMeterRegistry meters = new SimpleMeterRegistry();
        EndTripService service =
                new EndTripService(
                        bookings,
                        trips,
                        hubs,
                        fleet,
                        maintenance,
                        telemetry,
                        settlement,
                        meters,
                        clock,
                        transactions);

        EndTripService.Result result = service.end(tripId, hubId, "subject-1");

        assertEquals(TripStatus.COMPLETED, result.trip().status());
        assertEquals(hubId, result.trip().endHubId());
        assertEquals(now, result.trip().actualEnd());
        verify(settlement).onTripEnded(argThat(facts -> facts.tripId().equals(tripId)));
        InOrder locks = inOrder(bookings, trips, fleet, settlement);
        locks.verify(bookings).lockByIdForUpdate(bookingId);
        locks.verify(trips).lockByIdForUpdate(tripId);
        locks.verify(fleet).parkAtReturn(eq(vehicleId), eq(hubId), any());
        locks.verify(settlement).onTripEnded(any());
        verify(maintenance).hasUnresolvedBlockingTicket(vehicleId);
        verify(telemetry).findByVehicleId(vehicleId);
        assertEquals(1, meters.counter("workwheels.trip.end", "outcome", "COMPLETED").count());
        assertEquals(0, meters.counter("workwheels.trip.end.to_maintenance").count());
    }
}
