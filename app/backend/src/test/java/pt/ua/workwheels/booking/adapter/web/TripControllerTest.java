package pt.ua.workwheels.booking.adapter.web;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.time.Clock;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import pt.ua.workwheels.booking.application.CreateBooking;
import pt.ua.workwheels.booking.application.EndTripService;
import pt.ua.workwheels.booking.application.TripStartException;
import pt.ua.workwheels.booking.application.TripStartService;
import pt.ua.workwheels.booking.application.TripReadService;

class TripControllerTest {
    @Test
    void immediateUseRequiresContractFormatIdempotencyKeyBeforeAnyBookingMutation() {
        TripStartService starts = mock(TripStartService.class);
        CreateBooking create = mock(CreateBooking.class);
        TripController controller = new TripController(starts, mock(TripReadService.class), mock(EndTripService.class),
                create, Clock.systemUTC());

        assertThrows(TripStartException.class,
                () -> controller.immediate(new TripController.ImmediateRequest(UUID.randomUUID(), "ELECTRIC_BIKE", 30),
                        null, null));
        assertThrows(TripStartException.class,
                () -> controller.immediate(new TripController.ImmediateRequest(UUID.randomUUID(), "ELECTRIC_BIKE", 30),
                        "spaces are invalid", null));
        verifyNoInteractions(create, starts);
    }

    @Test
    void invalidIdempotencyKeyIsMappedToUnprocessableValidationProblem() {
        var response = new TripExceptionHandler().trip(new TripStartException("VALIDATION_FAILED"));

        assertEquals(HttpStatus.UNPROCESSABLE_CONTENT, response.getStatusCode());
        assertEquals("VALIDATION_FAILED", response.getBody().getProperties().get("code"));
        assertEquals("Idempotency-Key", ((java.util.List<java.util.Map<String, String>>)
                response.getBody().getProperties().get("fields")).getFirst().get("field"));
    }
}
