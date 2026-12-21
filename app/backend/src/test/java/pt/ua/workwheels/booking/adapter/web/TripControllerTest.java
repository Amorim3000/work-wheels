package pt.ua.workwheels.booking.adapter.web;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.time.Clock;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.http.HttpStatus;
import pt.ua.workwheels.booking.application.CreateBooking;
import pt.ua.workwheels.booking.application.EndTripService;
import pt.ua.workwheels.booking.application.TripReadService;
import pt.ua.workwheels.booking.application.TripStartException;
import pt.ua.workwheels.booking.application.TripStartService;
import pt.ua.workwheels.fleet.api.VehicleBusyException;
import pt.ua.workwheels.organization.api.AccountDeactivatedException;

class TripControllerTest {
    @Test
    void immediateUseRequiresContractFormatIdempotencyKeyBeforeAnyBookingMutation() {
        TripStartService starts = mock(TripStartService.class);
        CreateBooking create = mock(CreateBooking.class);
        TripController controller =
                new TripController(
                        starts,
                        mock(TripReadService.class),
                        mock(EndTripService.class),
                        create,
                        mock(pt.ua.workwheels.booking.application.TripRecoveryService.class),
                        Clock.systemUTC());

        assertThrows(
                TripStartException.class,
                () ->
                        controller.immediate(
                                new TripController.ImmediateRequest(
                                        UUID.randomUUID(), "ELECTRIC_BIKE", 30),
                                null,
                                null));
        assertThrows(
                TripStartException.class,
                () ->
                        controller.immediate(
                                new TripController.ImmediateRequest(
                                        UUID.randomUUID(), "ELECTRIC_BIKE", 30),
                                "spaces are invalid",
                                null));
        verifyNoInteractions(create, starts);
    }

    @Test
    void invalidIdempotencyKeyIsMappedToUnprocessableValidationProblem() {
        var response = new TripExceptionHandler().trip(new TripStartException("VALIDATION_FAILED"));

        assertEquals(HttpStatus.UNPROCESSABLE_CONTENT, response.getStatusCode());
        assertEquals("VALIDATION_FAILED", response.getBody().getProperties().get("code"));
        assertEquals(
                "Idempotency-Key",
                ((java.util.List<java.util.Map<String, String>>)
                                response.getBody().getProperties().get("fields"))
                        .getFirst()
                        .get("field"));
    }

    @Test
    void mapsFleetAndBookingLockRefusalsToTheirContractStatuses() {
        TripExceptionHandler handler = new TripExceptionHandler();
        var vehicle = handler.vehicleBusy(new VehicleBusyException());
        var account = handler.accountDeactivated(new AccountDeactivatedException("inactive"));
        var busy = handler.bookingBusy(new CannotAcquireLockException("locked"));

        assertEquals(HttpStatus.CONFLICT, vehicle.getStatusCode());
        assertEquals("VEHICLE_BUSY", vehicle.getBody().getProperties().get("code"));
        assertEquals(HttpStatus.CONFLICT, account.getStatusCode());
        assertEquals("ACCOUNT_DEACTIVATED", account.getBody().getProperties().get("code"));
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, busy.getStatusCode());
        assertEquals("1", busy.getHeaders().getFirst("Retry-After"));
        assertEquals("BOOKING_BUSY", busy.getBody().getProperties().get("code"));
    }
}
