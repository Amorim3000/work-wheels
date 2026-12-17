package pt.ua.workwheels.booking.application;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import pt.ua.workwheels.billing.api.DepositRequest;
import pt.ua.workwheels.billing.api.Deposits;
import pt.ua.workwheels.billing.api.HoldClaim;
import pt.ua.workwheels.billing.api.HoldExecutionOutcome;
import pt.ua.workwheels.billing.api.HoldPreparation;
import pt.ua.workwheels.billing.api.HoldStatus;
import pt.ua.workwheels.booking.domain.Booking;
import pt.ua.workwheels.booking.domain.BookingStatus;
import pt.ua.workwheels.booking.domain.Trip;
import pt.ua.workwheels.booking.domain.TripStatus;
import pt.ua.workwheels.booking.support.InMemoryVehicleHubs;
import pt.ua.workwheels.fleet.api.CandidateVehicle;
import pt.ua.workwheels.fleet.api.HubVehicles;
import pt.ua.workwheels.fleet.api.VehicleHubs;
import pt.ua.workwheels.maintenance.api.MaintenanceApi;
import pt.ua.workwheels.organization.api.AccountGuard;
import pt.ua.workwheels.telemetry.api.FreshnessPolicy;
import pt.ua.workwheels.telemetry.api.LatestTelemetry;
import pt.ua.workwheels.telemetry.api.LatestTelemetryQuery;

