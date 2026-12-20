package pt.ua.workwheels.booking.adapter.web;

import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import pt.ua.workwheels.api.Problems;
import pt.ua.workwheels.booking.application.BookingNotFoundException;
import pt.ua.workwheels.booking.application.BookingRefusalException;
import pt.ua.workwheels.booking.application.BookingValidationException;
import pt.ua.workwheels.booking.application.IdempotencyKeyReusedException;
import pt.ua.workwheels.booking.application.TripStartException;
import pt.ua.workwheels.fleet.api.VehicleBusyException;
import pt.ua.workwheels.organization.api.AccountDeactivatedException;

@RestControllerAdvice(assignableTypes = TripController.class)
public class TripExceptionHandler {
    /** Immediate use books first: its refusals have the same shape on both routes. */
    private final BookingExceptionHandler bookings = new BookingExceptionHandler();

    @ExceptionHandler(BookingValidationException.class)
    public ResponseEntity<ProblemDetail> bookingValidation(BookingValidationException ex) {
        return bookings.validation(ex);
    }

    @ExceptionHandler(BookingNotFoundException.class)
    public ResponseEntity<ProblemDetail> bookingNotFound(BookingNotFoundException ex) {
        return bookings.notFound(ex);
    }

    @ExceptionHandler(BookingRefusalException.class)
    public ResponseEntity<ProblemDetail> bookingRefused(BookingRefusalException ex) {
        return bookings.refusal(ex);
    }

    @ExceptionHandler(IdempotencyKeyReusedException.class)
    public ResponseEntity<ProblemDetail> keyReused(IdempotencyKeyReusedException ex) {
        return bookings.idempotencyReused(ex);
    }

    @ExceptionHandler(TripStartException.class)
    public ResponseEntity<ProblemDetail> trip(TripStartException ex) {
        if ("VALIDATION_FAILED".equals(ex.code())) {
            ProblemDetail problem =
                    Problems.of(
                            HttpStatus.UNPROCESSABLE_CONTENT,
                            ex.code(),
                            "Idempotency-Key is required and must match the documented format");
            problem.setProperty(
                    "fields",
                    java.util.List.of(
                            java.util.Map.of(
                                    "field",
                                    "Idempotency-Key",
                                    "message",
                                    "is required or has invalid format")));
            return ResponseEntity.status(HttpStatus.UNPROCESSABLE_CONTENT).body(problem);
        }
        HttpStatus status =
                switch (ex.code()) {
                    case "BOOKING_NOT_FOUND", "TRIP_NOT_FOUND", "HUB_NOT_FOUND" ->
                            HttpStatus.NOT_FOUND;
                    case "PAYMENT_NOT_CONFIGURED" -> HttpStatus.SERVICE_UNAVAILABLE;
                    default -> HttpStatus.CONFLICT;
                };
        ProblemDetail problem = Problems.of(status, ex.code(), ex.getMessage());
        if (ex.bookingId() != null) problem.setProperty("bookingId", ex.bookingId());
        if (ex.canRetryUntil() != null) problem.setProperty("canRetryUntil", ex.canRetryUntil());
        if (ex.retryAfterSeconds() != null)
            problem.setProperty("retryAfterSeconds", ex.retryAfterSeconds());
        return ResponseEntity.status(status).body(problem);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ProblemDetail> invalidBody(MethodArgumentNotValidException ex) {
        ProblemDetail problem =
                Problems.of(
                        HttpStatus.UNPROCESSABLE_CONTENT,
                        "VALIDATION_FAILED",
                        "Request body is invalid");
        problem.setProperty(
                "fields",
                ex.getBindingResult().getFieldErrors().stream()
                        .map(error ->
                                java.util.Map.of(
                                        "field", error.getField(), "message", "is required"))
                        .toList());
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_CONTENT).body(problem);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ProblemDetail> malformedBody(HttpMessageNotReadableException ex) {
        return Problems.response(
                HttpStatus.UNPROCESSABLE_CONTENT, "VALIDATION_FAILED", "Request body is invalid");
    }

    @ExceptionHandler(VehicleBusyException.class)
    public ResponseEntity<ProblemDetail> vehicleBusy(VehicleBusyException ex) {
        return Problems.response(
                HttpStatus.CONFLICT,
                "VEHICLE_BUSY",
                "Vehicle changed concurrently; retry the request");
    }

    @ExceptionHandler(AccountDeactivatedException.class)
    public ResponseEntity<ProblemDetail> accountDeactivated(AccountDeactivatedException ex) {
        return Problems.response(
                HttpStatus.CONFLICT, "ACCOUNT_DEACTIVATED", "The account is inactive");
    }

    @ExceptionHandler({PessimisticLockingFailureException.class, CannotAcquireLockException.class})
    public ResponseEntity<ProblemDetail> bookingBusy(RuntimeException ex) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .header(HttpHeaders.RETRY_AFTER, "1")
                .body(
                        Problems.of(
                                HttpStatus.SERVICE_UNAVAILABLE,
                                "BOOKING_BUSY",
                                "Trip lock busy; please retry"));
    }
}
