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
import pt.ua.workwheels.fleet.api.CandidateVehicle;
import pt.ua.workwheels.fleet.api.HubVehicles;
import pt.ua.workwheels.fleet.api.ReturnResult;
import pt.ua.workwheels.fleet.api.VehicleHubs;
import pt.ua.workwheels.maintenance.api.MaintenanceApi;
import pt.ua.workwheels.organization.api.HubView;
import pt.ua.workwheels.organization.api.Hubs;
import pt.ua.workwheels.telemetry.api.LatestTelemetryQuery;

class EndTripServiceTest {
    @Test
    void completesTripAfterLockingBookingTripAndVehicleAndQueuesRelease() {
        Instant now = Instant.parse("2026-10-01T10:00:00Z");
        Clock clock = Clock.fixed(now, ZoneOffset.UTC);
        UUID org = UUID.randomUUID(), department = UUID.randomUUID(), bookingId = UUID.randomUUID();
        UUID vehicleId = UUID.randomUUID(), hubId = UUID.randomUUID(), tripId = UUID.randomUUID();
        Booking booking = new Booking(bookingId, org, department, "subject-1", hubId, null, vehicleId,
                "WW-1", "ELECTRIC_BIKE", BookingStatus.STARTED, null, now.minusSeconds(1800), now.plusSeconds(1800),
                now.plusSeconds(1800), now.plusSeconds(1860), now.plusSeconds(1800), 1, 120, 20, 30,
                2500, "EUR", null, null, now.minusSeconds(1800), now.minusSeconds(1800), 2);
        Trip active = Trip.starting(tripId, org, bookingId, "subject-1", department, vehicleId, now.minusSeconds(1801))
                .activate(now.minusSeconds(1800), now.plusSeconds(1800), hubId, true);
        HubView hub = new HubView(hubId, org, "Central", BigDecimal.ZERO, BigDecimal.ZERO, 10, 4);
        CandidateVehicle vehicle = new CandidateVehicle(vehicleId, "WW-1", "ELECTRIC_BIKE", "IN_USE",
                true, org, null, false, 4L);

        BookingStore bookings = mock(BookingStore.class);
        TripStore trips = mock(TripStore.class);
        Hubs hubs = mock(Hubs.class);
        HubVehicles hubVehicles = mock(HubVehicles.class);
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
        when(hubVehicles.lockById(vehicleId)).thenReturn(Optional.of(vehicle));
        when(maintenance.hasUnresolvedBlockingTicket(vehicleId)).thenReturn(false);
        when(telemetry.findByVehicleId(vehicleId)).thenReturn(Optional.empty());
        when(fleet.parkAtReturn(vehicleId, hubId, false))
                .thenReturn(new ReturnResult(ReturnResult.Outcome.PARKED, "AVAILABLE"));
        when(settlement.onTripEnded(any())).thenReturn(ReleaseOutcome.QUEUED);

        EndTripService service = new EndTripService(bookings, trips, hubs, hubVehicles, fleet,
                maintenance, telemetry, settlement, new SimpleMeterRegistry(), clock, transactions);

        EndTripService.Result result = service.end(tripId, hubId, "subject-1");

        assertEquals(TripStatus.COMPLETED, result.trip().status());
        assertEquals(hubId, result.trip().endHubId());
        assertEquals(now, result.trip().actualEnd());
        verify(settlement).onTripEnded(argThat(facts -> facts.tripId().equals(tripId)));
        InOrder locks = inOrder(bookings, trips, hubVehicles, maintenance, telemetry, fleet, settlement);
        locks.verify(bookings).lockByIdForUpdate(bookingId);
        locks.verify(trips).lockByIdForUpdate(tripId);
        locks.verify(hubVehicles).lockById(vehicleId);
        locks.verify(maintenance).hasUnresolvedBlockingTicket(vehicleId);
        locks.verify(telemetry).findByVehicleId(vehicleId);
        locks.verify(fleet).parkAtReturn(vehicleId, hubId, false);
        locks.verify(settlement).onTripEnded(any());
    }
}