class TripStartServiceTest {
    @Test
    void refusesStartAfterThreeFailedPaymentAttemptsWithoutPreparingAnotherHold() {
        Instant now = Instant.parse("2026-10-01T10:00:00Z");
        UUID bookingId = UUID.randomUUID();
        Booking booking =
                new Booking(
                        bookingId,
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        "subject-1",
                        UUID.randomUUID(),
                        null,
                        UUID.randomUUID(),
                        "WW-1",
                        "ELECTRIC_BIKE",
                        BookingStatus.CONFIRMED,
                        null,
                        now.minusSeconds(1),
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
                        now.minusSeconds(300),
                        now.minusSeconds(300),
                        1);
        BookingStore bookings = mock(BookingStore.class);
        TripStore trips = mock(TripStore.class);
        Deposits deposits = mock(Deposits.class);
        AccountGuard accounts = mock(AccountGuard.class);
        PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
        when(transactions.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        when(bookings.lockByIdForUpdate(bookingId)).thenReturn(Optional.of(booking));
        when(trips.findByBooking(bookingId)).thenReturn(Optional.empty());
        when(trips.refusedPayments(bookingId)).thenReturn(3);

        TripStartService service =
                new TripStartService(
                        bookings,
                        trips,
                        mock(VehicleHubs.class),
                        deposits,
                        accounts,
                        mock(MaintenanceApi.class),
                        mock(LatestTelemetryQuery.class),
                        new FreshnessPolicy(Duration.ofMinutes(2)),
                        mock(HubVehicles.class),
                        mock(JdbcClient.class),
                        Clock.fixed(now, ZoneOffset.UTC),
                        transactions);

        TripStartException error =
                assertThrows(TripStartException.class, () -> service.start(bookingId, "subject-1"));

        assertEquals("START_ATTEMPTS_EXHAUSTED", error.code());
        verify(deposits, never()).prepareHold(any());
        verify(deposits, never()).executeHold(any());
    }

    @Test
    void activatesOnlyAfterConfirmedHoldAndRechecksHardSafety() {
        Instant now = Instant.parse("2026-10-01T10:00:00Z");
        Clock clock = Clock.fixed(now, ZoneOffset.UTC);
        UUID bookingId = UUID.randomUUID(), org = UUID.randomUUID(), department = UUID.randomUUID();
        UUID vehicleId = UUID.randomUUID(), hubId = UUID.randomUUID();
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
                        now.minusSeconds(1),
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
                        now.minusSeconds(300),
                        now.minusSeconds(300),
                        1);
        CandidateVehicle vehicle =
                new CandidateVehicle(
                        vehicleId,
                        "WW-1",
                        "ELECTRIC_BIKE",
                        "RESERVED",
                        true,
                        org,
                        hubId,
                        false,
                        1L);
        LatestTelemetry reading =
                new LatestTelemetry(
                        vehicleId, 80, false, hubId.toString(), false, List.of(), now, now);

        BookingStore bookings = mock(BookingStore.class);
        TripStore trips = mock(TripStore.class);
        InMemoryVehicleHubs fleet = new InMemoryVehicleHubs();
        fleet.addHub(hubId, org);
        fleet.add(vehicleId, org, hubId, "WW-1", "RESERVED", true);
        Deposits deposits = mock(Deposits.class);
        AccountGuard accounts = mock(AccountGuard.class);
        MaintenanceApi maintenance = mock(MaintenanceApi.class);
        LatestTelemetryQuery telemetry = mock(LatestTelemetryQuery.class);
        HubVehicles hubVehicles = mock(HubVehicles.class);
        PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
        java.util.concurrent.atomic.AtomicReference<Trip> starting =
                new java.util.concurrent.atomic.AtomicReference<>();
        java.util.concurrent.atomic.AtomicReference<Trip> saved =
                new java.util.concurrent.atomic.AtomicReference<>();
        when(transactions.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        doNothing().when(transactions).commit(any());
        when(bookings.lockByIdForUpdate(bookingId)).thenReturn(Optional.of(booking));
        when(bookings.hasVisibleOverlapExcept(eq(vehicleId), any(), eq(bookingId)))
                .thenReturn(false);
        when(trips.findByBooking(bookingId))
                .thenAnswer(call -> Optional.ofNullable(saved.get() == null ? null : saved.get()));
        when(trips.refusedPayments(bookingId)).thenReturn(0);
        when(trips.hasOtherActiveBySubject("subject-1", bookingId)).thenReturn(false);
        when(trips.lockByIdForUpdate(any()))
                .thenAnswer(call -> Optional.ofNullable(starting.get()));
        when(trips.findById(any())).thenAnswer(call -> Optional.ofNullable(starting.get()));
        doAnswer(
                        call -> {
                            starting.set(call.getArgument(0));
                            return null;
                        })
                .when(trips)
                .insert(any());
        doAnswer(
                        call -> {
                            saved.set(call.getArgument(0));
                            return null;
                        })
                .when(trips)
                .update(any());
        when(hubVehicles.lockByIds(eq(hubId), eq("ELECTRIC_BIKE"), anyCollection()))
                .thenReturn(List.of(vehicle));
        when(hubVehicles.lockById(vehicleId)).thenReturn(Optional.of(vehicle));
        when(telemetry.findByVehicleId(vehicleId)).thenReturn(Optional.of(reading));
        when(maintenance.hasUnresolvedBlockingTicket(vehicleId)).thenReturn(false);
        HoldClaim claim = new HoldClaim(UUID.randomUUID(), UUID.randomUUID());
        when(deposits.prepareHold(any(DepositRequest.class)))
                .thenReturn(new HoldPreparation(HoldPreparation.Outcome.NEW, claim));
        when(deposits.executeHold(claim)).thenReturn(HoldExecutionOutcome.SUCCEEDED);
        // Nothing is activated on the word of the call alone: the recorded hold decides.
        when(deposits.holdStatus(any())).thenReturn(HoldStatus.PENDING);

        TripStartService service =
                new TripStartService(
                        bookings,
                        trips,
                        fleet,
                        deposits,
                        accounts,
                        maintenance,
                        telemetry,
                        new FreshnessPolicy(Duration.ofMinutes(2)),
                        hubVehicles,
                        mock(JdbcClient.class),
                        clock,
                        transactions);

        TripStartException unrecorded =
                assertThrows(TripStartException.class, () -> service.start(bookingId, "subject-1"));
        assertEquals("PAYMENT_PENDING", unrecorded.code());
        assertEquals("RESERVED", fleet.state(vehicleId).status());
        when(deposits.holdStatus(any())).thenReturn(HoldStatus.SUCCEEDED);

        TripStartService.Result result = service.start(bookingId, "subject-1");
        TripStartService.Result retry = service.start(bookingId, "subject-1");

        assertTrue(result.created());
        assertFalse(retry.created());
        assertEquals(result.trip(), retry.trip());
        assertEquals(TripStatus.IN_PROGRESS, result.trip().status());
        assertEquals(hubId, result.trip().startHubId());
        assertEquals(now, result.trip().actualStart());
        verify(deposits, times(2)).executeHold(claim);
        verify(deposits, times(2)).prepareHold(any(DepositRequest.class));
        // Once for the unrecorded start; before the deposit and again at activation for the next.
        verify(maintenance, times(3)).hasUnresolvedBlockingTicket(vehicleId);
        assertEquals("IN_USE", fleet.state(vehicleId).status());
        assertNull(fleet.state(vehicleId).hubId());
        assertEquals(TripStatus.IN_PROGRESS, saved.get().status());
    }
}
