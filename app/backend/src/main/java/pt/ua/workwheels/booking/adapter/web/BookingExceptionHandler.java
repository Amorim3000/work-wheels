package pt.ua.workwheels.booking.adapter.web;

import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import pt.ua.workwheels.api.Problems;
import pt.ua.workwheels.booking.application.BookingNotFoundException;
import pt.ua.workwheels.booking.application.BookingRefusalException;
import pt.ua.workwheels.booking.application.BookingStateException;
import pt.ua.workwheels.booking.application.BookingValidationException;
import pt.ua.workwheels.booking.application.IdempotencyKeyReusedException;
import pt.ua.workwheels.organization.api.AccountDeactivatedException;

@RestControllerAdvice(assignableTypes = {BookingController.class, AvailabilityController.class})
public class BookingExceptionHandler {
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ProblemDetail> malformed(HttpMessageNotReadableException ex) {
        return Problems.response(
                HttpStatus.BAD_REQUEST, "MALFORMED_REQUEST", "Malformed JSON request body");
    }

    @ExceptionHandler(BookingValidationException.class)
    public ResponseEntity<ProblemDetail> validation(BookingValidationException ex) {
        ProblemDetail detail =
                Problems.of(HttpStatus.UNPROCESSABLE_CONTENT, ex.code(), ex.getMessage());
        detail.setProperty("fields", ex.fields());
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_CONTENT).body(detail);
    }

    @ExceptionHandler(BookingNotFoundException.class)
    public ResponseEntity<ProblemDetail> notFound(BookingNotFoundException ex) {
        return Problems.response(HttpStatus.NOT_FOUND, ex.code(), ex.getMessage());
    }

    /** WW-29: an EMPLOYEE without a booking department is refused before any parameter is read. */
    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ProblemDetail> denied(AccessDeniedException ex) {
        return Problems.response(HttpStatus.FORBIDDEN, "ACCESS_DENIED", ex.getMessage());
    }

    @ExceptionHandler(AccountDeactivatedException.class)
    public ResponseEntity<ProblemDetail> deactivated(AccountDeactivatedException ex) {
        return Problems.response(HttpStatus.CONFLICT, "ACCOUNT_DEACTIVATED", ex.getMessage());
    }

    @ExceptionHandler(BookingRefusalException.class)
    public ResponseEntity<ProblemDetail> refusal(BookingRefusalException ex) {
        ProblemDetail detail = Problems.of(HttpStatus.CONFLICT, ex.code().name(), ex.getMessage());
        detail.setProperty("alternatives", ex.alternatives());
        return ResponseEntity.status(HttpStatus.CONFLICT).body(detail);
    }

    @ExceptionHandler(BookingStateException.class)
    public ResponseEntity<ProblemDetail> state(BookingStateException ex) {
        ProblemDetail detail = Problems.of(HttpStatus.CONFLICT, ex.code(), ex.getMessage());
        if (ex.tripId() != null) {
            detail.setProperty("tripId", ex.tripId());
        }
        return ResponseEntity.status(HttpStatus.CONFLICT).body(detail);
    }

    @ExceptionHandler(IdempotencyKeyReusedException.class)
    public ResponseEntity<ProblemDetail> idempotencyReused(IdempotencyKeyReusedException ex) {
        return Problems.response(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_REUSED", ex.getMessage());
    }

    @ExceptionHandler({PessimisticLockingFailureException.class, CannotAcquireLockException.class})
    public ResponseEntity<ProblemDetail> busy(RuntimeException ex) {
        return busyResponse();
    }

    @ExceptionHandler(DataAccessException.class)
    public ResponseEntity<ProblemDetail> databaseFailure(DataAccessException ex) {
        for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
            if (cause instanceof java.sql.SQLException sql && "55P03".equals(sql.getSQLState())) {
                return busyResponse();
            }
        }
        throw ex;
    }

    private ResponseEntity<ProblemDetail> busyResponse() {
        ProblemDetail detail =
                Problems.of(
                        HttpStatus.SERVICE_UNAVAILABLE,
                        "BOOKING_BUSY",
                        "Booking lock busy; please retry");
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .header(HttpHeaders.RETRY_AFTER, "1")
                .body(detail);
    }
}
