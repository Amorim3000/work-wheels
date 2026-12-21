package pt.ua.workwheels.booking.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import pt.ua.workwheels.billing.api.Deposits;
import pt.ua.workwheels.billing.api.ReleaseOutcome;
import pt.ua.workwheels.booking.domain.Booking;
import pt.ua.workwheels.booking.domain.BookingStatus;
import pt.ua.workwheels.booking.domain.CancelReason;
import pt.ua.workwheels.booking.domain.Trip;
import pt.ua.workwheels.booking.domain.TripStatus;
import pt.ua.workwheels.fleet.api.HubVehicles;
import pt.ua.workwheels.fleet.api.ReservationOutcome;
import pt.ua.workwheels.fleet.api.VehicleHubs;

@org.junit.jupiter.api.Tag("REQ_WW-31")
class BookingCancellationTest {
    @Test
    void deactivationCancelsAndReleasesAStartingAttemptInLockOrder() {
        Instant now = Instant.parse("2026-12-16T10:00:00Z");
        UUID organization = UUID.randomUUID(), department = UUID.randomUUID();
        UUID bookingId = UUID.randomUUID(),
                vehicleId = UUID.randomUUID(),
                tripId = UUID.randomUUID();
        Booking booking =
                new Booking(
                        bookingId,
                        organization,
                        department,
                        "subject",
                        UUID.randomUUID(),
                        null,
                        vehicleId,
                        "WW-1",
                        "ELECTRIC_BIKE",
                        BookingStatus.CONFIRMED,
                        null,
                        now,
                        now.plusSeconds(1800),
                        now.plusSeconds(1800),
                        now.plusSeconds(1860),
                        now.plusSeconds(900),
                        1,
                        120,
                        20,
                        15,
                        2500,
                        "EUR",
                        null,
                        null,
                        now,
                        null,
                        0);
        Trip starting =
                Trip.starting(
                        tripId, organization, bookingId, "subject", department, vehicleId, now);
        BookingStore bookings = mock(BookingStore.class);
        TripStore trips = mock(TripStore.class);
        VehicleHubs fleet = mock(VehicleHubs.class);
        Deposits deposits = mock(Deposits.class);
        when(bookings.lockConfirmedForSubject("subject")).thenReturn(List.of(booking));
        when(trips.findByBooking(bookingId)).thenReturn(Optional.of(starting));
        when(trips.lockByIdForUpdate(tripId)).thenReturn(Optional.of(starting));
        when(bookings.cancelConfirmed(bookingId, CancelReason.PERSON_UNAVAILABLE, now))
                .thenReturn(1);
        when(fleet.releaseReservation(vehicleId)).thenReturn(ReservationOutcome.APPLIED);
        when(deposits.requestRelease(
                        tripId, pt.ua.workwheels.billing.api.ReleaseReason.START_FAILED))
                .thenReturn(ReleaseOutcome.QUEUED);
        AtomicReference<Trip> saved = new AtomicReference<>();
        doAnswer(
                        call -> {
                            saved.set(call.getArgument(0));
                            return null;
                        })
                .when(trips)
                .update(any());

        HubVehicles vehicles = mock(HubVehicles.class);
        BookingCancellation cancellation =
                new BookingCancellation(
                        bookings,
                        trips,
                        fleet,
                        vehicles,
                        deposits,
                        new SimpleMeterRegistry(),
                        Clock.fixed(now, ZoneOffset.UTC));

        assertEquals(1, cancellation.cancelAllOf("subject"));
        assertEquals(TripStatus.START_FAILED, saved.get().status());
        assertEquals("ACCOUNT_DEACTIVATED", saved.get().failureReason());
        InOrder order = inOrder(bookings, trips, vehicles, fleet, deposits);
        order.verify(bookings).lockConfirmedForSubject("subject");
        order.verify(trips).findByBooking(bookingId);
        order.verify(trips).lockByIdForUpdate(tripId);
        order.verify(vehicles).lockById(vehicleId);
        order.verify(trips).update(any());
        order.verify(bookings).cancelConfirmed(bookingId, CancelReason.PERSON_UNAVAILABLE, now);
        order.verify(fleet).releaseReservation(vehicleId);
        order.verify(deposits)
                .requestRelease(tripId, pt.ua.workwheels.billing.api.ReleaseReason.START_FAILED);
    }

    @Test
    void confirmedBookingWithoutAnAttemptDoesNotQueueBillingRelease() {
        UUID bookingId = UUID.randomUUID();
        Booking booking =
                new Booking(
                        bookingId,
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        "subject",
                        UUID.randomUUID(),
                        null,
                        UUID.randomUUID(),
                        "WW-2",
                        "ELECTRIC_BIKE",
                        BookingStatus.CONFIRMED,
                        null,
                        Instant.EPOCH,
                        Instant.EPOCH.plusSeconds(1800),
                        Instant.EPOCH.plusSeconds(1800),
                        Instant.EPOCH.plusSeconds(1860),
                        Instant.EPOCH.plusSeconds(900),
                        1,
                        120,
                        20,
                        15,
                        2500,
                        "EUR",
                        null,
                        null,
                        Instant.EPOCH,
                        null,
                        0);
        BookingStore bookings = mock(BookingStore.class);
        TripStore trips = mock(TripStore.class);
        VehicleHubs fleet = mock(VehicleHubs.class);
        Deposits deposits = mock(Deposits.class);
        when(bookings.lockConfirmedForSubject("subject")).thenReturn(List.of(booking));
        when(trips.findByBooking(bookingId)).thenReturn(Optional.empty());
        when(bookings.cancelConfirmed(eq(bookingId), eq(CancelReason.PERSON_UNAVAILABLE), any()))
                .thenReturn(1);

        int cancelled =
                new BookingCancellation(
                                bookings,
                                trips,
                                fleet,
                                mock(HubVehicles.class),
                                deposits,
                                new SimpleMeterRegistry(),
                                Clock.systemUTC())
                        .cancelAllOf("subject");

        assertEquals(1, cancelled);
        verify(fleet).releaseReservation(booking.vehicleId());
        verifyNoInteractions(deposits);
    }
}
